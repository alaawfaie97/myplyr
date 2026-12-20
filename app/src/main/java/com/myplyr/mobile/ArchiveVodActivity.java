package com.myplyr.mobile;

import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;

import androidx.annotation.OptIn;
import androidx.appcompat.app.AppCompatActivity;
import androidx.media3.common.util.UnstableApi;

import com.myplyr.mobile.compose.ArchiveVodActions;
import com.myplyr.mobile.compose.ArchiveVodComposeController;
import com.myplyr.mobile.compose.ArchiveVodComposeHost;
import com.myplyr.mobile.compose.ArchiveVodUiState;

import java.util.ArrayList;
import java.util.List;

/**
 * v7.23.1 — أفلام ومسلسلات مجانية من أرشيف الإنترنت.
 *
 * الشاشة بحثية: تصنيفات جاهزة (مسلسلات عربية أولاً) + حقل بحث حر،
 * والنتيجة تستمر بصفحات عند التمرير. الضغط على عنصر يحلّ ملف MP4
 * من metadata ثم يفتح PlayerActivity برابط مباشر يدعم Range.
 */
public class ArchiveVodActivity extends AppCompatActivity {

    private static final String DEFAULT_PRESET = "series_ar";

    private SettingsStore settingsStore;
    private ArchiveVodComposeController composeController;

    private final List<ArchiveVod.Item> items = new ArrayList<>();
    private String presetId = DEFAULT_PRESET;
    private String query = "";
    private String activeQuery = "";
    private int page = 1;
    private int lastPageSize = 0;
    private boolean loading = false;
    private boolean loadingMore = false;
    private String statusText = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        settingsStore = new SettingsStore(this);
        try {
            setTheme(settingsStore.getThemeResId());
        } catch (Throwable ignored) {
        }
        super.onCreate(savedInstanceState);
        composeController = ArchiveVodComposeHost.attach(this, buildUiState(), createActions());
        reload();
    }

    private ArchiveVodActions createActions() {
        return new ArchiveVodActions() {
            @Override
            public void onBack() {
                finish();
            }

            @Override
            public void onQueryChange(String value) {
                query = value != null ? value : "";
                refreshUi();
            }

            @Override
            public void onSubmitSearch() {
                if (loading) return;
                activeQuery = query.trim();
                reload();
            }

            @Override
            public void onSelectPreset(String id) {
                if (loading) return;
                presetId = id;
                activeQuery = "";
                query = "";
                reload();
            }

            @Override
            public void onLoadMore() {
                if (loading || loadingMore || lastPageSize < ArchiveVod.PAGE_SIZE) return;
                loadPage(page + 1, true);
            }

            @Override
            public void onOpen(ArchiveVod.Item item) {
                openItem(item);
            }
        };
    }

    /** يعيد التحميل من الصفحة الأولى (تصنيف أو بحث). */
    private void reload() {
        items.clear();
        page = 1;
        lastPageSize = 0;
        loadPage(1, false);
    }

    private void loadPage(final int targetPage, final boolean append) {
        if (append) {
            loadingMore = true;
        } else {
            loading = true;
        }
        statusText = "";
        refreshUi();

        String q = !activeQuery.isEmpty() ? activeQuery : presetQuery(presetId);
        ArchiveVod.search(this, q, sortFor(q), targetPage, new ArchiveVod.SearchCallback() {
            @Override
            public void onSuccess(List<ArchiveVod.Item> result) {
                if (isFinishing() || isDestroyed()) return;
                loading = false;
                loadingMore = false;
                if (!append) {
                    items.clear();
                }
                if (result != null) {
                    java.util.Set<String> seen = new java.util.HashSet<>();
                    for (ArchiveVod.Item existing : items) seen.add(existing.id);
                    for (ArchiveVod.Item extra : result) {
                        if (extra != null && seen.add(extra.id)) items.add(extra);
                    }
                }
                page = targetPage;
                lastPageSize = result != null ? result.size() : 0;
                refreshUi();
            }

            @Override
            public void onError(String error) {
                if (isFinishing() || isDestroyed()) return;
                loading = false;
                loadingMore = false;
                statusText = error;
                refreshUi();
            }
        });
    }

    @OptIn(markerClass = UnstableApi.class)
    private void openItem(final ArchiveVod.Item item) {
        if (item == null) return;
        toast(getString(R.string.archive_vod_resolving));
        ArchiveVod.resolve(this, item.id, new ArchiveVod.ResolveCallback() {
            @Override
            public void onSuccess(String streamUrl, String title) {
                if (isFinishing() || isDestroyed()) return;
                Intent intent = new Intent(ArchiveVodActivity.this, PlayerActivity.class);
                intent.putExtra("url", streamUrl);
                intent.putExtra("name", (title == null || title.trim().isEmpty()) ? item.title : title);
                intent.putExtra("key", "archive:" + item.id);
                UiPolish.startSmooth(ArchiveVodActivity.this, intent);
            }

            @Override
            public void onError(String error) {
                if (isFinishing() || isDestroyed()) return;
                toast(error);
            }
        });
    }

    /** ترتيب النتائج: بحث حر يحتوي «مسلسل» يتجاور أبجدياً، وإلا ترتيب التصنيف. */
    private String sortFor(String q) {
        String needle = (q != null) ? q : "";
        if (activeQuery.isEmpty()) {
            for (ArchiveVod.Preset preset : ArchiveVod.presets()) {
                if (preset.id.equals(presetId)) return preset.sort;
            }
            return ArchiveVod.SORT_POPULAR;
        }
        return needle.contains("مسلسل") ? ArchiveVod.SORT_TITLE : ArchiveVod.SORT_POPULAR;
    }

    /** يحوّل معرّف التصنيف إلى استعلام؛ غير المعروف يعود للتصنيف الافتراضي. */
    private String presetQuery(String id) {
        for (ArchiveVod.Preset preset : ArchiveVod.presets()) {
            if (preset.id.equals(id)) return preset.query;
        }
        for (ArchiveVod.Preset preset : ArchiveVod.presets()) {
            if (preset.id.equals(DEFAULT_PRESET)) return preset.query;
        }
        return "mediatype:movies";
    }

    private void refreshUi() {
        if (composeController == null) return;
        composeController.updateState(buildUiState());
    }

    private ArchiveVodUiState buildUiState() {
        String themeId = settingsStore != null ? settingsStore.getAppTheme() : SettingsStore.THEME_DEFAULT;
        return ArchiveVodComposeHost.buildState(
                this,
                themeId,
                presetId,
                query,
                new ArrayList<>(items),
                loading,
                loadingMore,
                statusText,
                lastPageSize >= ArchiveVod.PAGE_SIZE
        );
    }

    private void toast(String message) {
        try {
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
        } catch (Throwable ignored) {
        }
    }
}
