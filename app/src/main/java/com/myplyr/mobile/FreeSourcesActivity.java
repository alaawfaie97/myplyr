package com.myplyr.mobile;

import android.content.SharedPreferences;
import android.os.Bundle;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.myplyr.mobile.compose.FreeSourcesActions;
import com.myplyr.mobile.compose.FreeSourcesComposeController;
import com.myplyr.mobile.compose.FreeSourcesComposeHost;
import com.myplyr.mobile.compose.FreeSourcesUiState;
import com.myplyr.mobile.i18n.T;

/**
 * v7.23.0 — شاشة المصادر المجانية (بث علني) بديل الطوارئ عند انتهاء الاشتراك.
 *
 * الشاشة لا تحتاج شبكة للعرض: الكتالوج مدمج في assets. الفحص تحسين اختياري
 * يعمل خلفياً كل أسبوع (أو بالزر) ونتائجه تُخزَّن للعرض فقط.
 */
public class FreeSourcesActivity extends AppCompatActivity {

    private static final String PREFS = "myplyr_free_sources";
    private static final String KEY_ONLY_HEALTHY = "only_healthy";

    private SettingsStore settingsStore;
    private SharedPreferences prefs;
    private FreeSourcesComposeController composeController;

    private boolean onlyHealthy = true;
    private boolean scanning = false;
    private String statusText = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        settingsStore = new SettingsStore(this);
        try {
            setTheme(settingsStore.getThemeResId());
        } catch (Throwable ignored) {
        }
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        onlyHealthy = prefs.getBoolean(KEY_ONLY_HEALTHY, true);
        composeController = FreeSourcesComposeHost.attach(this, buildUiState(), createActions());
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (FreeSources.attachIfScanning(scanCallback())) {
            scanning = true;
            statusText = getString(R.string.free_sources_scanning);
            refreshUi();
        } else if (FreeSources.isStale(this) && !scanning) {
            runScan(null);
        } else {
            if (scanning && !FreeSources.isScanning()) {
                scanning = false;
                statusText = "";
            }
            refreshUi();
        }
    }

    private FreeSourcesActions createActions() {
        return new FreeSourcesActions() {
            @Override
            public void onBack() {
                finish();
            }

            @Override
            public void onToggleHealthy(boolean value) {
                onlyHealthy = value;
                prefs.edit().putBoolean(KEY_ONLY_HEALTHY, value).apply();
                refreshUi();
            }

            @Override
            public void onRefresh() {
                if (scanning || FreeSources.isScanning()) return;
                runScan(null);
            }

            @Override
            public void onOpenArchiveVod() {
                UiPolish.startSmooth(FreeSourcesActivity.this,
                        new android.content.Intent(FreeSourcesActivity.this, ArchiveVodActivity.class));
            }

            @Override
            public void onOpenStremio() {
                openStremioWithStreams();
            }

            @Override
            public void onAdd(FreeSources.Source source) {
                long id = FreeSources.add(FreeSourcesActivity.this, source, null);
                if (id == -2L) {
                    toast(getString(R.string.free_sources_exists));
                } else if (id > 0L) {
                    toast(getString(R.string.free_sources_added));
                } else {
                    toast(getString(R.string.free_sources_add_failed));
                }
                refreshUi();
            }
        };
    }

    private FreeSources.Callback scanCallback() {
        return (checked, healthy) -> {
            if (isFinishing() || isDestroyed()) return;
            scanning = false;
            statusText = getString(R.string.free_sources_scan_done, checked, healthy);
            refreshUi();
        };
    }

    /**
     * يفتح Stremio، ويضمن أولاً وجود إضافة مصادر (Streams).
     * الافتراضي في التطبيق Cinemeta + OpenSubtitles فقط ⇒ بلا مصدر بث لا يوجد
     * ما يُشغَّل. لذا نثبّت Torrentio مرة واحدة (نفس بروتوكول v3) ثم نفتح.
     */
    private void openStremioWithStreams() {
        final StremioStore stremio = StremioStore.get(this);
        if (stremio.hasEnabledStreamAddon()) {
            UiPolish.startSmooth(this, new android.content.Intent(this, StremioActivity.class));
            return;
        }
        toast(T.tr("جارٍ تفعيل مصادر البث المجانية…", "Enabling free streaming sources…"));
        final String manifestUrl = "https://torrentio.strem.fun/manifest.json";
        new Thread(() -> {
            boolean ok = false;
            try {
                StremioModels.AddonManifest manifest = StremioClient.fetchManifest(manifestUrl);
                if (manifest != null) {
                    stremio.addOrUpdateAddon(manifest);
                    stremio.setAddonEnabled(manifest.transportUrl, true);
                    ok = true;
                }
            } catch (Throwable ignored) {
            }
            final boolean installed = ok;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (!installed) {
                    toast(T.tr("تعذّر تفعيل مصادر البث — افتح Stremio وأضف إضافة بنفسك", "Couldn't enable streaming sources — open Stremio and add the add-on yourself"));
                }
                UiPolish.startSmooth(FreeSourcesActivity.this,
                        new android.content.Intent(FreeSourcesActivity.this, StremioActivity.class));
            });
        }, "myplyr-stremio-setup").start();
    }

    /** يفحص الكتالوج كله (أو مصدراً واحداً) ثم يعيد بناء الواجهة. */
    private void runScan(FreeSources.Source single) {
        scanning = true;
        statusText = getString(R.string.free_sources_scanning);
        refreshUi();
        FreeSources.Callback cb = scanCallback();
        if (single != null) {
            FreeSources.refreshOne(this, single, cb);
        } else {
            FreeSources.refresh(this, cb);
        }
    }

    private void refreshUi() {
        if (composeController == null) return;
        composeController.updateState(buildUiState());
    }

    private FreeSourcesUiState buildUiState() {
        String themeId = settingsStore != null ? settingsStore.getAppTheme() : SettingsStore.THEME_DEFAULT;
        return FreeSourcesComposeHost.buildState(
                this,
                themeId,
                onlyHealthy,
                scanning,
                statusText,
                FreeSources.lastFetchedAt(this)
        );
    }

    private void toast(String message) {
        try {
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
        } catch (Throwable ignored) {
        }
    }
}
