package com.myplyr.mobile;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.progressindicator.LinearProgressIndicator;

import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * v7.12.13: حوار «حضّر القوائم» — يعرض حالة كل قسم (عدد العناصر + وقت آخر
 * تحضير) وزر واحد ينزّل الكتالوج كاملاً مرة واحدة ويخزّنه في الجهاز.
 *
 * بلا ملف تخطيط: يُبنى برمجياً ليبقى التغيير محصوراً بملف واحد.
 */
public final class IptvPrepDialog {

    private IptvPrepDialog() {
    }

    private static String labelOf(Context context, String section) {
        if ("vod".equalsIgnoreCase(section)) return context.getString(R.string.iptv_prep_vod_label);
        if ("live".equalsIgnoreCase(section)) return context.getString(R.string.iptv_prep_live_label);
        return context.getString(R.string.iptv_prep_series_label);
    }

    private static int iconOf(String section) {
        if ("vod".equalsIgnoreCase(section)) return R.drawable.ic_play;
        if ("live".equalsIgnoreCase(section)) return R.drawable.ic_live;
        return R.drawable.ic_tv;
    }

    private static String countText(int n) {
        return String.format(Locale.US, "%,d", n);
    }

    private static String ageText(long builtAt) {
        if (builtAt <= 0) return "غير محضّرة";
        long mins = Math.max(0L, (System.currentTimeMillis() - builtAt) / 60000L);
        if (mins < 1) return "قبل ثوانٍ";
        if (mins < 60) return "قبل " + mins + " دقيقة";
        long hours = mins / 60;
        if (hours < 24) return "قبل " + hours + " ساعة";
        return "قبل " + (hours / 24) + " يوم";
    }

    private static GradientDrawable roundedCardBg(int fillColor, int strokeColor, int radiusPx, int strokePx) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setColor(fillColor);
        d.setCornerRadius(radiusPx);
        if (strokePx > 0) {
            d.setStroke(strokePx, strokeColor);
        }
        return d;
    }

    public static void show(final Context context, final IptvApiClient client,
                            final JSONObject subscription) {
        if (context == null || subscription == null) return;
        final long subId = subscription.optLong("id", -1L);
        if (subId > 0) {
            IptvStore.setCurrentSubId(context, subId);
        }

        final int primaryColor = UiPolish.resolveThemeColor(
                context, com.google.android.material.R.attr.colorPrimary, 0xFFE65100);
        final int textPrimary = UiPolish.resolveThemeColor(
                context, android.R.attr.textColorPrimary, Color.WHITE);
        final int textSecondary = UiPolish.resolveThemeColor(
                context, android.R.attr.textColorSecondary, Color.GRAY);
        final int surfaceCard = UiPolish.resolveThemeColor(
                context, com.google.android.material.R.attr.colorSurfaceContainer, 0xFF1A1E29);
        final int surfaceCardHigh = UiPolish.resolveThemeColor(
                context, com.google.android.material.R.attr.colorSurfaceContainerHigh, 0xFF232836);
        final int outlineColor = UiPolish.resolveThemeColor(
                context, com.google.android.material.R.attr.colorOutlineVariant, 0x33FFFFFF);
        final int okBg = ContextCompat.getColor(context, R.color.status_ok_bg);
        final int okText = ContextCompat.getColor(context, R.color.status_ok_text);
        final int warnBg = ContextCompat.getColor(context, R.color.status_auth_bg);
        final int warnText = ContextCompat.getColor(context, R.color.status_auth_text);

        final LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(context, 18);
        root.setPadding(pad, dp(context, 12), pad, dp(context, 8));

        final LinearLayout explainCard = new LinearLayout(context);
        explainCard.setOrientation(LinearLayout.VERTICAL);
        explainCard.setPadding(dp(context, 14), dp(context, 12), dp(context, 14), dp(context, 12));
        explainCard.setBackground(roundedCardBg(surfaceCard, outlineColor, dp(context, 14), dp(context, 1)));

        final TextView explain = new TextView(context);
        explain.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        explain.setLetterSpacing(0f);
        explain.setTextColor(textSecondary);
        explain.setLineSpacing(dp(context, 3), 1f);
        explain.setText("تُنزَّل قوائم الاشتراك مرة واحدة وتُخزَّن في الجهاز، فيصير البحث والقوائم فوريين بلا انتظار شبكة.\n"
                + "المزوّد يرسل الكتالوج كاملاً (96MB للمسلسلات) في كل طلب، فالتنزيل لمرة واحدة أسرع بكثير من التحديث المستمر.");
        explainCard.addView(explain);
        root.addView(explainCard);

        final LinearLayout cardsContainer = new LinearLayout(context);
        cardsContainer.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams cardsLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cardsLp.topMargin = dp(context, 12);
        root.addView(cardsContainer, cardsLp);

        final TextView totalSummary = new TextView(context);
        totalSummary.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        totalSummary.setTypeface(Typeface.DEFAULT_BOLD);
        totalSummary.setLetterSpacing(0f);
        totalSummary.setTextColor(primaryColor);
        totalSummary.setPadding(dp(context, 4), dp(context, 2), dp(context, 4), dp(context, 6));
        UiPolish.enableTabularNums(totalSummary);
        root.addView(totalSummary);

        final TextView status = new TextView(context);
        status.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        status.setLetterSpacing(0f);
        status.setTextColor(textSecondary);
        status.setVisibility(View.GONE);
        status.setPadding(dp(context, 12), dp(context, 10), dp(context, 12), dp(context, 10));
        status.setBackground(roundedCardBg(surfaceCard, outlineColor, dp(context, 12), dp(context, 1)));
        UiPolish.enableTabularNums(status);
        LinearLayout.LayoutParams statusLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        statusLp.topMargin = dp(context, 6);
        root.addView(status, statusLp);

        final LinearProgressIndicator progress = new LinearProgressIndicator(context);
        progress.setIndeterminate(true);
        progress.setTrackCornerRadius(dp(context, 4));
        progress.setTrackThickness(dp(context, 6));
        progress.setVisibility(View.GONE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(context, 10);
        root.addView(progress, lp);

        final TextView running = new TextView(context);
        running.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        running.setLetterSpacing(0f);
        running.setTextColor(primaryColor);
        running.setTypeface(Typeface.DEFAULT_BOLD);
        running.setPadding(0, dp(context, 6), 0, 0);
        running.setVisibility(View.GONE);
        UiPolish.enableTabularNums(running);
        root.addView(running);

        final TextView note = new TextView(context);
        note.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        note.setLetterSpacing(0f);
        note.setPadding(dp(context, 2), dp(context, 10), dp(context, 2), 0);
        note.setTextColor(textSecondary);
        note.setText("بعد التحضير: افتح تبويب «مسلسلات» أو ابحث بأي اسم — النتيجة تطلع من الجهاز فوراً. زر «حمّل المزيد» يكمل من الفهرس نفسه.");
        root.addView(note);

        final ScrollView scroll = new ScrollView(context);
        scroll.addView(root);

        final MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(context)
                .setTitle(context.getString(R.string.iptv_prep_dialog_title))
                .setView(scroll)
                .setPositiveButton("حضّر الآن", null)
                .setNeutralButton("مسح الفهرس", null)
                .setNegativeButton("إغلاق", (d, w) -> d.dismiss());

        final AlertDialog dialog = builder.create();
        dialog.show();

        final MaterialButton runBtn = (MaterialButton) dialog.findViewById(android.R.id.button1);
        final MaterialButton clearBtn = (MaterialButton) dialog.findViewById(android.R.id.button3);
        final View closeBtn = dialog.findViewById(android.R.id.button2);
        if (runBtn != null) {
            UiPolish.attachSpringTouch(runBtn);
            UiPolish.attachFocusRing(runBtn, primaryColor, 16f);
        }
        if (clearBtn != null) {
            UiPolish.attachSpringTouch(clearBtn);
            UiPolish.attachFocusRing(clearBtn, primaryColor, 16f);
        }
        if (closeBtn != null) {
            UiPolish.attachFocusRing(closeBtn, primaryColor, 16f);
        }

        final Runnable refreshStatus = () -> {
            List<IptvCatalogPrep.SectionStatus> list = IptvCatalogPrep.status(context, subId);
            cardsContainer.removeAllViews();
            for (IptvCatalogPrep.SectionStatus s : list) {
                LinearLayout row = new LinearLayout(context);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(context, 12), dp(context, 10), dp(context, 12), dp(context, 10));
                row.setBackground(roundedCardBg(surfaceCardHigh, outlineColor, dp(context, 14), dp(context, 1)));
                LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                rLp.bottomMargin = dp(context, 8);

                ImageView icon = new ImageView(context);
                int iconBox = dp(context, 34);
                LinearLayout.LayoutParams iLp = new LinearLayout.LayoutParams(iconBox, iconBox);
                icon.setLayoutParams(iLp);
                icon.setPadding(dp(context, 8), dp(context, 8), dp(context, 8), dp(context, 8));
                icon.setImageResource(iconOf(s.section));
                icon.setColorFilter(primaryColor);
                icon.setBackground(roundedCardBg(ColorUtils.setAlphaComponent(primaryColor, 30), 0, dp(context, 17), 0));
                row.addView(icon);

                LinearLayout infoCol = new LinearLayout(context);
                infoCol.setOrientation(LinearLayout.VERTICAL);
                LinearLayout.LayoutParams infoLp = new LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
                infoLp.setMarginStart(dp(context, 10));
                infoLp.setMarginEnd(dp(context, 8));
                infoCol.setLayoutParams(infoLp);

                TextView titleTv = new TextView(context);
                titleTv.setText(labelOf(context, s.section));
                titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
                titleTv.setTypeface(Typeface.DEFAULT_BOLD);
                titleTv.setLetterSpacing(0f);
                titleTv.setTextColor(textPrimary);
                infoCol.addView(titleTv);

                TextView subTv = new TextView(context);
                if (s.count > 0) {
                    subTv.setText(countText(s.count) + " عنصر · " + ageText(s.builtAt));
                } else {
                    subTv.setText("غير محضّرة");
                }
                subTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
                subTv.setLetterSpacing(0f);
                subTv.setTextColor(textSecondary);
                UiPolish.enableTabularNums(subTv);
                infoCol.addView(subTv);
                row.addView(infoCol);

                TextView badge = new TextView(context);
                badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
                badge.setTypeface(Typeface.DEFAULT_BOLD);
                badge.setLetterSpacing(0f);
                badge.setPadding(dp(context, 10), dp(context, 4), dp(context, 10), dp(context, 4));
                if (s.count > 0 && !s.partial) {
                    badge.setText("جاهز");
                    badge.setTextColor(okText);
                    badge.setBackground(roundedCardBg(okBg, ColorUtils.setAlphaComponent(okText, 70), dp(context, 12), dp(context, 1)));
                } else if (s.count > 0) {
                    badge.setText("ناقص");
                    badge.setTextColor(warnText);
                    badge.setBackground(roundedCardBg(warnBg, ColorUtils.setAlphaComponent(warnText, 70), dp(context, 12), dp(context, 1)));
                } else {
                    badge.setText("فارغ");
                    badge.setTextColor(textSecondary);
                    badge.setBackground(roundedCardBg(surfaceCard, outlineColor, dp(context, 12), dp(context, 1)));
                }
                row.addView(badge);
                cardsContainer.addView(row, rLp);
            }
            int tot = IptvCatalogPrep.totalItems(context, subId);
            totalSummary.setText("المجموع الكلي: " + countText(tot) + " عنصر");
            if (runBtn != null) {
                runBtn.setText(tot > 0 ? "تحديث/إعادة التحضير كاملاً" : "حضّر الآن");
            }
        };

        if (clearBtn != null) {
            clearBtn.setOnClickListener(v -> {
                IptvCatalogPrep.clearAll(context, subId);
                status.setVisibility(View.GONE);
                refreshStatus.run();
                note.setText("تم مسح الفهارس المحلية بنجاح. اضغط «حضّر الآن» لتنزيل الكتالوج كاملاً.");
            });
        }
        refreshStatus.run();

        final long[] startSec = new long[]{System.currentTimeMillis() / 1000L};
        final String[] lastSection = new String[]{"series"};
        final android.os.Handler ticker = new android.os.Handler(android.os.Looper.getMainLooper());
        final AtomicBoolean dismissed = new AtomicBoolean(false);
        final Runnable[] tick = new Runnable[1];
        tick[0] = () -> {
            if (dismissed.get() || !dialog.isShowing() || progress.getVisibility() != View.VISIBLE) {
                ticker.removeCallbacks(tick[0]);
                return;
            }
            long secs = Math.max(0L, System.currentTimeMillis() / 1000L - startSec[0]);
            running.setText("جاري تحضير " + labelOf(context, lastSection[0]) + "… (" + secs + " ثانية)");
            ticker.postDelayed(tick[0], 1000L);
        };
        dialog.setOnDismissListener(d -> {
            dismissed.set(true);
            ticker.removeCallbacks(tick[0]);
        });

        runBtn.setOnClickListener(v -> {
            runBtn.setEnabled(false);
            progress.setVisibility(View.VISIBLE);
            running.setVisibility(View.VISIBLE);
            status.setVisibility(View.GONE);
            startSec[0] = System.currentTimeMillis() / 1000L;
            ticker.post(tick[0]);
            final List<String> doneLines = new ArrayList<>();

            IptvCatalogPrep.runAll(context, client, subscription, new IptvCatalogPrep.Listener() {
                private boolean isUiActive() {
                    if (dismissed.get() || !dialog.isShowing()) return false;
                    if (context instanceof android.app.Activity) {
                        android.app.Activity act = (android.app.Activity) context;
                        return !act.isFinishing() && !act.isDestroyed();
                    }
                    return true;
                }

                @Override
                public void onSectionStart(String section, int index, int totalSections) {
                    if (!isUiActive()) return;
                    startSec[0] = System.currentTimeMillis() / 1000L;
                    lastSection[0] = section;
                    running.setText("جاري تحضير " + labelOf(context, section) + "… (" + (index + 1) + "/" + totalSections + ")");
                }

                @Override
                public void onProgress(String section, int loaded, int pages) {
                    if (!isUiActive()) return;
                    lastSection[0] = section;
                    running.setText("جاري تحضير " + labelOf(context, section) + "… " + countText(loaded) + " عنصر");
                }

                @Override
                public void onSectionDone(String section, int count, String error) {
                    if (error == null && count > 0) {
                        doneLines.add("✓ " + labelOf(context, section) + ": " + countText(count) + " عنصر");
                    } else {
                        doneLines.add("• " + labelOf(context, section) + ": " + (error == null ? "لا عناصر" : error));
                    }
                }

                @Override
                public void onAllDone(int totalItems, int failedSections) {
                    ticker.removeCallbacks(tick[0]);
                    if (!isUiActive()) return;
                    progress.setVisibility(View.GONE);
                    running.setVisibility(View.GONE);
                    runBtn.setEnabled(true);
                    StringBuilder sb = new StringBuilder();
                    for (String l : doneLines) sb.append(l).append("\n");
                    sb.append("\n").append(failedSections > 0
                            ? "انتهى مع " + failedSections + " قسم غير مكتمل — المجموع " + countText(totalItems)
                            : "اكتمل التحضير · المجموع " + countText(totalItems) + " عنصر");
                    sb.append("\nآخر تحضير: ").append(new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
                            .format(new Date()));
                    status.setText(sb.toString().trim());
                    status.setTextColor(failedSections > 0 ? warnText : okText);
                    status.setVisibility(View.VISIBLE);
                    note.setText("جرّب الآن: ابحث بأي اسم مسلسل أو افتح تبويب مسلسلات.");
                    refreshStatus.run();
                }
            });
        });
    }

    private static int dp(Context ctx, int value) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value,
                ctx.getResources().getDisplayMetrics());
    }
}
