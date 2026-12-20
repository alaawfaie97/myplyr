package com.myplyr.mobile;

import android.content.Context;

import androidx.annotation.Nullable;

import com.myplyr.mobile.compose.IptvDetailsComposeSheet;

import java.util.List;

/**
 * عارض تفاصيل الفيلم/المسلسل عبر ورقة Jetpack Compose Material 3 السفلية.
 */
public class IptvDetailsDialog {

    public interface OnSeriesClickListener {
        void onSeriesClick(IptvModels.Item seriesItem);
    }

    public static void show(
            Context context,
            IptvApiClient apiClient,
            IptvStore store,
            IptvModels.Item item,
            String server,
            List<String> mirrors,
            String username,
            String password,
            OnSeriesClickListener seriesListener
    ) {
        show(context, apiClient, store, item, server, mirrors, username, password, seriesListener, null);
    }

    public static void show(
            Context context,
            IptvApiClient apiClient,
            IptvStore store,
            IptvModels.Item item,
            String server,
            List<String> mirrors,
            String username,
            String password,
            OnSeriesClickListener seriesListener,
            @Nullable String categoryName
    ) {
        if (context == null || item == null) return;
        IptvDetailsComposeSheet.show(
                context,
                apiClient,
                store,
                item,
                server,
                mirrors,
                username,
                password,
                seriesListener,
                categoryName
        );
    }
}
