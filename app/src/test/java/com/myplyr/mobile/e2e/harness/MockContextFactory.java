package com.myplyr.mobile.e2e.harness;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Resources;
import org.mockito.Mockito;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.when;

/**
 * Factory for creating mock Contexts with real in-memory preferences and temp directories.
 */
public class MockContextFactory {
    private static final Map<String, InMemorySharedPreferences> PREFS_REGISTRY = new ConcurrentHashMap<>();
    private static File tempFilesDir;

    public static synchronized Context createMockContext() {
        Context context = Mockito.mock(Context.class);
        Context appContext = Mockito.mock(Context.class);

        when(context.getApplicationContext()).thenReturn(appContext);
        when(appContext.getApplicationContext()).thenReturn(appContext);

        if (tempFilesDir == null) {
            try {
                tempFilesDir = Files.createTempDirectory("myplyr_test_files").toFile();
                tempFilesDir.deleteOnExit();
            } catch (IOException e) {
                tempFilesDir = new File(System.getProperty("java.io.tmpdir"), "myplyr_test_files");
                tempFilesDir.mkdirs();
            }
        }

        when(context.getFilesDir()).thenReturn(tempFilesDir);
        when(appContext.getFilesDir()).thenReturn(tempFilesDir);
        when(context.getCacheDir()).thenReturn(tempFilesDir);
        when(appContext.getCacheDir()).thenReturn(tempFilesDir);
        when(context.getPackageName()).thenReturn("com.myplyr.mobile");
        when(appContext.getPackageName()).thenReturn("com.myplyr.mobile");

        when(context.getSharedPreferences(anyString(), anyInt())).thenAnswer(invocation -> {
            String name = invocation.getArgument(0);
            return PREFS_REGISTRY.computeIfAbsent(name, k -> new InMemorySharedPreferences());
        });

        when(appContext.getSharedPreferences(anyString(), anyInt())).thenAnswer(invocation -> {
            String name = invocation.getArgument(0);
            return PREFS_REGISTRY.computeIfAbsent(name, k -> new InMemorySharedPreferences());
        });

        Resources resources = Mockito.mock(Resources.class);
        when(context.getResources()).thenReturn(resources);
        when(appContext.getResources()).thenReturn(resources);
        when(resources.getString(anyInt())).thenReturn("Test String");
        when(resources.getString(anyInt(), any())).thenReturn("Test String Formatted");

        return context;
    }

    public static synchronized void reset() {
        PREFS_REGISTRY.clear();
        if (tempFilesDir != null && tempFilesDir.exists()) {
            File[] files = tempFilesDir.listFiles();
            if (files != null) {
                for (File f : files) f.delete();
            }
        }
    }
}
