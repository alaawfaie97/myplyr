package com.myplyr.mobile;

import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.myplyr.mobile.i18n.T;

/**
 * يعرض ملخص الحلقة (عربي + إنجليزي اختياري) مع نسخ ومشاركة.
 */
public class EpisodeSummarySheet extends BottomSheetDialogFragment {

    private static final String ARG_TITLE = "title";
    private static final String ARG_SEASON = "season";
    private static final String ARG_EPISODE = "episode";
    private static final String ARG_RAW = "raw";

    private TextView tvArabic;
    private TextView tvEnglish;
    private TextView tvSource;
    private TextView tvEpisode;
    private ProgressBar progress;

    private String lastArabic = null;
    private String lastEnglish = null;

    public static EpisodeSummarySheet newInstance(String title, int season, int episode, String rawName) {
        EpisodeSummarySheet f = new EpisodeSummarySheet();
        Bundle b = new Bundle();
        b.putString(ARG_TITLE, title);
        b.putInt(ARG_SEASON, season);
        b.putInt(ARG_EPISODE, episode);
        b.putString(ARG_RAW, rawName);
        f.setArguments(b);
        return f;
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        BottomSheetDialog dialog = new BottomSheetDialog(requireContext());
        View v = LayoutInflater.from(getContext()).inflate(R.layout.dialog_episode_summary, null);
        dialog.setContentView(v);
        dialog.setOnShowListener(di -> {
            FrameLayout bottomSheet = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
            if (bottomSheet != null) {
                bottomSheet.setBackgroundColor(Color.TRANSPARENT);
                BottomSheetBehavior<FrameLayout> behavior = BottomSheetBehavior.from(bottomSheet);
                behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
                behavior.setSkipCollapsed(true);
                int maxSheetWidth = getResources().getDimensionPixelSize(R.dimen.sheet_max_width);
                int screenWidth = getResources().getDisplayMetrics().widthPixels;
                if (screenWidth > maxSheetWidth) {
                    ViewGroup.LayoutParams bLp = bottomSheet.getLayoutParams();
                    if (bLp != null) {
                        bLp.width = maxSheetWidth;
                        bottomSheet.setLayoutParams(bLp);
                    }
                }
            }
        });

        View scrollSummaryBody = v.findViewById(R.id.scroll_summary_body);
        if (scrollSummaryBody != null) {
            final int maxBodyHeightPx = Math.min(
                    Math.round(getResources().getDisplayMetrics().heightPixels * 0.50f),
                    Math.round(360f * getResources().getDisplayMetrics().density));
            scrollSummaryBody.addOnLayoutChangeListener((sv, l, t, r, b, ol, ot, or, ob) -> {
                if ((b - t) > maxBodyHeightPx) {
                    ViewGroup.LayoutParams sLp = sv.getLayoutParams();
                    if (sLp != null && sLp.height != maxBodyHeightPx) {
                        sLp.height = maxBodyHeightPx;
                        sv.post(() -> sv.setLayoutParams(sLp));
                    }
                }
            });
        }

        tvArabic = v.findViewById(R.id.tv_summary_arabic);
        tvEnglish = v.findViewById(R.id.tv_summary_english);
        tvSource = v.findViewById(R.id.tv_summary_source);
        tvEpisode = v.findViewById(R.id.tv_summary_episode);
        progress = v.findViewById(R.id.summary_progress);
        UiPolish.enableTabularNums(tvEpisode);

        Bundle a = getArguments();
        String title = a != null ? a.getString(ARG_TITLE) : "";
        int season = a != null ? a.getInt(ARG_SEASON) : -1;
        int episode = a != null ? a.getInt(ARG_EPISODE) : -1;
        String raw = a != null ? a.getString(ARG_RAW) : title;

        if (season > 0 && episode > 0) {
            tvEpisode.setText(String.format(java.util.Locale.US, T.tr("%s — الموسم %d • الحلقة %d", "%s — Season %d • Episode %d"),
                    title, season, episode));
            tvEpisode.setVisibility(View.VISIBLE);
        }

        View btnClose = v.findViewById(R.id.btn_summary_close);
        View btnCopy = v.findViewById(R.id.btn_summary_copy);
        View btnShare = v.findViewById(R.id.btn_summary_share);
        int focusColor = UiPolish.resolveThemeColor(
                requireContext(),
                androidx.appcompat.R.attr.colorPrimary,
                ContextCompat.getColor(requireContext(), R.color.accent));
        for (View action : new View[]{btnClose, btnCopy, btnShare}) {
            UiPolish.attachSpringTouch(action);
            UiPolish.attachFocusRing(action, focusColor, 20f);
        }

        btnClose.setOnClickListener(x -> {
            x.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            dismiss();
        });

        btnCopy.setOnClickListener(x -> {
            x.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            String text = lastArabic != null ? lastArabic : lastEnglish;
            if (text == null || text.isEmpty()) return;
            ClipboardManager cm = (ClipboardManager) requireContext().getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("summary", text));
                Toast.makeText(getContext(), getString(R.string.ui_done_copy), Toast.LENGTH_SHORT).show();
            }
        });

        btnShare.setOnClickListener(x -> {
            x.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            String text = lastArabic != null ? lastArabic : lastEnglish;
            if (text == null || text.isEmpty()) return;
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("text/plain");
            i.putExtra(Intent.EXTRA_TEXT, text);
            startActivity(Intent.createChooser(i, getString(R.string.summary_share)));
        });

        String apiKey = new SettingsStore(requireContext()).getDeepSeekApiKey();
        new EpisodeSummaryClient().fetch(apiKey, title, season, episode, raw,
                new EpisodeSummaryClient.Callback() {
                    @Override
                    public void onResult(String arabic, String english, String sourceNote) {
                        if (!isAdded()) return;
                        progress.setVisibility(View.GONE);
                        lastArabic = arabic;
                        lastEnglish = english;

                        if (arabic != null && !arabic.isEmpty()) {
                            tvArabic.setText(arabic);
                        } else if (english != null && !english.isEmpty()) {
                            tvArabic.setText(english);
                        }

                        if (english != null && !english.isEmpty() && arabic != null && !arabic.isEmpty()) {
                            tvEnglish.setVisibility(View.VISIBLE);
                            tvEnglish.setText(getString(R.string.summary_english_label) + "\n" + english);
                        }
                        if (sourceNote != null && !sourceNote.isEmpty()) {
                            tvSource.setText(sourceNote);
                            tvSource.setVisibility(View.VISIBLE);
                        }
                    }

                    @Override
                    public void onError(String message) {
                        if (!isAdded()) return;
                        progress.setVisibility(View.GONE);
                        tvArabic.setText(message);
                    }
                });

        return dialog;
    }
}
