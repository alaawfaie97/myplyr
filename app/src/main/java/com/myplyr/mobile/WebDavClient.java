package com.myplyr.mobile;

import android.os.Handler;
import android.os.Looper;
import android.util.Xml;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserFactory;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.StringReader;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;

import okhttp3.Credentials;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * OkHttp-based WebDAV client supporting PROPFIND directory listing, Basic Auth,
 * media/subtitle filtering, and same-folder sidecar subtitle auto-detection.
 */
public final class WebDavClient {

    public static final String EXTRA_HTTP_AUTHORIZATION = "http_authorization";
    public static final String EXTRA_SUBTITLE_URL = "subtitle_url";
    public static final String EXTRA_SUBTITLE_NAME = "subtitle_name";
    public static final String EXTRA_SUBTITLE_MIME = "subtitle_mime";

    public static final String KIND_DIR = "dir";
    public static final String KIND_VIDEO = "video";
    public static final String KIND_AUDIO = "audio";
    public static final String KIND_SUBTITLE = "subtitle";
    public static final String KIND_OTHER = "other";

    private static final String PROPFIND_BODY =
            "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
                    + "<D:propfind xmlns:D=\"DAV:\">\n"
                    + "  <D:prop>\n"
                    + "    <D:displayname/>\n"
                    + "    <D:getcontentlength/>\n"
                    + "    <D:getcontenttype/>\n"
                    + "    <D:getlastmodified/>\n"
                    + "    <D:resourcetype/>\n"
                    + "  </D:prop>\n"
                    + "</D:propfind>";

    private static final Set<String> VIDEO_EXTS = new HashSet<>(Arrays.asList(
            "mp4", "mkv", "avi", "mov", "wmv", "flv", "webm", "m4v",
            "ts", "m2ts", "mts", "3gp", "3g2", "mpg", "mpeg", "vob",
            "ogv", "rmvb", "divx", "asf", "m3u8", "mpd"
    ));

    private static final Set<String> AUDIO_EXTS = new HashSet<>(Arrays.asList(
            "mp3", "aac", "flac", "wav", "ogg", "opus", "m4a",
            "wma", "ac3", "eac3", "dts", "alac", "aiff"
    ));

    private static final Set<String> SUBTITLE_EXTS = new HashSet<>(Arrays.asList(
            "srt", "vtt", "ass", "ssa", "sub"
    ));

    private static final OkHttpClient HTTP_CLIENT = new OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(false)
            .build();

    private static final ExecutorService EXECUTOR = Executors.newCachedThreadPool();

    public interface Callback<T> {
        void onSuccess(T result);

        void onError(int httpCode, String message);
    }

    public static class DavException extends IOException {
        public final int httpCode;

        public DavException(int httpCode, String message) {
            super(message);
            this.httpCode = httpCode;
        }

        public DavException(String message, Throwable cause) {
            super(message, cause);
            this.httpCode = -1;
        }
    }

    public static class DavEntry {
        public final String name;
        public final String href;
        public final String url;
        public final boolean isDirectory;
        public final long size;
        public final String contentType;
        public final String lastModified;
        public final String mediaKind;

        public DavEntry(String name, String href, String url, boolean isDirectory,
                        long size, String contentType, String lastModified) {
            this.name = name != null ? name : "";
            this.href = href != null ? href : "";
            this.url = url != null ? url : "";
            this.isDirectory = isDirectory;
            this.size = size;
            this.contentType = contentType != null ? contentType : "";
            this.lastModified = lastModified != null ? lastModified : "";
            this.mediaKind = classifyMediaKind(this.name, this.contentType, this.isDirectory);
        }

        public boolean isVideo() {
            return KIND_VIDEO.equals(mediaKind);
        }

        public boolean isAudio() {
            return KIND_AUDIO.equals(mediaKind);
        }

        public boolean isSubtitle() {
            return KIND_SUBTITLE.equals(mediaKind);
        }

        public boolean isSupportedMedia() {
            return isVideo() || isAudio();
        }

        public String getExtension() {
            return extractExtension(name);
        }

        public String getFormattedSize() {
            if (isDirectory || size < 0) return "";
            if (size < 1024L) return size + " B";
            if (size < 1024L * 1024L) {
                return String.format(Locale.US, "%.1f KB", size / 1024.0);
            }
            if (size < 1024L * 1024L * 1024L) {
                return String.format(Locale.US, "%.1f MB", size / (1024.0 * 1024.0));
            }
            return String.format(Locale.US, "%.2f GB", size / (1024.0 * 1024.0 * 1024.0));
        }

        public String getSubtitleMimeType() {
            return subtitleMimeType(name);
        }
    }

    private WebDavClient() {
    }

    public static String buildAuthHeader(String username, String password) {
        String u = username != null ? username : "";
        String p = password != null ? password : "";
        if (u.isEmpty() && p.isEmpty()) {
            return null;
        }
        return Credentials.basic(u, p, StandardCharsets.UTF_8);
    }

    public static String normalizeDirectoryUrl(String rawUrl) {
        if (rawUrl == null) return "";
        String trimmed = rawUrl.trim();
        if (trimmed.isEmpty()) return "";
        if (!trimmed.endsWith("/")) {
            return trimmed + "/";
        }
        return trimmed;
    }

    public static void listDirectory(String dirUrl, String username, String password,
                                     Callback<List<DavEntry>> callback) {
        EXECUTOR.execute(() -> {
            try {
                List<DavEntry> result = listDirectorySync(dirUrl, username, password);
                postToMain(() -> callback.onSuccess(result));
            } catch (DavException e) {
                postToMain(() -> callback.onError(e.httpCode, e.getMessage()));
            } catch (Exception e) {
                String msg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                postToMain(() -> callback.onError(-1, msg));
            }
        });
    }

    public static List<DavEntry> listDirectorySync(String dirUrl, String username, String password)
            throws IOException {
        String targetUrl = normalizeDirectoryUrl(dirUrl);
        if (!isValidHttpUrl(targetUrl)) {
            throw new DavException(-1, "Invalid WebDAV URL");
        }

        Request.Builder reqBuilder = new Request.Builder()
                .url(targetUrl)
                .method("PROPFIND", RequestBody.create(
                        PROPFIND_BODY, MediaType.get("application/xml; charset=utf-8")))
                .header("Depth", "1")
                .header("Accept", "application/xml, text/xml, */*;q=0.8");

        String authHeader = buildAuthHeader(username, password);
        if (authHeader != null) {
            reqBuilder.header("Authorization", authHeader);
        }

        try (Response response = HTTP_CLIENT.newCall(reqBuilder.build()).execute()) {
            int code = response.code();
            if (code == 401 || code == 403) {
                throw new DavException(code, "Authentication failed (HTTP " + code + ")");
            }
            if (code == 404) {
                throw new DavException(code, "Directory not found (HTTP 404)");
            }
            if (!response.isSuccessful() && code != 207) {
                throw new DavException(code, "HTTP " + code + " " + response.message());
            }

            ResponseBody body = response.body();
            String xml = body != null ? body.string() : "";
            return parsePropfindXml(xml, targetUrl);
        }
    }

    public static boolean isValidHttpUrl(String url) {
        if (url == null) return false;
        String lower = url.trim().toLowerCase(Locale.ROOT);
        return (lower.startsWith("http://") || lower.startsWith("https://")) && lower.length() > 8;
    }

    /**
     * Parses a WebDAV PROPFIND 207 Multi-Status XML response using XmlPullParser
     * (with a pure-JDK DOM fallback when running in JVM unit-test environments without kxml2).
     */
    public static List<DavEntry> parsePropfindXml(String xml, String baseUrl) throws IOException {
        if (xml == null || xml.trim().isEmpty()) {
            return Collections.emptyList();
        }
        XmlPullParser parser = createPullParser();
        if (parser != null) {
            return parsePropfindWithPullParser(parser, xml, baseUrl);
        }
        return parsePropfindWithDomFallback(xml, baseUrl);
    }

    public static List<DavEntry> parsePropfindWithPullParser(XmlPullParser parser, String xml, String baseUrl)
            throws IOException {
        if (xml == null || xml.trim().isEmpty()) {
            return Collections.emptyList();
        }
        List<DavEntry> entries = new ArrayList<>();
        String normalizedBasePath = normalizedPathForCompare(baseUrl);

        try {
            parser.setInput(new StringReader(xml));
            int eventType = parser.getEventType();

            ResponseAccumulator currentResponse = null;
            PropstatAccumulator currentPropstat = null;
            boolean inResourceType = false;
            String currentTag = null;
            StringBuilder textBuf = new StringBuilder();

            while (eventType != XmlPullParser.END_DOCUMENT) {
                if (eventType == XmlPullParser.START_TAG) {
                    String localName = stripPrefix(parser.getName());
                    textBuf.setLength(0);
                    currentTag = localName;

                    if ("response".equalsIgnoreCase(localName)) {
                        currentResponse = new ResponseAccumulator();
                    } else if (currentResponse != null) {
                        if ("propstat".equalsIgnoreCase(localName)) {
                            currentPropstat = new PropstatAccumulator();
                        } else if ("resourcetype".equalsIgnoreCase(localName)) {
                            inResourceType = true;
                        } else if (inResourceType && "collection".equalsIgnoreCase(localName)) {
                            if (currentPropstat != null) {
                                currentPropstat.isDirectory = true;
                            } else {
                                currentResponse.isDirectory = true;
                            }
                        }
                    }
                } else if (eventType == XmlPullParser.TEXT) {
                    if (currentTag != null && parser.getText() != null) {
                        textBuf.append(parser.getText());
                    }
                } else if (eventType == XmlPullParser.END_TAG) {
                    String localName = stripPrefix(parser.getName());
                    String value = textBuf.toString().trim();

                    if (currentResponse != null) {
                        if ("href".equalsIgnoreCase(localName) && currentPropstat == null && !value.isEmpty()) {
                            currentResponse.href = value;
                        } else if ("status".equalsIgnoreCase(localName) && currentPropstat != null) {
                            currentPropstat.status = value;
                        } else if ("displayname".equalsIgnoreCase(localName) && currentPropstat != null) {
                            currentPropstat.displayName = value;
                        } else if ("getcontentlength".equalsIgnoreCase(localName) && currentPropstat != null) {
                            currentPropstat.contentLength = parseLongSafe(value);
                        } else if ("getcontenttype".equalsIgnoreCase(localName) && currentPropstat != null) {
                            currentPropstat.contentType = value;
                        } else if ("getlastmodified".equalsIgnoreCase(localName) && currentPropstat != null) {
                            currentPropstat.lastModified = value;
                        } else if ("resourcetype".equalsIgnoreCase(localName)) {
                            inResourceType = false;
                        } else if ("propstat".equalsIgnoreCase(localName) && currentPropstat != null) {
                            currentResponse.applyPropstat(currentPropstat);
                            currentPropstat = null;
                        } else if ("response".equalsIgnoreCase(localName)) {
                            DavEntry built = buildEntry(currentResponse, baseUrl, normalizedBasePath);
                            if (built != null) {
                                entries.add(built);
                            }
                            currentResponse = null;
                            currentPropstat = null;
                            inResourceType = false;
                        }
                    }
                    currentTag = null;
                    textBuf.setLength(0);
                }
                eventType = parser.next();
            }
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new DavException("Failed to parse WebDAV XML response", e);
        }

        sortEntries(entries);
        return entries;
    }

    private static List<DavEntry> parsePropfindWithDomFallback(String xml, String baseUrl) throws IOException {
        List<DavEntry> entries = new ArrayList<>();
        String normalizedBasePath = normalizedPathForCompare(baseUrl);
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            // Harden against XXE
            try {
                factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            } catch (Exception ignored) {
            }
            try {
                factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            } catch (Exception ignored) {
            }
            try {
                factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            } catch (Exception ignored) {
            }
            try {
                factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
            } catch (Exception ignored) {
            }
            try {
                factory.setXIncludeAware(false);
            } catch (Exception ignored) {
            }
            try {
                factory.setExpandEntityReferences(false);
            } catch (Exception ignored) {
            }
            DocumentBuilder builder = factory.newDocumentBuilder();
            Document doc = builder.parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
            NodeList allNodes = doc.getElementsByTagName("*");
            for (int i = 0; i < allNodes.getLength(); i++) {
                Node node = allNodes.item(i);
                if (node.getNodeType() != Node.ELEMENT_NODE) continue;
                Element el = (Element) node;
                if (!"response".equalsIgnoreCase(localTagName(el))) continue;

                ResponseAccumulator acc = new ResponseAccumulator();
                NodeList children = el.getChildNodes();
                for (int j = 0; j < children.getLength(); j++) {
                    Node child = children.item(j);
                    if (child.getNodeType() != Node.ELEMENT_NODE) continue;
                    Element childEl = (Element) child;
                    String childTag = localTagName(childEl);
                    if ("href".equalsIgnoreCase(childTag)) {
                        acc.href = childEl.getTextContent() != null ? childEl.getTextContent().trim() : "";
                    } else if ("propstat".equalsIgnoreCase(childTag)) {
                        PropstatAccumulator ps = parseDomPropstat(childEl);
                        acc.applyPropstat(ps);
                    }
                }
                DavEntry built = buildEntry(acc, baseUrl, normalizedBasePath);
                if (built != null) {
                    entries.add(built);
                }
            }
        } catch (Exception e) {
            throw new DavException("Failed to parse WebDAV XML response", e);
        }
        sortEntries(entries);
        return entries;
    }

    private static PropstatAccumulator parseDomPropstat(Element propstatEl) {
        PropstatAccumulator ps = new PropstatAccumulator();
        NodeList children = propstatEl.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (child.getNodeType() != Node.ELEMENT_NODE) continue;
            Element el = (Element) child;
            String tag = localTagName(el);
            if ("status".equalsIgnoreCase(tag)) {
                ps.status = el.getTextContent() != null ? el.getTextContent().trim() : "";
            } else if ("prop".equalsIgnoreCase(tag)) {
                NodeList props = el.getChildNodes();
                for (int j = 0; j < props.getLength(); j++) {
                    Node pNode = props.item(j);
                    if (pNode.getNodeType() != Node.ELEMENT_NODE) continue;
                    Element pEl = (Element) pNode;
                    String pTag = localTagName(pEl);
                    String val = pEl.getTextContent() != null ? pEl.getTextContent().trim() : "";
                    if ("displayname".equalsIgnoreCase(pTag)) {
                        ps.displayName = val;
                    } else if ("getcontentlength".equalsIgnoreCase(pTag)) {
                        ps.contentLength = parseLongSafe(val);
                    } else if ("getcontenttype".equalsIgnoreCase(pTag)) {
                        ps.contentType = val;
                    } else if ("getlastmodified".equalsIgnoreCase(pTag)) {
                        ps.lastModified = val;
                    } else if ("resourcetype".equalsIgnoreCase(pTag)) {
                        NodeList rtChildren = pEl.getChildNodes();
                        for (int k = 0; k < rtChildren.getLength(); k++) {
                            Node rt = rtChildren.item(k);
                            if (rt.getNodeType() == Node.ELEMENT_NODE
                                    && "collection".equalsIgnoreCase(localTagName((Element) rt))) {
                                ps.isDirectory = true;
                                break;
                            }
                        }
                    }
                }
            }
        }
        return ps;
    }

    private static DavEntry buildEntry(ResponseAccumulator acc, String baseUrl, String normalizedBasePath) {
        if (acc.href == null || acc.href.trim().isEmpty()) {
            return null;
        }
        String resolvedUrl = resolveHref(baseUrl, acc.href.trim());
        if (resolvedUrl == null || resolvedUrl.isEmpty()) {
            return null;
        }

        // Skip the queried directory itself (always returned by Depth: 1 PROPFIND)
        String entryPath = normalizedPathForCompare(resolvedUrl);
        if (!normalizedBasePath.isEmpty() && normalizedBasePath.equals(entryPath)) {
            return null;
        }

        boolean isDir = acc.isDirectory
                || "httpd/unix-directory".equalsIgnoreCase(acc.contentType)
                || (acc.href.endsWith("/") && acc.contentLength < 0 && acc.contentType.isEmpty());

        String finalUrl = isDir ? normalizeDirectoryUrl(resolvedUrl) : resolvedUrl;
        String name = acc.displayName;
        if (name == null || name.trim().isEmpty() || name.contains("/")) {
            name = extractNameFromUrl(finalUrl);
        } else {
            name = name.trim();
        }
        if (name.isEmpty()) {
            return null;
        }

        return new DavEntry(name, acc.href, finalUrl, isDir, acc.contentLength, acc.contentType, acc.lastModified);
    }

    /**
     * Filters entries to directories + playable video/audio (+ optionally subtitle files),
     * preserving directories-first alphabetical sort.
     */
    public static List<DavEntry> filterEntries(List<DavEntry> entries, boolean includeSubtitles) {
        if (entries == null || entries.isEmpty()) {
            return Collections.emptyList();
        }
        List<DavEntry> filtered = new ArrayList<>();
        for (DavEntry e : entries) {
            if (e == null) continue;
            if (e.isDirectory || e.isVideo() || e.isAudio() || (includeSubtitles && e.isSubtitle())) {
                filtered.add(e);
            }
        }
        sortEntries(filtered);
        return filtered;
    }

    /**
     * Finds the best matching sidecar subtitle (.srt/.vtt/.ass/.ssa) in the same folder
     * for a video or audio file.
     */
    public static DavEntry findMatchingSubtitle(DavEntry mediaEntry, List<DavEntry> folderEntries) {
        if (mediaEntry == null || mediaEntry.isDirectory || folderEntries == null || folderEntries.isEmpty()) {
            return null;
        }
        String mediaBase = stripExtension(mediaEntry.name).toLowerCase(Locale.ROOT);
        if (mediaBase.isEmpty()) {
            return null;
        }

        DavEntry best = null;
        int bestScore = -1;

        for (DavEntry candidate : folderEntries) {
            if (candidate == null || candidate.isDirectory || !candidate.isSubtitle()) {
                continue;
            }
            String subNameLower = candidate.name.toLowerCase(Locale.ROOT);
            String subBase = stripExtension(subNameLower);
            String subExt = extractExtension(subNameLower);

            int extScore = extensionPriority(subExt);
            int score = -1;

            if (subBase.equals(mediaBase)) {
                score = 100 + extScore;
            } else if (subBase.startsWith(mediaBase + ".")
                    || subBase.startsWith(mediaBase + "_")
                    || subBase.startsWith(mediaBase + "-")) {
                String suffix = subBase.substring(mediaBase.length() + 1);
                if (suffix.equals("ar") || suffix.equals("ara") || suffix.equals("arabic")
                        || suffix.startsWith("ar.") || suffix.startsWith("ara.")) {
                    score = 80 + extScore;
                } else if (suffix.equals("en") || suffix.equals("eng") || suffix.equals("english")
                        || suffix.startsWith("en.") || suffix.startsWith("eng.")) {
                    score = 60 + extScore;
                } else {
                    score = 40 + extScore;
                }
            }

            if (score > bestScore) {
                bestScore = score;
                best = candidate;
            }
        }
        return best;
    }

    public static String subtitleMimeType(String filenameOrUrl) {
        String ext = extractExtension(filenameOrUrl);
        if ("vtt".equals(ext)) return "text/vtt";
        if ("ass".equals(ext) || "ssa".equals(ext)) return "text/x-ssa";
        return "application/x-subrip";
    }

    public static String classifyMediaKind(String name, String contentType, boolean isDirectory) {
        if (isDirectory) return KIND_DIR;
        String ext = extractExtension(name);
        if (VIDEO_EXTS.contains(ext)) return KIND_VIDEO;
        if (AUDIO_EXTS.contains(ext)) return KIND_AUDIO;
        if (SUBTITLE_EXTS.contains(ext)) return KIND_SUBTITLE;

        if (contentType != null) {
            String ct = contentType.toLowerCase(Locale.ROOT);
            if (ct.startsWith("video/")) return KIND_VIDEO;
            if (ct.startsWith("audio/")) return KIND_AUDIO;
            if (ct.contains("vtt") || ct.contains("subrip") || ct.contains("ssa")) return KIND_SUBTITLE;
        }
        return KIND_OTHER;
    }

    public static String extractExtension(String filenameOrUrl) {
        if (filenameOrUrl == null) return "";
        String s = filenameOrUrl.trim();
        int q = s.indexOf('?');
        if (q >= 0) s = s.substring(0, q);
        int hash = s.indexOf('#');
        if (hash >= 0) s = s.substring(0, hash);
        int slash = s.lastIndexOf('/');
        if (slash >= 0) s = s.substring(slash + 1);
        int dot = s.lastIndexOf('.');
        if (dot < 0 || dot == s.length() - 1) return "";
        return s.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    public static String stripExtension(String filename) {
        if (filename == null) return "";
        int dot = filename.lastIndexOf('.');
        if (dot <= 0) return filename;
        return filename.substring(0, dot);
    }

    static String resolveHref(String baseUrl, String href) {
        if (href == null || href.isEmpty()) return "";
        String safeHref = href.replace(" ", "%20")
                .replace("[", "%5B")
                .replace("]", "%5D");
        try {
            String lower = safeHref.toLowerCase(Locale.ROOT);
            if (lower.startsWith("http://") || lower.startsWith("https://")) {
                return URI.create(safeHref).toASCIIString();
            }
            URI baseUri = URI.create(normalizeDirectoryUrl(baseUrl)
                    .replace(" ", "%20")
                    .replace("[", "%5B")
                    .replace("]", "%5D"));
            if (safeHref.startsWith("//")) {
                return URI.create(baseUri.getScheme() + ":" + safeHref).toASCIIString();
            }
            return baseUri.resolve(safeHref).toASCIIString();
        } catch (Exception e) {
            if (safeHref.startsWith("http://") || safeHref.startsWith("https://")) {
                return safeHref;
            }
            if (safeHref.startsWith("/")) {
                try {
                    URI baseUri = URI.create(normalizeDirectoryUrl(baseUrl).replace(" ", "%20"));
                    return baseUri.getScheme() + "://" + baseUri.getRawAuthority() + safeHref;
                } catch (Exception ignored) {
                }
            }
            return baseUrl.endsWith("/") ? baseUrl + safeHref : baseUrl + "/" + safeHref;
        }
    }

    private static String normalizedPathForCompare(String url) {
        if (url == null || url.isEmpty()) return "";
        try {
            URI uri = URI.create(url.replace(" ", "%20"));
            String path = uri.getRawPath();
            if (path == null) return "";
            String decoded = decodePathComponent(path);
            while (decoded.length() > 1 && decoded.endsWith("/")) {
                decoded = decoded.substring(0, decoded.length() - 1);
            }
            return decoded;
        } catch (Exception e) {
            String p = url;
            while (p.length() > 1 && p.endsWith("/")) {
                p = p.substring(0, p.length() - 1);
            }
            return p;
        }
    }

    private static String extractNameFromUrl(String url) {
        if (url == null || url.isEmpty()) return "";
        try {
            URI uri = URI.create(url.replace(" ", "%20"));
            String path = uri.getRawPath();
            if (path == null) return "";
            while (path.endsWith("/")) {
                path = path.substring(0, path.length() - 1);
            }
            int lastSlash = path.lastIndexOf('/');
            String seg = lastSlash >= 0 ? path.substring(lastSlash + 1) : path;
            return decodePathComponent(seg);
        } catch (Exception e) {
            String clean = url;
            while (clean.endsWith("/")) {
                clean = clean.substring(0, clean.length() - 1);
            }
            int idx = clean.lastIndexOf('/');
            return idx >= 0 ? clean.substring(idx + 1) : clean;
        }
    }

    private static String decodePathComponent(String encoded) {
        if (encoded == null) return "";
        try {
            return URLDecoder.decode(encoded.replace("+", "%2B"), "UTF-8");
        } catch (Exception e) {
            return encoded;
        }
    }

    private static int extensionPriority(String ext) {
        if ("srt".equals(ext)) return 4;
        if ("vtt".equals(ext)) return 3;
        if ("ass".equals(ext)) return 2;
        if ("ssa".equals(ext)) return 1;
        return 0;
    }

    private static void sortEntries(List<DavEntry> entries) {
        Collections.sort(entries, new Comparator<DavEntry>() {
            @Override
            public int compare(DavEntry a, DavEntry b) {
                if (a.isDirectory != b.isDirectory) {
                    return a.isDirectory ? -1 : 1;
                }
                return a.name.compareToIgnoreCase(b.name);
            }
        });
    }

    private static XmlPullParser createPullParser() {
        try {
            XmlPullParserFactory factory = XmlPullParserFactory.newInstance();
            if (factory != null) {
                factory.setNamespaceAware(true);
                XmlPullParser p = factory.newPullParser();
                if (p != null) return p;
            }
        } catch (Throwable ignored) {
        }
        try {
            return Xml.newPullParser();
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static String stripPrefix(String tagName) {
        if (tagName == null) return "";
        int colon = tagName.indexOf(':');
        return colon >= 0 ? tagName.substring(colon + 1) : tagName;
    }

    private static String localTagName(Element el) {
        String local = el.getLocalName();
        if (local != null && !local.isEmpty()) return local;
        return stripPrefix(el.getTagName());
    }

    private static long parseLongSafe(String s) {
        if (s == null || s.isEmpty()) return -1L;
        try {
            return Long.parseLong(s.trim());
        } catch (NumberFormatException e) {
            return -1L;
        }
    }

    private static void postToMain(Runnable r) {
        try {
            new Handler(Looper.getMainLooper()).post(r);
        } catch (Throwable t) {
            r.run();
        }
    }

    private static final class PropstatAccumulator {
        String status = "";
        String displayName = "";
        long contentLength = -1L;
        String contentType = "";
        String lastModified = "";
        boolean isDirectory = false;

        boolean isSuccessStatus() {
            if (status == null || status.isEmpty()) return true;
            // Match e.g. "HTTP/1.1 200 OK" or "HTTP/1.0 200 OK"
            return status.contains(" 200") || status.contains(" 2");
        }
    }

    private static final class ResponseAccumulator {
        String href = "";
        String displayName = "";
        long contentLength = -1L;
        String contentType = "";
        String lastModified = "";
        boolean isDirectory = false;

        void applyPropstat(PropstatAccumulator ps) {
            if (ps == null || !ps.isSuccessStatus()) return;
            if (ps.displayName != null && !ps.displayName.isEmpty()) {
                this.displayName = ps.displayName;
            }
            if (ps.contentLength >= 0) {
                this.contentLength = ps.contentLength;
            }
            if (ps.contentType != null && !ps.contentType.isEmpty()) {
                this.contentType = ps.contentType;
            }
            if (ps.lastModified != null && !ps.lastModified.isEmpty()) {
                this.lastModified = ps.lastModified;
            }
            if (ps.isDirectory) {
                this.isDirectory = true;
            }
        }
    }
}
