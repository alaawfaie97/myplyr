package com.myplyr.mobile;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.myplyr.mobile.compose.SocialDownloadActions;
import com.myplyr.mobile.compose.SocialDownloadComposeController;
import com.myplyr.mobile.compose.SocialDownloadComposeHost;
import com.myplyr.mobile.compose.SocialDownloadUiState;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class SocialDownloadActivity extends AppCompatActivity {

    private SettingsStore settingsStore;
    private SocialDownloadComposeController composeController;

    private String urlInput = "";
    private boolean isResolving = false;
    private String errorMessage = null;
    private YtdlpExtractor.MediaInfo currentMedia;
    private boolean isFromShareIntent = false;
    private boolean postDownloadVisible = false;
    private int qualityPickerRequestSeq = 0;
    private int resolveSeq = 0;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        settingsStore = new SettingsStore(this);
        setTheme(settingsStore.getThemeResId());
        super.onCreate(savedInstanceState);

        composeController = SocialDownloadComposeHost.attach(
                this,
                buildUiState(),
                createActions()
        );

        handleIncomingIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIncomingIntent(intent);
    }

    private SocialDownloadUiState buildUiState() {
        String themeId = settingsStore != null ? settingsStore.getAppTheme() : SettingsStore.THEME_DEFAULT;
        return new SocialDownloadUiState(
                themeId,
                urlInput,
                isResolving,
                errorMessage,
                currentMedia,
                postDownloadVisible,
                qualityPickerRequestSeq
        );
    }

    private void refreshUi() {
        if (composeController != null && !isFinishing() && !isDestroyed()) {
            composeController.updateState(buildUiState());
        }
    }

    private SocialDownloadActions createActions() {
        return new SocialDownloadActions() {
            @Override
            public void onBack() {
                finish();
            }

            @Override
            public void onUrlChange(@NonNull String url) {
                urlInput = url;
                refreshUi();
            }

            @Override
            public void onClear() {
                resolveSeq++;
                isResolving = false;
                urlInput = "";
                currentMedia = null;
                errorMessage = null;
                postDownloadVisible = false;
                refreshUi();
            }

            @Override
            public void onPaste() {
                ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip() != null && cm.getPrimaryClip().getItemCount() > 0) {
                    ClipData.Item item = cm.getPrimaryClip().getItemAt(0);
                    if (item.getText() != null) {
                        String raw = item.getText().toString().trim();
                        String extracted = extractUrl(raw);
                        urlInput = extracted != null ? extracted : raw;
                        refreshUi();
                    }
                }
            }

            @Override
            public void onResolve(@NonNull String url) {
                String trimmed = url.trim();
                if (trimmed.isEmpty()) {
                    errorMessage = getString(R.string.social_error_invalid_url);
                    refreshUi();
                    return;
                }
                isFromShareIntent = false;
                startResolving(trimmed);
            }

            @Override
            public void onStartDownload(@NonNull String title, @NonNull String url, @Nullable String formatId, boolean audioOnly) {
                startDownload(title, url, formatId, audioOnly);
            }

            @Override
            public void onViewDownloads() {
                startActivity(new Intent(SocialDownloadActivity.this, DownloadsActivity.class));
            }
        };
    }

    private void handleIncomingIntent(Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        String url = null;

        String mime = intent.getType();
        if (Intent.ACTION_SEND.equals(action) && mime != null && mime.toLowerCase(Locale.ROOT).startsWith("text/plain")) {
            url = extractUrl(intent.getStringExtra(Intent.EXTRA_TEXT));
            isFromShareIntent = true;
        } else if (intent.hasExtra("url")) {
            url = intent.getStringExtra("url");
        } else if (Intent.ACTION_VIEW.equals(action) && intent.getData() != null) {
            url = intent.getData().toString();
        }

        if (url != null && !url.trim().isEmpty()) {
            urlInput = url.trim();
            startResolving(urlInput);
        }
    }

    private void startResolving(String url) {
        final int seq = ++resolveSeq;
        isResolving = true;
        currentMedia = null;
        errorMessage = null;
        postDownloadVisible = false;
        refreshUi();

        YtdlpExtractor.extract(this, url, new YtdlpExtractor.Callback() {
            @Override
            public void onSuccess(YtdlpExtractor.MediaInfo mediaInfo) {
                if (seq != resolveSeq || isFinishing() || isDestroyed()) return;
                isResolving = false;
                currentMedia = mediaInfo;
                errorMessage = null;
                if (isFromShareIntent && mediaInfo.videoFormats != null && !mediaInfo.videoFormats.isEmpty()) {
                    qualityPickerRequestSeq++;
                }
                refreshUi();
            }

            @Override
            public void onError(String arabicMessage) {
                if (seq != resolveSeq || isFinishing() || isDestroyed()) return;
                isResolving = false;
                currentMedia = null;
                errorMessage = arabicMessage != null ? arabicMessage : getString(R.string.social_error_network);
                refreshUi();
            }
        });
    }

    private void startDownload(String title, String url, String formatId, boolean audioOnly) {
        if (url == null || url.trim().isEmpty()) {
            Toast.makeText(this, R.string.download_failed, Toast.LENGTH_SHORT).show();
            return;
        }

        try {
            Intent intent = new Intent(this, DownloadService.class);
            intent.setAction(DownloadService.ACTION_START_DOWNLOAD);
            intent.putExtra(DownloadService.EXTRA_TITLE, title);
            intent.putExtra(DownloadService.EXTRA_URL, url);
            if (formatId != null && !formatId.isEmpty()) {
                intent.putExtra(DownloadService.EXTRA_FORMAT, formatId);
            }
            intent.putExtra(DownloadService.EXTRA_AUDIO_ONLY, audioOnly);
            if (currentMedia != null && currentMedia.thumbnailUrl != null) {
                intent.putExtra(DownloadService.EXTRA_ICON, currentMedia.thumbnailUrl);
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(intent);
            } else {
                startService(intent);
            }

            Toast.makeText(this, R.string.social_download_started, Toast.LENGTH_SHORT).show();
            postDownloadVisible = true;
            refreshUi();
        } catch (Exception e) {
            String err = e.getMessage() != null ? e.getMessage() : getString(R.string.download_failed);
            Toast.makeText(this, getString(R.string.download_failed) + ": " + err, Toast.LENGTH_LONG).show();
        }
    }

    private static String extractUrl(String text) {
        if (text == null) return null;
        Matcher m = Pattern.compile("https?://[^\\s<>\"']+").matcher(text);
        return m.find() ? m.group() : null;
    }
}
