package com.myplyr.mobile;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.Buffer;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Unit tests for SrtAiTranslator cue parsing (SRT & VTT), SRT formatting,
 * numbered batch response parsing, single-newline separation, and batch split recovery.
 */
public class SrtAiTranslatorTest {

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    @Test
    public void parseCuesHandlesStandardMultiLineSrtWithBom() {
        String rawSrt = "\uFEFF1\r\n"
                + "00:00:01,250 --> 00:00:04,000\r\n"
                + "Hello world!\r\n"
                + "How are you?\r\n"
                + "\r\n"
                + "2\r\n"
                + "00:00:05,500 --> 00:00:08,100\r\n"
                + "I'm fine, thanks.\r\n";

        List<SrtAiTranslator.Cue> cues = SrtAiTranslator.parseCues(rawSrt);
        assertEquals(2, cues.size());

        assertEquals(1, cues.get(0).index);
        assertEquals("00:00:01,250", cues.get(0).startTime);
        assertEquals("00:00:04,000", cues.get(0).endTime);
        assertEquals("Hello world!\nHow are you?", cues.get(0).text);

        assertEquals(2, cues.get(1).index);
        assertEquals("00:00:05,500", cues.get(1).startTime);
        assertEquals("00:00:08,100", cues.get(1).endTime);
        assertEquals("I'm fine, thanks.", cues.get(1).text);
    }

    @Test
    public void parseCuesHandlesWebVttHeadersNotesAndShortTimestamps() {
        String rawVtt = "WEBVTT - English\n\n"
                + "NOTE This comment block should be skipped\n\n"
                + "STYLE\n::cue { color: white; }\n\n"
                + "01:12.345 --> 01:15.678 align:center\n"
                + "First VTT line\n\n"
                + "5\n"
                + "1:02:03.400 --> 1:02:06.500\n"
                + "Second VTT line\n";

        List<SrtAiTranslator.Cue> cues = SrtAiTranslator.parseCues(rawVtt);
        assertEquals(2, cues.size());

        assertEquals(1, cues.get(0).index);
        assertEquals("00:01:12,345", cues.get(0).startTime);
        assertEquals("00:01:15,678", cues.get(0).endTime);
        assertEquals("First VTT line", cues.get(0).text);

        assertEquals(5, cues.get(1).index);
        assertEquals("01:02:03,400", cues.get(1).startTime);
        assertEquals("01:02:06,500", cues.get(1).endTime);
        assertEquals("Second VTT line", cues.get(1).text);
    }

    @Test
    public void formatAsSrtBuildsValidSrtFromTranslatedCues() {
        List<SrtAiTranslator.Cue> cues = Arrays.asList(
                new SrtAiTranslator.Cue(1, "00:00:01,000", "00:00:03,500", "مرحباً بكم\nكيف حالكم؟"),
                new SrtAiTranslator.Cue(2, "00:00:04,000", "00:00:06,000", "بخير، شكراً.")
        );

        String formatted = SrtAiTranslator.formatAsSrt(cues);
        String expected = "1\n"
                + "00:00:01,000 --> 00:00:03,500\n"
                + "مرحباً بكم\n"
                + "كيف حالكم؟\n\n"
                + "2\n"
                + "00:00:04,000 --> 00:00:06,000\n"
                + "بخير، شكراً.\n\n";
        assertEquals(expected, formatted);
        assertEquals("", SrtAiTranslator.formatAsSrt(null));
    }

    @Test
    public void parseNumberedResponseExtractsBracketedAndFallbackNumberedLines() {
        String aiOutput = "[1] مرحباً بالعالم\n"
                + "2. السطر الثاني\n"
                + "تتمة السطر الثاني\n"
                + "[3] هل أنت مستعد؟\n";

        Map<Integer, String> parsed = SrtAiTranslator.parseNumberedResponse(aiOutput, 3);
        assertEquals(3, parsed.size());
        assertEquals("مرحباً بالعالم", parsed.get(1));
        assertEquals("السطر الثاني\nتتمة السطر الثاني", parsed.get(2));
        assertEquals("هل أنت مستعد؟", parsed.get(3));
    }

    @Test
    public void parseCuesSplitsSingleNewlineAdjacentCuesAndPreservesNumericDialogue() {
        String messySrt = "\uFEFF1\n"
                + "0:00:01,25 --> 0:00:03,5\n"
                + "Answer is:\n"
                + "42\n"
                // Adjacent cue 2 separated by ONLY a single newline (no blank line!) + RTL mark
                + "\u200F2\n"
                + "00:00:04:000 --> 00:00:06:100\n"
                + "Second adjacent cue\n"
                // Adjacent cue 3 without numeric index AND without blank line!
                + "00:00:07,000 --> 00:00:09,000\n"
                + "Third indexless cue\n";

        List<SrtAiTranslator.Cue> cues = SrtAiTranslator.parseCues(messySrt);
        assertEquals(3, cues.size());

        assertEquals(1, cues.get(0).index);
        assertEquals("00:00:01,250", cues.get(0).startTime);
        assertEquals("00:00:03,500", cues.get(0).endTime);
        assertEquals("Answer is:\n42", cues.get(0).text);

        assertEquals(2, cues.get(1).index);
        assertEquals("00:00:04,000", cues.get(1).startTime);
        assertEquals("00:00:06,100", cues.get(1).endTime);
        assertEquals("Second adjacent cue", cues.get(1).text);

        assertEquals(3, cues.get(2).index);
        assertEquals("00:00:07,000", cues.get(2).startTime);
        assertEquals("00:00:09,000", cues.get(2).endTime);
        assertEquals("Third indexless cue", cues.get(2).text);
    }

    @Test
    public void translateTextSplitsMergedBatchAndRemembersDeepSeekChatFallback() throws Exception {
        Context mockCtx = mock(Context.class);
        when(mockCtx.getApplicationContext()).thenReturn(mockCtx);
        when(mockCtx.getCacheDir()).thenReturn(tempFolder.newFolder("cache"));
        Map<String, SharedPreferences> spMap = new HashMap<>();
        when(mockCtx.getSharedPreferences(anyString(), anyInt())).thenAnswer(inv -> {
            String name = inv.getArgument(0);
            SharedPreferences sp = spMap.get(name);
            if (sp == null) {
                sp = new com.myplyr.mobile.e2e.harness.InMemorySharedPreferences();
                spMap.put(name, sp);
            }
            return sp;
        });
        new SettingsStore(mockCtx).setDeepSeekApiKey("sk-test-srt-batch");

        OkHttpClient mockHttp = new OkHttpClient.Builder()
                .addInterceptor(chain -> {
                    Buffer buf = new Buffer();
                    if (chain.request().body() != null) {
                        chain.request().body().writeTo(buf);
                    }
                    String model;
                    String userPrompt;
                    try {
                        JSONObject req = new JSONObject(buf.readUtf8());
                        model = req.optString("model", "");
                        userPrompt = req.getJSONArray("messages").getJSONObject(1).getString("content");
                    } catch (org.json.JSONException je) {
                        throw new java.io.IOException(je);
                    }
                    if (!SrtAiTranslator.DEEPSEEK_CHAT_MODEL.equals(model)) {
                        return new Response.Builder()
                                .request(chain.request())
                                .protocol(Protocol.HTTP_1_1)
                                .code(404)
                                .message("Not Found")
                                .body(ResponseBody.create("{\"error\":\"no model\"}",
                                        MediaType.parse("application/json")))
                                .build();
                    }
                    // Count how many [i] cue lines are in this sub-batch
                    int itemCount = 0;
                    for (int k = 1; k <= 10; k++) {
                        if (userPrompt.contains("\n[" + k + "] ")) itemCount = k;
                    }
                    StringBuilder content = new StringBuilder();
                    if (itemCount >= 6) {
                        // Simulate LLM merging cues 2 & 3 so [6] is missing!
                        for (int k = 1; k <= 5; k++) {
                            content.append("[").append(k).append("] مدمج ").append(k).append("\\n");
                        }
                    } else {
                        // Sub-batches of size <= 3 return exact 1..itemCount alignment
                        for (int k = 1; k <= itemCount; k++) {
                            String marker = "\n[" + k + "] ";
                            int idx = userPrompt.indexOf(marker);
                            int end = userPrompt.indexOf('\n', idx + marker.length());
                            String srcLine = userPrompt.substring(idx + marker.length(), end > idx ? end : userPrompt.length()).trim();
                            content.append("[").append(k).append("] ترجمة:").append(srcLine).append("\\n");
                        }
                    }
                    String json = "{\"choices\":[{\"message\":{\"content\":\"" + content + "\"}}]}";
                    return new Response.Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body(ResponseBody.create(json, MediaType.parse("application/json")))
                            .build();
                })
                .build();

        SrtAiTranslator.resetStateForTest(0L);
        SrtAiTranslator.setHttpClientForTest(mockHttp);
        try {
            StringBuilder rawSrt = new StringBuilder();
            for (int i = 1; i <= 6; i++) {
                rawSrt.append(i).append("\n")
                        .append(String.format(java.util.Locale.US, "00:00:%02d,000 --> 00:00:%02d,800\n", i * 2, i * 2))
                        .append("Line_").append(i).append("\n\n");
            }

            CountDownLatch latch = new CountDownLatch(1);
            AtomicReference<String> outSrt = new AtomicReference<>();
            AtomicReference<String> errMsg = new AtomicReference<>();
            SrtAiTranslator.translateText(mockCtx, rawSrt.toString(), "split-test", new SrtAiTranslator.Callback() {
                @Override
                public void onProgress(int translatedCues, int totalCues) {
                }

                @Override
                public void onSuccess(File translatedSrtFile, String translatedSrtContent) {
                    outSrt.set(translatedSrtContent);
                    latch.countDown();
                }

                @Override
                public void onError(String message) {
                    errMsg.set(message);
                    latch.countDown();
                }
            });

            assertTrue(latch.await(5, TimeUnit.SECONDS));
            assertNull("Batch split recovery must succeed without error: " + errMsg.get(), errMsg.get());
            assertNotNull(outSrt.get());
            assertEquals(3, SrtAiTranslator.preferredVariantIndexForTest());

            List<SrtAiTranslator.Cue> finalCues = SrtAiTranslator.parseCues(outSrt.get());
            assertEquals(6, finalCues.size());
            for (int i = 0; i < 6; i++) {
                assertEquals("ترجمة:Line_" + (i + 1), finalCues.get(i).text);
            }
        } finally {
            SrtAiTranslator.setHttpClientForTest(null);
            SrtAiTranslator.resetStateForTest(700L);
        }
    }

    @Test
    public void parseNumberedResponseStripsMarkdownCodeFencesAndParseCuesKeepsNotePrefixedCueIds() {
        String fencedOutput = "```text\n"
                + "[1] السطر الأول المترجم\n"
                + "[2] السطر الثاني المترجم\n"
                + "```\n";
        Map<Integer, String> parsed = SrtAiTranslator.parseNumberedResponse(fencedOutput, 2);
        assertEquals(2, parsed.size());
        assertEquals("السطر الأول المترجم", parsed.get(1));
        assertEquals("Trailing markdown fence must never be appended to the final cue",
                "السطر الثاني المترجم", parsed.get(2));

        String vttWithNoteId = "WEBVTT\n\n"
                + "NOTE Real comment block\n\n"
                + "NOTE_CUE_1\n"
                + "00:00:02.000 --> 00:00:04.000\n"
                + "Valid cue with NOTE_ prefix ID\n";
        List<SrtAiTranslator.Cue> cues = SrtAiTranslator.parseCues(vttWithNoteId);
        assertEquals(1, cues.size());
        assertEquals("Valid cue with NOTE_ prefix ID", cues.get(0).text);
    }
}
