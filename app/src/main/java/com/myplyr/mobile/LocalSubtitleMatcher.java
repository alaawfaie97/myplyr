package com.myplyr.mobile;

import android.content.Intent;
import android.net.Uri;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.media3.common.util.UnstableApi;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Matches local video files with same-folder sidecar subtitle files (.srt, .vtt, .ass, .ssa)
 * and attaches subtitle extras in the exact format expected by {@link PlayerActivity}.
 */
public final class LocalSubtitleMatcher {

    private static final double MIN_SINGLE_SUB_TOKEN_RATIO = 0.60d;

    private static final Set<String> SUBTITLE_EXTS = new HashSet<>(Arrays.asList(
            "srt", "vtt", "ass", "ssa"
    ));

    private static final Set<String> ARABIC_LANG_TOKENS = new HashSet<>(Arrays.asList(
            "ar", "ara", "arab", "arabic", "arb", "عربي", "عربية", "العربية"
    ));

    private static final Set<String> ENGLISH_LANG_TOKENS = new HashSet<>(Arrays.asList(
            "en", "eng", "english"
    ));

    private static final Set<String> NON_TITLE_NOISE_TOKENS = new HashSet<>(Arrays.asList(
            "1080p", "720p", "480p", "360p", "2160p", "4k", "8k",
            "bluray", "bdrip", "brrip", "webrip", "webdl", "web", "dl", "hdrip", "hdtv", "dvdrip", "cam",
            "x264", "x265", "h264", "h265", "hevc", "av1", "xvid",
            "aac", "ac3", "eac3", "dts", "ddp", "dd5", "atmos",
            "10bit", "8bit", "hdr", "hdr10", "dv", "remux", "extended", "proper", "repack", "internal"
    ));

    private static final Set<String> TRAILING_SUB_LANG_TOKENS = new HashSet<>(Arrays.asList(
            "ar", "ara", "arab", "arabic", "arb",
            "en", "eng", "english",
            "fr", "fre", "fra", "french",
            "es", "spa", "spanish",
            "de", "ger", "deu", "german",
            "tr", "tur", "turkish",
            "forced", "sdh", "hi", "cc",
            "عربي", "عربية", "العربية"
    ));

    private LocalSubtitleMatcher() {
    }

    /**
     * Scans the video's parent directory (when readable) and returns the best matching sidecar
     * subtitle file, or {@code null} when no safe match exists.
     *
     * <p>Priority order:
     * <ol>
     *   <li>Arabic-tagged matching stem (e.g. {@code movie.ar.srt}, {@code movie.arabic.srt})</li>
     *   <li>Exact matching stem ({@code movie.srt}, {@code movie.vtt}, {@code movie.ass}, {@code movie.ssa})</li>
     *   <li>Other-language matching stem (e.g. {@code movie.en.srt})</li>
     *   <li>Single subtitle file in the directory sharing &gt;= 60% of title stem tokens</li>
     * </ol>
     */
    @Nullable
    public static File findBestSidecarSubtitle(@Nullable String videoFilePath) {
        if (videoFilePath == null || videoFilePath.trim().isEmpty()) {
            return null;
        }
        return findBestSidecarSubtitle(new File(videoFilePath.trim()));
    }

    @Nullable
    public static File findBestSidecarSubtitle(@Nullable File videoFile) {
        if (videoFile == null) {
            return null;
        }
        String videoName = videoFile.getName();
        if (videoName.isEmpty()) {
            return null;
        }
        File parentDir = videoFile.getParentFile();
        if (parentDir == null || !parentDir.isDirectory() || !parentDir.canRead()) {
            return null;
        }
        File[] dirFiles = parentDir.listFiles();
        if (dirFiles == null || dirFiles.length == 0) {
            return null;
        }
        List<File> subtitleFiles = collectSubtitleFiles(dirFiles);
        return findBestSidecarSubtitleFromList(videoName, subtitleFiles);
    }

    /**
     * Collects all supported subtitle files from a directory listing so callers scanning many videos
     * in the same folder can list the directory once.
     */
    @NonNull
    public static List<File> collectSubtitleFiles(@Nullable File[] directoryFiles) {
        List<File> subs = new ArrayList<>();
        if (directoryFiles == null) {
            return subs;
        }
        for (File file : directoryFiles) {
            if (file != null && file.isFile() && isSupportedSubtitleFile(file.getName())) {
                subs.add(file);
            }
        }
        return subs;
    }

    /**
     * Matches {@code videoFileName} against pre-filtered subtitle files from the same directory.
     */
    @Nullable
    public static File findBestSidecarSubtitleFromList(@Nullable String videoFileName,
                                                       @Nullable List<File> subtitleFiles) {
        if (videoFileName == null || videoFileName.trim().isEmpty()
                || subtitleFiles == null || subtitleFiles.isEmpty()) {
            return null;
        }
        String videoStem = stripExtension(videoFileName.trim());
        String videoStemLower = videoStem.toLowerCase(Locale.ROOT);
        if (videoStemLower.isEmpty()) {
            return null;
        }

        File best = null;
        int bestScore = -1;

        for (File candidate : subtitleFiles) {
            if (candidate == null || !candidate.isFile()) {
                continue;
            }
            String subName = candidate.getName();
            if (subName.equalsIgnoreCase(videoFileName.trim())) {
                continue;
            }
            String subExt = extractExtension(subName);
            if (!SUBTITLE_EXTS.contains(subExt)) {
                continue;
            }
            String subStemLower = stripExtension(subName).toLowerCase(Locale.ROOT);
            if (subStemLower.isEmpty()) {
                continue;
            }

            int score = scoreStemMatch(videoStemLower, subStemLower, subExt);
            if (score > bestScore) {
                bestScore = score;
                best = candidate;
            }
        }

        if (best != null) {
            return best;
        }

        // Fallback: single subtitle file in folder only if it shares >= 60% stem tokens.
        if (subtitleFiles.size() == 1) {
            File onlySub = subtitleFiles.get(0);
            if (onlySub != null && onlySub.isFile() && !onlySub.getName().equalsIgnoreCase(videoFileName.trim())) {
                String subStemLower = stripExtension(onlySub.getName()).toLowerCase(Locale.ROOT);
                double ratio = computeStemTokenOverlapRatio(videoStemLower, subStemLower);
                if (ratio >= MIN_SINGLE_SUB_TOKEN_RATIO) {
                    return onlySub;
                }
            }
        }

        return null;
    }

    /**
     * Attaches a matched local sidecar subtitle to a {@link PlayerActivity} launch {@link Intent}.
     */
    @OptIn(markerClass = UnstableApi.class)
    public static void attachToPlayerIntent(@NonNull Intent intent, @Nullable File subtitleFile) {
        if (intent == null || subtitleFile == null || !subtitleFile.exists() || !subtitleFile.isFile()) {
            return;
        }
        String subName = subtitleFile.getName();
        if (!isSupportedSubtitleFile(subName)) {
            return;
        }
        Uri uri = Uri.fromFile(subtitleFile);
        String subUrl = (uri != null) ? uri.toString() : toFileUriString(subtitleFile);
        if (subUrl == null || subUrl.isEmpty()) {
            return;
        }
        String mime = PlayerExtrasHelper.inferSubtitleMimeType(subName);
        intent.putExtra(WebDavClient.EXTRA_SUBTITLE_URL, subUrl);
        intent.putExtra(WebDavClient.EXTRA_SUBTITLE_NAME, subName);
        intent.putExtra(WebDavClient.EXTRA_SUBTITLE_MIME, mime);
    }

    public static boolean isSupportedSubtitleFile(@Nullable String filename) {
        if (filename == null || filename.trim().isEmpty()) {
            return false;
        }
        return SUBTITLE_EXTS.contains(extractExtension(filename));
    }

    static double computeStemTokenOverlapRatio(@Nullable String videoStem, @Nullable String subStem) {
        List<String> videoTokens = tokenizeTitleStem(videoStem, false);
        List<String> subTokens = tokenizeTitleStem(subStem, true);
        if (videoTokens.isEmpty() || subTokens.isEmpty()) {
            return 0.0d;
        }
        Set<String> vSet = new HashSet<>(videoTokens);
        Set<String> sSet = new HashSet<>(subTokens);
        int shared = 0;
        for (String token : vSet) {
            if (sSet.contains(token)) {
                shared++;
            }
        }
        int denom = Math.max(vSet.size(), sSet.size());
        return denom > 0 ? ((double) shared / (double) denom) : 0.0d;
    }

    private static int scoreStemMatch(@NonNull String videoStemLower,
                                      @NonNull String subStemLower,
                                      @NonNull String subExt) {
        int extScore = extensionPriority(subExt);
        if (subStemLower.equals(videoStemLower)) {
            return 300 + extScore;
        }
        if (subStemLower.length() > videoStemLower.length() && subStemLower.startsWith(videoStemLower)) {
            char sep = subStemLower.charAt(videoStemLower.length());
            if (sep == '.' || sep == '_' || sep == '-' || sep == ' ') {
                String suffix = subStemLower.substring(videoStemLower.length() + 1).trim();
                if (suffix.isEmpty()) {
                    return 300 + extScore;
                }
                List<String> suffixTokens = splitDelimiters(suffix);
                if (hasArabicTag(suffixTokens)) {
                    int nonForcedBonus = hasForcedOrSdhTag(suffixTokens) ? 0 : 10;
                    return 400 + nonForcedBonus + extScore;
                }
                int langBonus = hasEnglishTag(suffixTokens) ? 10 : 0;
                return 200 + langBonus + extScore;
            }
        }
        return -1;
    }

    private static boolean hasArabicTag(@NonNull List<String> tokens) {
        for (String token : tokens) {
            if (ARABIC_LANG_TOKENS.contains(token)) {
                return true;
            }
            if ((token.startsWith("ar") || token.startsWith("ara") || token.startsWith("arabic"))
                    && isLangVariantSuffix(token)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isLangVariantSuffix(@NonNull String token) {
        if (token.length() > 2 && token.startsWith("ar") && Character.isDigit(token.charAt(2))) {
            return allDigits(token, 2);
        }
        if (token.length() > 3 && token.startsWith("ara") && Character.isDigit(token.charAt(3))) {
            return allDigits(token, 3);
        }
        if (token.length() > 6 && token.startsWith("arabic") && Character.isDigit(token.charAt(6))) {
            return allDigits(token, 6);
        }
        return false;
    }

    private static boolean allDigits(@NonNull String s, int start) {
        for (int i = start; i < s.length(); i++) {
            if (!Character.isDigit(s.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    private static boolean hasEnglishTag(@NonNull List<String> tokens) {
        for (String token : tokens) {
            if (ENGLISH_LANG_TOKENS.contains(token)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasForcedOrSdhTag(@NonNull List<String> tokens) {
        for (String token : tokens) {
            if ("forced".equals(token) || "sdh".equals(token)) {
                return true;
            }
        }
        return false;
    }

    @NonNull
    private static List<String> tokenizeTitleStem(@Nullable String rawStem, boolean stripTrailingSubTags) {
        if (rawStem == null || rawStem.trim().isEmpty()) {
            return new ArrayList<>();
        }
        List<String> raw = splitDelimiters(rawStem.toLowerCase(Locale.ROOT));
        if (raw.isEmpty()) {
            return raw;
        }

        if (stripTrailingSubTags) {
            while (raw.size() > 1 && TRAILING_SUB_LANG_TOKENS.contains(raw.get(raw.size() - 1))) {
                raw.remove(raw.size() - 1);
            }
        }

        List<String> cleaned = new ArrayList<>(raw.size());
        for (String token : raw) {
            if (!NON_TITLE_NOISE_TOKENS.contains(token)) {
                cleaned.add(token);
            }
        }
        return cleaned.isEmpty() ? raw : cleaned;
    }

    @NonNull
    private static List<String> splitDelimiters(@NonNull String text) {
        List<String> tokens = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (Character.isLetterOrDigit(c)) {
                current.append(Character.toLowerCase(c));
            } else if (current.length() > 0) {
                tokens.add(current.toString());
                current.setLength(0);
            }
        }
        if (current.length() > 0) {
            tokens.add(current.toString());
        }
        return tokens;
    }

    private static int extensionPriority(@NonNull String ext) {
        if ("srt".equals(ext)) return 4;
        if ("vtt".equals(ext)) return 3;
        if ("ass".equals(ext)) return 2;
        if ("ssa".equals(ext)) return 1;
        return 0;
    }

    @NonNull
    private static String extractExtension(@NonNull String filename) {
        int slash = Math.max(filename.lastIndexOf('/'), filename.lastIndexOf('\\'));
        String base = (slash >= 0) ? filename.substring(slash + 1) : filename;
        int dot = base.lastIndexOf('.');
        if (dot < 0 || dot >= base.length() - 1) {
            return "";
        }
        return base.substring(dot + 1).trim().toLowerCase(Locale.ROOT);
    }

    @NonNull
    private static String stripExtension(@NonNull String filename) {
        int slash = Math.max(filename.lastIndexOf('/'), filename.lastIndexOf('\\'));
        String base = (slash >= 0) ? filename.substring(slash + 1) : filename;
        int dot = base.lastIndexOf('.');
        if (dot < 0) {
            return base;
        }
        if (dot == 0) {
            return "";
        }
        return base.substring(0, dot);
    }

    @NonNull
    private static String toFileUriString(@NonNull File file) {
        String uri = file.toURI().toString();
        if (uri.startsWith("file:/") && !uri.startsWith("file:///")) {
            return "file:///" + uri.substring("file:/".length());
        }
        return uri;
    }
}
