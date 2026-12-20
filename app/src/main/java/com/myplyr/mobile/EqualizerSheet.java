package com.myplyr.mobile;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.media.audiofx.Equalizer;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.materialswitch.MaterialSwitch;

import java.util.Locale;

/**
 * v7.12.2 — ورقة المعادل الصوتي (Equalizer).
 *
 * <p>استُخرجت من {@link PlayerActivity}: كل واجهة المعادل (5 نطاقات +
 * تعزيز الصوت + 5 أنماط جاهزة) تعيش هون، والقراءة/الكتابة تمرّ على
 * {@link SettingsStore}، والتطبيق الفعلي على العتاد يتم عبر
 * {@link Host#applyEqualizer()}.</p>
 *
 * <p>الاقتران الوحيد: {@code equalizer} (لقراءة ترددات النطاقات)
 * و{@code settingsStore} ونداء التطبيق.</p>
 */
public final class EqualizerSheet {

    /** الجسر مع النشاط. */
    public interface Host {
        @NonNull
        Context context();

        @Nullable
        Equalizer equalizer();

        /** يطبّق الإعدادات الحالية على عتاد الصوت. */
        void applyEqualizer();
    }

    private static final int BANDS = 5;

    /** أنماط جاهزة بالميلي-ديسيبل (±1500 = ±15dB). */
    private static final int[][] PRESET_LEVELS = {
            {0, 0, 0, 0, 0},              // مسطّح
            {500, 300, 0, 0, 0},          // باس قوي
            {-100, 200, 400, 200, -100},  // صوت/فوكالس
            {400, 200, -100, 200, 400},   // روك
            {-200, 100, 300, 400, 200}    // عربي
    };

    private final Host host;

    public EqualizerSheet(@NonNull Host host) {
        this.host = host;
    }

    /** يعرض الورقة السفلية. */
    public void show() {
        final Context ctx = host.context();
        final BottomSheetDialog dialog = new BottomSheetDialog(ctx);
        final View view = LayoutInflater.from(ctx).inflate(R.layout.dialog_equalizer, null);
        dialog.setContentView(view);
        dialog.setOnShowListener(di -> {
            FrameLayout bottomSheet = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
            if (bottomSheet != null) {
                bottomSheet.setBackgroundColor(Color.TRANSPARENT);
                BottomSheetBehavior<FrameLayout> behavior = BottomSheetBehavior.from(bottomSheet);
                behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
                behavior.setSkipCollapsed(true);
                int maxSheetWidth = ctx.getResources().getDimensionPixelSize(R.dimen.sheet_max_width);
                int screenWidth = ctx.getResources().getDisplayMetrics().widthPixels;
                if (screenWidth > maxSheetWidth) {
                    ViewGroup.LayoutParams bLp = bottomSheet.getLayoutParams();
                    if (bLp != null) {
                        bLp.width = maxSheetWidth;
                        bottomSheet.setLayoutParams(bLp);
                    }
                }
            }
        });

        final View cardEqBands = view.findViewById(R.id.card_eq_bands);
        final View rowEqBoostSlider = view.findViewById(R.id.row_eq_boost_slider);
        final MaterialSwitch switchEq = view.findViewById(R.id.switch_eq_enable);
        final MaterialButton btnFlat = view.findViewById(R.id.btn_preset_flat);
        final MaterialButton btnBass = view.findViewById(R.id.btn_preset_bass);
        final MaterialButton btnVocal = view.findViewById(R.id.btn_preset_vocal);
        final MaterialButton btnRock = view.findViewById(R.id.btn_preset_rock);
        final MaterialButton btnArabic = view.findViewById(R.id.btn_preset_arabic);

        final SeekBar[] bandSeekBars = {
                view.findViewById(R.id.seek_band_0),
                view.findViewById(R.id.seek_band_1),
                view.findViewById(R.id.seek_band_2),
                view.findViewById(R.id.seek_band_3),
                view.findViewById(R.id.seek_band_4)
        };

        final TextView[] dbTextViews = {
                view.findViewById(R.id.tv_db_0),
                view.findViewById(R.id.tv_db_1),
                view.findViewById(R.id.tv_db_2),
                view.findViewById(R.id.tv_db_3),
                view.findViewById(R.id.tv_db_4)
        };

        final TextView[] freqTextViews = {
                view.findViewById(R.id.tv_freq_0),
                view.findViewById(R.id.tv_freq_1),
                view.findViewById(R.id.tv_freq_2),
                view.findViewById(R.id.tv_freq_3),
                view.findViewById(R.id.tv_freq_4)
        };

        final MaterialSwitch switchBoost = view.findViewById(R.id.switch_boost_enable);
        final SeekBar seekBoost = view.findViewById(R.id.seek_boost);
        final TextView tvBoostVal = view.findViewById(R.id.tv_boost_val);
        final MaterialSwitch switchNightMode = view.findViewById(R.id.switch_night_mode);

        fillFrequencies(freqTextViews);
        UiPolish.enableTabularNums(dbTextViews);
        UiPolish.enableTabularNums(freqTextViews);
        UiPolish.enableTabularNums(tvBoostVal);

        final MaterialButton[] presetButtons = {btnFlat, btnBass, btnVocal, btnRock, btnArabic};
        final int activeAccent = UiPolish.resolveThemeColor(
                ctx, androidx.appcompat.R.attr.colorPrimary, ContextCompat.getColor(ctx, R.color.accent));
        final ColorStateList activeChipBg = ContextCompat.getColorStateList(ctx, R.color.glass_primary_soft);
        final ColorStateList inactiveChipBg = ColorStateList.valueOf(Color.TRANSPARENT);
        final int inactiveStroke = ContextCompat.getColor(ctx, R.color.glass_stroke);
        final int inactiveText = ContextCompat.getColor(ctx, R.color.text);

        final Runnable updatePresetHighlight = () -> {
            int activePreset = settings().getEqPreset();
            for (int i = 0; i < presetButtons.length; i++) {
                boolean isActive = (i == activePreset);
                presetButtons[i].setStrokeColor(ColorStateList.valueOf(isActive ? activeAccent : inactiveStroke));
                presetButtons[i].setBackgroundTintList(isActive ? activeChipBg : inactiveChipBg);
                presetButtons[i].setTextColor(isActive ? activeAccent : inactiveText);
                presetButtons[i].setTypeface(isActive ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            }
        };

        boolean eqEnabled = settings().isEqEnabled();
        switchEq.setChecked(eqEnabled);
        setBandsEnabledUi(cardEqBands, bandSeekBars, eqEnabled);

        for (int i = 0; i < BANDS; i++) {
            final int bandIndex = i;
            int level = settings().getEqBand(i);
            setBandUi(bandSeekBars[i], dbTextViews[i], level);

            bandSeekBars[i].setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                    if (!fromUser) return;
                    int lvl = progress - 1500;
                    setBandUi(bandSeekBars[bandIndex], dbTextViews[bandIndex], lvl);
                    settings().setEqBand(bandIndex, lvl);
                    settings().setEqPreset(-1);
                    updatePresetHighlight.run();
                    apply();
                }

                @Override
                public void onStartTrackingTouch(SeekBar seekBar) {
                }

                @Override
                public void onStopTrackingTouch(SeekBar seekBar) {
                }
            });
        }

        updatePresetHighlight.run();

        for (int i = 0; i < presetButtons.length; i++) {
            final int pIdx = i;
            UiPolish.attachSpringTouch(presetButtons[i]);
            UiPolish.attachFocusRing(presetButtons[i], activeAccent, 20f);
            presetButtons[i].setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                if (!switchEq.isChecked()) {
                    switchEq.setChecked(true);
                    settings().setEqEnabled(true);
                    setBandsEnabledUi(cardEqBands, bandSeekBars, true);
                }
                settings().setEqPreset(pIdx);
                for (int b = 0; b < BANDS; b++) {
                    int lvl = PRESET_LEVELS[pIdx][b];
                    settings().setEqBand(b, lvl);
                    setBandUi(bandSeekBars[b], dbTextViews[b], lvl);
                }
                updatePresetHighlight.run();
                apply();
            });
        }

        switchEq.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (buttonView.isPressed()) {
                buttonView.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            }
            settings().setEqEnabled(isChecked);
            setBandsEnabledUi(cardEqBands, bandSeekBars, isChecked);
            apply();
        });

        boolean boostEnabled = settings().isEqBoostEnabled();
        int boostVal = settings().getEqBoost();
        switchBoost.setChecked(boostEnabled);
        seekBoost.setProgress(boostVal);
        setBoostEnabledUi(rowEqBoostSlider, seekBoost, boostEnabled);
        setBoostUi(tvBoostVal, boostVal);

        switchBoost.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (buttonView.isPressed()) {
                buttonView.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            }
            settings().setEqBoostEnabled(isChecked);
            setBoostEnabledUi(rowEqBoostSlider, seekBoost, isChecked);
            apply();
        });

        seekBoost.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!fromUser) return;
                settings().setEqBoost(progress);
                setBoostUi(tvBoostVal, progress);
                apply();
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });

        if (switchNightMode != null) {
            switchNightMode.setChecked(settings().isNightModeEnabled());
            switchNightMode.setOnCheckedChangeListener((buttonView, isChecked) -> {
                if (buttonView.isPressed()) {
                    buttonView.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                }
                settings().setNightModeEnabled(isChecked);
                apply();
            });
        }

        dialog.show();
    }

    // ==================================================================
    // داخلية
    // ==================================================================

    private void fillFrequencies(@NonNull TextView[] freqTextViews) {
        Equalizer eq = host.equalizer();
        if (eq == null) return;
        try {
            short numBands = eq.getNumberOfBands();
            for (short i = 0; i < numBands && i < BANDS; i++) {
                int milliHz = eq.getCenterFreq(i);
                if (milliHz < 1000000) {
                    freqTextViews[i].setText((milliHz / 1000) + " Hz");
                } else {
                    freqTextViews[i].setText(String.format(Locale.US, "%.1f kHz", milliHz / 1000000.0f));
                }
            }
        } catch (Exception ignored) {
        }
    }

    private static void setBandsEnabledUi(
            @Nullable View card,
            @NonNull SeekBar[] bandSeekBars,
            boolean enabled) {
        for (SeekBar sb : bandSeekBars) {
            if (sb != null) sb.setEnabled(enabled);
        }
        if (card != null) {
            card.setAlpha(enabled ? 1.0f : 0.48f);
        }
    }

    private static void setBoostEnabledUi(
            @Nullable View row,
            @Nullable SeekBar seekBoost,
            boolean enabled) {
        if (seekBoost != null) {
            seekBoost.setEnabled(enabled);
        }
        if (row != null) {
            row.setAlpha(enabled ? 1.0f : 0.48f);
        }
    }

    private static void setBandUi(@NonNull SeekBar bar, @NonNull TextView db, int levelMilliBel) {
        bar.setProgress(levelMilliBel + 1500);
        db.setText(levelMilliBel == 0 ? "+0 dB"
                : String.format(Locale.US, "%+d dB", (int) Math.round(levelMilliBel / 100.0)));
    }

    private static void setBoostUi(@NonNull TextView tv, int boostMilliBel) {
        tv.setText(boostMilliBel == 0 ? "+0 dB"
                : String.format(Locale.US, "+%.1f dB", boostMilliBel / 100.0f));
    }

    @NonNull
    private SettingsStore settings() {
        SettingsStore s = cached;
        if (s == null) {
            s = new SettingsStore(host.context());
            cached = s;
        }
        return s;
    }

    private SettingsStore cached;

    private void apply() {
        host.applyEqualizer();
    }
}
