package com.myplyr.mobile;

import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * مكون موحد للتحميل بجميع شاشات التطبيق:
 * 1) تصميم موحد: دائرة لف (ProgressBar) + نص وصفي قصير أسفله.
 * 2) تقليل مرات الظهور (Debounce ~600ms): العمليات السريعة لا تومض شاشة التحميل.
 * 3) منع التداخل: إخفاء المؤشرات والشاشات الأخرى أولاً — لا يظهر مؤشران معاً.
 */
public class UnifiedLoadingHelper {

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final View loadingContainer;
    private final TextView tvMessage;
    private final List<View> viewsToHide = new ArrayList<>();
    /** v7.15.1: آخر ظهور محفوظ لكل عنصر قبل إخفائه — كان hide() يُخفي المؤشر
     *  ولا يُعيد القوائم ⇒ شاشة سوداء بلا كروت ولا رسالة ولا دوّامة (كل تحميل > 600 مللي). */
    private final List<Integer> savedVisibility = new ArrayList<>();
    private Runnable pendingRunnable;
    private boolean isVisible = false;

    public UnifiedLoadingHelper(View loadingContainer, TextView tvMessage, View... viewsToHide) {
        this.loadingContainer = loadingContainer;
        this.tvMessage = tvMessage;
        if (viewsToHide != null) {
            this.viewsToHide.addAll(Arrays.asList(viewsToHide));
        }
    }

    public void addViewsToHide(View... views) {
        if (views != null) {
            this.viewsToHide.addAll(Arrays.asList(views));
        }
    }

    public void show(String message) {
        show(message, true);
    }

    public void show(String message, boolean debounce) {
        cancelPending();
        if (tvMessage != null && message != null) {
            tvMessage.setText(message);
        }

        if (!debounce) {
            applyShow();
            return;
        }

        pendingRunnable = this::applyShow;
        // لا تُظهر شاشة تحميل كاملة إذا استغرقت العملية أقل من ~600ms
        handler.postDelayed(pendingRunnable, 600);
    }

    private void applyShow() {
        isVisible = true;
        savedVisibility.clear();
        for (View v : viewsToHide) {
            if (v != null) {
                savedVisibility.add(v.getVisibility());
                v.setVisibility(View.GONE);
            } else {
                savedVisibility.add(View.GONE);
            }
        }
        if (loadingContainer != null) {
            if (loadingContainer.animate() != null) {
                UiPolish.animateVisibility(loadingContainer, true, 0);
            } else {
                loadingContainer.setVisibility(View.VISIBLE);
            }
        }
        if (tvMessage != null && tvMessage.animate() != null) {
            UiPolish.startPulseLoading(tvMessage);
        }
    }

    public void hide() {
        cancelPending();
        boolean wasVisible = isVisible;
        isVisible = false;
        if (tvMessage != null && tvMessage.animate() != null) {
            UiPolish.stopPulseLoading(tvMessage);
        }
        if (loadingContainer != null) {
            if (loadingContainer.animate() != null) {
                UiPolish.animateVisibility(loadingContainer, false, 0);
            } else {
                loadingContainer.setVisibility(View.GONE);
            }
        }
        // نُعيد ما أخفيناه — بلا هذا تبقى القوائم GONE بعد أي تحميل أطول من 600 مللي
        if (wasVisible) {
            for (int i = 0; i < viewsToHide.size(); i++) {
                View v = viewsToHide.get(i);
                if (v == null) continue;
                int prev = (i < savedVisibility.size()) ? savedVisibility.get(i) : View.VISIBLE;
                v.setVisibility(prev);
            }
            savedVisibility.clear();
        }
    }

    private void cancelPending() {
        if (pendingRunnable != null) {
            handler.removeCallbacks(pendingRunnable);
            pendingRunnable = null;
        }
    }

    public boolean isVisible() {
        return isVisible;
    }
}
