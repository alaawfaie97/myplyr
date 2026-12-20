package com.myplyr.mobile;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.AppCompatSeekBar;
import androidx.core.content.ContextCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.core.widget.NestedScrollView;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.materialswitch.MaterialSwitch;

import java.util.Locale;

/**
 * Material 3 RTL Arabic BottomSheetDialog for Player Pro controls:
 * - Fine playback speed (0.25x to 4.0x in 0.05x steps) + quick preset chips
 * - Skip Silence toggle
 * - Repeat One toggle
 * - Mirror / Flip horizontally toggle
 * - Eye-Care Warm Tint selector (0..3)
 * - Quick row to open VideoBookmarkSheet with current bookmark count
 */
public final class PlayerProControlSheet {

    public static final float MIN_PRO_SPEED = 0.25f;
    public static final float MAX_PRO_SPEED = 4.0f;
    public static final float SPEED_STEP = 0.05f;
    public static final int SEEK_MAX_STEPS = 75; // (4.00 - 0.25) / 0.05 = 75
    public static final float[] SPEED_PRESETS = {0.5f, 1.0f, 1.25f, 1.5f, 2.0f, 3.0f};

    public static final int EYE_CARE_OFF = 0;
    public static final int EYE_CARE_LIGHT = 1;
    public static final int EYE_CARE_WARM = 2;
    public static final int EYE_CARE_DEEP = 3;

    public interface Host {
        @NonNull
        Activity hostActivity();

        boolean isHostAlive();

        float currentSpeed();

        boolean isSkipSilenceEnabled();

        boolean isRepeatOneEnabled();

        boolean isMirrorFlipEnabled();

        int eyeCareLevel();

        int bookmarkCount();

        boolean isLiveStream();

        void onSpeedSelected(float speed);

        void onSkipSilenceChanged(boolean enabled);

        void onRepeatOneChanged(boolean enabled);

        void onMirrorFlipChanged(boolean enabled);

        void onEyeCareLevelChanged(int level);

        void onOpenBookmarksClicked();

        default void onSheetDismissed() {
        }
    }

    /**
     * Clamps fine playback speed to [{@value #MIN_PRO_SPEED}, {@value #MAX_PRO_SPEED}].
     * Non-finite NaN values default safely to {@code 1.0f}.
     */
    public static float clampProSpeed(float speed) {
        if (Float.isNaN(speed)) {
            return 1.0f;
        }
        if (Float.isInfinite(speed)) {
            return speed > 0f ? MAX_PRO_SPEED : MIN_PRO_SPEED;
        }
        if (speed < MIN_PRO_SPEED) {
            return MIN_PRO_SPEED;
        }
        if (speed > MAX_PRO_SPEED) {
            return MAX_PRO_SPEED;
        }
        return speed;
    }

    public static int speedToProgress(float speed) {
        float clamped = clampProSpeed(speed);
        int prog = Math.round((clamped - MIN_PRO_SPEED) / SPEED_STEP);
        return Math.max(0, Math.min(SEEK_MAX_STEPS, prog));
    }

    public static float progressToSpeed(int progress) {
        int clamped = Math.max(0, Math.min(SEEK_MAX_STEPS, progress));
        return (25 + clamped * 5) / 100.0f;
    }

    @NonNull
    public static String formatProSpeed(float speed) {
        float clamped = clampProSpeed(speed);
        int hundredths = Math.round(clamped * 100.0f);
        if (hundredths % 100 == 0) {
            return (hundredths / 100) + "×";
        }
        if (hundredths % 10 == 0) {
            return String.format(Locale.US, "%.1f×", hundredths / 100.0f);
        }
        return String.format(Locale.US, "%.2f×", hundredths / 100.0f);
    }

    /**
     * Returns the ARGB overlay tint color for the given Eye-Care warm tint level (0..3).
     */
    public static int eyeCareColorForLevel(int level) {
        switch (level) {
            case EYE_CARE_LIGHT:
                return 0x1CFF9800;
            case EYE_CARE_WARM:
                return 0x30FF8F00;
            case EYE_CARE_DEEP:
                return 0x48FF6F00;
            default:
                return level > EYE_CARE_DEEP ? 0x48FF6F00 : 0x00000000;
        }
    }

    private final Host host;
    @Nullable
    private BottomSheetDialog dialog;
    private boolean dismissed = false;

    public PlayerProControlSheet(@NonNull Host host) {
        this.host = host;
    }

    public boolean isShowing() {
        return !dismissed && dialog != null && dialog.isShowing();
    }

    public void dismiss() {
        dismissed = true;
        if (dialog != null) {
            try {
                if (dialog.isShowing()) {
                    dialog.dismiss();
                }
            } catch (Throwable ignored) {
            }
            dialog = null;
        }
    }

    public void show() {
        Activity activity = host.hostActivity();
        if (!host.isHostAlive() || activity.isFinishing() || activity.isDestroyed()) {
            return;
        }

        dismissed = false;
        final int activeAccent = UiPolish.resolveThemeColor(
                activity, androidx.appcompat.R.attr.colorPrimary,
                ContextCompat.getColor(activity, R.color.accent));
        final ColorStateList activeChipBg = ContextCompat.getColorStateList(activity, R.color.glass_primary_soft);
        final ColorStateList inactiveChipBg = ColorStateList.valueOf(Color.TRANSPARENT);
        final int inactiveStroke = ContextCompat.getColor(activity, R.color.glass_stroke);
        final int textColor = ContextCompat.getColor(activity, R.color.text);
        final int secondaryTextColor = ContextCompat.getColor(activity, R.color.text_secondary);
        final int hairlineColor = ContextCompat.getColor(activity, R.color.stroke_soft);
        final int pillRadius = activity.getResources().getDimensionPixelSize(R.dimen.radius_pill);

        NestedScrollView scrollRoot = new NestedScrollView(activity);
        scrollRoot.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        scrollRoot.setBackgroundResource(R.drawable.bg_player_sheet_surface);
        scrollRoot.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        scrollRoot.setFillViewport(true);

        LinearLayout container = new LinearLayout(activity);
        container.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPaddingRelative(dp(activity, 20), dp(activity, 12), dp(activity, 20), dp(activity, 24));
        scrollRoot.addView(container);

        // Top Drag Pill
        View dragHandle = new View(activity);
        LinearLayout.LayoutParams handleLp = new LinearLayout.LayoutParams(dp(activity, 38), dp(activity, 4));
        handleLp.gravity = Gravity.CENTER_HORIZONTAL;
        handleLp.bottomMargin = dp(activity, 16);
        dragHandle.setLayoutParams(handleLp);
        dragHandle.setBackgroundResource(R.drawable.bg_player_drag_handle);
        container.addView(dragHandle);

        // Header Row
        LinearLayout headerRow = new LinearLayout(activity);
        headerRow.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView tvTitle = new TextView(activity);
        tvTitle.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tvTitle.setText(R.string.player_pro_controls_title);
        tvTitle.setTextColor(textColor);
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18.5f);
        tvTitle.setTypeface(null, Typeface.BOLD);
        tvTitle.setLetterSpacing(0f);
        headerRow.addView(tvTitle);

        TextView tvProBadge = new TextView(activity);
        tvProBadge.setBackgroundResource(R.drawable.bg_hold_indicator);
        tvProBadge.setPaddingRelative(dp(activity, 10), dp(activity, 3), dp(activity, 10), dp(activity, 3));
        tvProBadge.setText("PRO");
        tvProBadge.setTextColor(activeAccent);
        tvProBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        tvProBadge.setTypeface(null, Typeface.BOLD);
        headerRow.addView(tvProBadge);
        container.addView(headerRow);

        // =====================================================================
        // Card 1: Fine Playback Speed (0.25x .. 4.0x in 0.05x steps + Presets)
        // =====================================================================
        LinearLayout speedCard = makeTonalCard(activity, dp(activity, 14), 0);
        LinearLayout speedHeader = new LinearLayout(activity);
        speedHeader.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        speedHeader.setOrientation(LinearLayout.HORIZONTAL);
        speedHeader.setGravity(Gravity.CENTER_VERTICAL);

        TextView tvSpeedTitle = new TextView(activity);
        tvSpeedTitle.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tvSpeedTitle.setText(R.string.player_pro_controls_speed_title);
        tvSpeedTitle.setTextColor(textColor);
        tvSpeedTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        tvSpeedTitle.setTypeface(null, Typeface.BOLD);
        tvSpeedTitle.setLetterSpacing(0f);
        speedHeader.addView(tvSpeedTitle);

        final TextView tvSpeedValue = new TextView(activity);
        tvSpeedValue.setBackgroundResource(R.drawable.bg_hold_indicator);
        tvSpeedValue.setPaddingRelative(dp(activity, 12), dp(activity, 4), dp(activity, 12), dp(activity, 4));
        tvSpeedValue.setTextColor(activeAccent);
        tvSpeedValue.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        tvSpeedValue.setTypeface(null, Typeface.BOLD);
        UiPolish.enableTabularNums(tvSpeedValue);
        speedHeader.addView(tvSpeedValue);
        speedCard.addView(speedHeader);

        final AppCompatSeekBar seekSpeed = new AppCompatSeekBar(activity);
        LinearLayout.LayoutParams seekLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 36));
        seekLp.topMargin = dp(activity, 8);
        seekSpeed.setLayoutParams(seekLp);
        seekSpeed.setMax(SEEK_MAX_STEPS);
        seekSpeed.setSplitTrack(false);
        seekSpeed.setProgressDrawable(ContextCompat.getDrawable(activity, R.drawable.bg_player_seek_track));
        seekSpeed.setThumb(ContextCompat.getDrawable(activity, R.drawable.bg_player_seek_thumb));
        speedCard.addView(seekSpeed);

        HorizontalScrollView hsvPresets = new HorizontalScrollView(activity);
        LinearLayout.LayoutParams hsvLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hsvLp.topMargin = dp(activity, 8);
        hsvPresets.setLayoutParams(hsvLp);
        hsvPresets.setHorizontalScrollBarEnabled(false);
        hsvPresets.setOverScrollMode(View.OVER_SCROLL_NEVER);

        LinearLayout presetRow = new LinearLayout(activity);
        presetRow.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        presetRow.setOrientation(LinearLayout.HORIZONTAL);
        hsvPresets.addView(presetRow);

        final MaterialButton[] presetButtons = new MaterialButton[SPEED_PRESETS.length];
        for (int i = 0; i < SPEED_PRESETS.length; i++) {
            final float preset = SPEED_PRESETS[i];
            MaterialButton chip = makePillChip(activity, formatProSpeed(preset), pillRadius, textColor, inactiveStroke);
            LinearLayout.LayoutParams chipLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(activity, 34));
            if (i < SPEED_PRESETS.length - 1) {
                chipLp.setMarginEnd(dp(activity, 8));
            }
            chip.setLayoutParams(chipLp);
            UiPolish.enableTabularNums(chip);
            UiPolish.attachSpringTouch(chip);
            UiPolish.attachFocusRing(chip, activeAccent, 18f);
            presetButtons[i] = chip;
            presetRow.addView(chip);
        }
        speedCard.addView(hsvPresets);
        container.addView(speedCard);

        final float[] activeSpeedRef = {clampProSpeed(host.currentSpeed())};
        final Runnable updateSpeedUi = () -> {
            float spd = activeSpeedRef[0];
            tvSpeedValue.setText(formatProSpeed(spd));
            for (int i = 0; i < SPEED_PRESETS.length; i++) {
                boolean selected = Math.abs(SPEED_PRESETS[i] - spd) < 0.01f;
                applyChipHighlight(presetButtons[i], selected, activeAccent, activeChipBg, inactiveChipBg, inactiveStroke, textColor);
            }
        };

        seekSpeed.setProgress(speedToProgress(activeSpeedRef[0]));
        updateSpeedUi.run();

        seekSpeed.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!fromUser) return;
                float spd = progressToSpeed(progress);
                activeSpeedRef[0] = spd;
                updateSpeedUi.run();
                host.onSpeedSelected(spd);
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });

        for (int i = 0; i < SPEED_PRESETS.length; i++) {
            final float preset = SPEED_PRESETS[i];
            presetButtons[i].setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                activeSpeedRef[0] = preset;
                seekSpeed.setProgress(speedToProgress(preset));
                updateSpeedUi.run();
                host.onSpeedSelected(preset);
            });
        }

        // =====================================================================
        // Card 2: Skip Silence, Repeat One, Mirror Flip
        // =====================================================================
        LinearLayout togglesCard = makeTonalCard(activity, dp(activity, 12), 0);

        final MaterialSwitch switchSkipSilence = addToggleRow(
                activity, togglesCard,
                R.string.player_pro_controls_skip_silence_title,
                R.string.player_pro_controls_skip_silence_desc,
                host.isSkipSilenceEnabled(),
                textColor, secondaryTextColor, true);
        switchSkipSilence.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (buttonView.isPressed()) {
                buttonView.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            }
            host.onSkipSilenceChanged(isChecked);
        });

        addHairlineDivider(activity, togglesCard, hairlineColor);

        final boolean isLive = host.isLiveStream();
        final MaterialSwitch switchRepeatOne = addToggleRow(
                activity, togglesCard,
                R.string.player_pro_controls_repeat_one_title,
                R.string.player_pro_controls_repeat_one_desc,
                !isLive && host.isRepeatOneEnabled(),
                textColor, secondaryTextColor, !isLive);
        switchRepeatOne.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (buttonView.isPressed()) {
                buttonView.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            }
            if (isLive && isChecked) {
                buttonView.setChecked(false);
                return;
            }
            host.onRepeatOneChanged(isChecked);
        });

        addHairlineDivider(activity, togglesCard, hairlineColor);

        final MaterialSwitch switchMirror = addToggleRow(
                activity, togglesCard,
                R.string.player_pro_controls_mirror_title,
                R.string.player_pro_controls_mirror_desc,
                host.isMirrorFlipEnabled(),
                textColor, secondaryTextColor, true);
        switchMirror.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (buttonView.isPressed()) {
                buttonView.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            }
            host.onMirrorFlipChanged(isChecked);
        });

        container.addView(togglesCard);

        // =====================================================================
        // Card 3: Eye-Care Warm Tint Selector (0..3)
        // =====================================================================
        LinearLayout eyeCard = makeTonalCard(activity, dp(activity, 12), 0);
        TextView tvEyeTitle = new TextView(activity);
        tvEyeTitle.setText(R.string.player_pro_controls_eye_care_title);
        tvEyeTitle.setTextColor(textColor);
        tvEyeTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        tvEyeTitle.setTypeface(null, Typeface.BOLD);
        tvEyeTitle.setLetterSpacing(0f);
        eyeCard.addView(tvEyeTitle);

        TextView tvEyeDesc = new TextView(activity);
        LinearLayout.LayoutParams eyeDescLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        eyeDescLp.topMargin = dp(activity, 2);
        tvEyeDesc.setLayoutParams(eyeDescLp);
        tvEyeDesc.setText(R.string.player_pro_controls_eye_care_desc);
        tvEyeDesc.setTextColor(secondaryTextColor);
        tvEyeDesc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        tvEyeDesc.setLetterSpacing(0f);
        eyeCard.addView(tvEyeDesc);

        LinearLayout eyeChipRow = new LinearLayout(activity);
        LinearLayout.LayoutParams eyeRowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        eyeRowLp.topMargin = dp(activity, 10);
        eyeChipRow.setLayoutParams(eyeRowLp);
        eyeChipRow.setOrientation(LinearLayout.HORIZONTAL);

        final int[] eyeLabelRes = {
                R.string.player_pro_eye_care_off,
                R.string.player_pro_eye_care_light,
                R.string.player_pro_eye_care_warm,
                R.string.player_pro_eye_care_deep
        };
        final MaterialButton[] eyeButtons = new MaterialButton[4];
        final int[] eyeLevelRef = {PlaybackPrefs.clampEyeCareLevel(host.eyeCareLevel())};

        for (int lvl = 0; lvl < 4; lvl++) {
            MaterialButton btn = makePillChip(activity, activity.getString(eyeLabelRes[lvl]), pillRadius, textColor, inactiveStroke);
            LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(0, dp(activity, 36), 1f);
            if (lvl < 3) {
                btnLp.setMarginEnd(dp(activity, 6));
            }
            btn.setLayoutParams(btnLp);
            btn.setPaddingRelative(dp(activity, 6), 0, dp(activity, 6), 0);
            UiPolish.attachSpringTouch(btn);
            UiPolish.attachFocusRing(btn, activeAccent, 18f);
            eyeButtons[lvl] = btn;
            eyeChipRow.addView(btn);
        }
        eyeCard.addView(eyeChipRow);
        container.addView(eyeCard);

        final Runnable updateEyeCareUi = () -> {
            for (int lvl = 0; lvl < 4; lvl++) {
                boolean selected = (lvl == eyeLevelRef[0]);
                applyChipHighlight(eyeButtons[lvl], selected, activeAccent, activeChipBg, inactiveChipBg, inactiveStroke, textColor);
            }
        };
        updateEyeCareUi.run();

        for (int lvl = 0; lvl < 4; lvl++) {
            final int selectedLevel = lvl;
            eyeButtons[lvl].setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                eyeLevelRef[0] = selectedLevel;
                updateEyeCareUi.run();
                host.onEyeCareLevelChanged(selectedLevel);
            });
        }

        // =====================================================================
        // Card 4: Quick Bookmarks Row (opens VideoBookmarkSheet + count badge)
        // =====================================================================
        LinearLayout bookmarksCard = makeTonalCard(activity, dp(activity, 12), 0);
        bookmarksCard.setOrientation(LinearLayout.HORIZONTAL);
        bookmarksCard.setGravity(Gravity.CENTER_VERTICAL);
        bookmarksCard.setForeground(ContextCompat.getDrawable(activity, R.drawable.bg_player_drawer_item_ripple));
        bookmarksCard.setClickable(true);
        bookmarksCard.setFocusable(true);
        UiPolish.attachSpringTouch(bookmarksCard);
        UiPolish.attachFocusRing(bookmarksCard, activeAccent, 18f);

        ImageView ivBookmark = new ImageView(activity);
        LinearLayout.LayoutParams ivBmLp = new LinearLayout.LayoutParams(dp(activity, 24), dp(activity, 24));
        ivBmLp.setMarginEnd(dp(activity, 12));
        ivBookmark.setLayoutParams(ivBmLp);
        ivBookmark.setImageResource(R.drawable.ic_bookmark_player);
        ivBookmark.setColorFilter(activeAccent);
        ivBookmark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        bookmarksCard.addView(ivBookmark);

        LinearLayout bmTextCol = new LinearLayout(activity);
        bmTextCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        bmTextCol.setOrientation(LinearLayout.VERTICAL);

        TextView tvBmTitle = new TextView(activity);
        tvBmTitle.setText(R.string.player_pro_controls_bookmarks_row_title);
        tvBmTitle.setTextColor(textColor);
        tvBmTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        tvBmTitle.setTypeface(null, Typeface.BOLD);
        tvBmTitle.setLetterSpacing(0f);
        bmTextCol.addView(tvBmTitle);

        TextView tvBmDesc = new TextView(activity);
        LinearLayout.LayoutParams bmDescLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bmDescLp.topMargin = dp(activity, 2);
        tvBmDesc.setLayoutParams(bmDescLp);
        tvBmDesc.setText(R.string.player_pro_controls_bookmarks_row_desc);
        tvBmDesc.setTextColor(secondaryTextColor);
        tvBmDesc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        tvBmDesc.setLetterSpacing(0f);
        bmTextCol.addView(tvBmDesc);
        bookmarksCard.addView(bmTextCol);

        int bmCount = Math.max(0, host.bookmarkCount());
        TextView tvBmCount = new TextView(activity);
        LinearLayout.LayoutParams bmCountLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bmCountLp.setMarginStart(dp(activity, 8));
        bmCountLp.setMarginEnd(dp(activity, 6));
        tvBmCount.setLayoutParams(bmCountLp);
        tvBmCount.setBackgroundResource(bmCount > 0 ? R.drawable.bg_hold_indicator : R.drawable.bg_player_pill_glass);
        tvBmCount.setPaddingRelative(dp(activity, 10), dp(activity, 4), dp(activity, 10), dp(activity, 4));
        tvBmCount.setText(String.valueOf(bmCount));
        tvBmCount.setTextColor(bmCount > 0 ? activeAccent : secondaryTextColor);
        tvBmCount.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        tvBmCount.setTypeface(null, Typeface.BOLD);
        UiPolish.enableTabularNums(tvBmCount);
        bookmarksCard.addView(tvBmCount);

        ImageView ivChevron = new ImageView(activity);
        ivChevron.setLayoutParams(new LinearLayout.LayoutParams(dp(activity, 18), dp(activity, 18)));
        ivChevron.setImageResource(R.drawable.ic_chevron_end);
        ivChevron.setColorFilter(secondaryTextColor);
        ivChevron.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        bookmarksCard.addView(ivChevron);

        bookmarksCard.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            dismiss();
            host.onOpenBookmarksClicked();
        });
        container.addView(bookmarksCard);

        final BottomSheetDialog bsd = new BottomSheetDialog(activity);
        bsd.setContentView(scrollRoot);
        bsd.setOnShowListener(di -> {
            FrameLayout bottomSheet = bsd.findViewById(com.google.android.material.R.id.design_bottom_sheet);
            if (bottomSheet != null) {
                bottomSheet.setBackgroundColor(Color.TRANSPARENT);
                BottomSheetBehavior<FrameLayout> behavior = BottomSheetBehavior.from(bottomSheet);
                behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
                behavior.setSkipCollapsed(true);
                int maxSheetWidth = activity.getResources().getDimensionPixelSize(R.dimen.sheet_max_width);
                int screenWidth = activity.getResources().getDisplayMetrics().widthPixels;
                if (screenWidth > maxSheetWidth) {
                    ViewGroup.LayoutParams bLp = bottomSheet.getLayoutParams();
                    if (bLp != null) {
                        bLp.width = maxSheetWidth;
                        bottomSheet.setLayoutParams(bLp);
                    }
                }
            }
        });
        bsd.setOnDismissListener(d -> {
            dismissed = true;
            dialog = null;
            host.onSheetDismissed();
        });
        this.dialog = bsd;

        Window w = bsd.getWindow();
        if (w != null) {
            w.setFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
        }
        bsd.show();
        if (w != null) {
            hideSystemBarsOnWindow(w);
            w.clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
        }
    }

    @NonNull
    private static LinearLayout makeTonalCard(@NonNull Context ctx, int topMarginPx, int bottomMarginPx) {
        LinearLayout card = new LinearLayout(ctx);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = topMarginPx;
        lp.bottomMargin = bottomMarginPx;
        card.setLayoutParams(lp);
        card.setBackgroundResource(R.drawable.bg_player_tonal_card);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPaddingRelative(dp(ctx, 14), dp(ctx, 12), dp(ctx, 14), dp(ctx, 12));
        return card;
    }

    @NonNull
    private static MaterialButton makePillChip(@NonNull Context ctx, @NonNull String label,
                                               int cornerRadiusPx, int textColor, int strokeColor) {
        MaterialButton btn = new MaterialButton(ctx, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        btn.setInsetTop(0);
        btn.setInsetBottom(0);
        btn.setMinHeight(0);
        btn.setMinimumHeight(0);
        btn.setMinWidth(0);
        btn.setMinimumWidth(0);
        btn.setPaddingRelative(dp(ctx, 12), 0, dp(ctx, 12), 0);
        btn.setText(label);
        btn.setAllCaps(false);
        btn.setLetterSpacing(0f);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        btn.setTextColor(textColor);
        btn.setCornerRadius(cornerRadiusPx);
        btn.setStrokeColor(ColorStateList.valueOf(strokeColor));
        btn.setStrokeWidth(dp(ctx, 1));
        btn.setSingleLine(true);
        return btn;
    }

    private static void applyChipHighlight(@NonNull MaterialButton btn,
                                           boolean selected,
                                           int activeAccent,
                                           @Nullable ColorStateList activeBg,
                                           @NonNull ColorStateList inactiveBg,
                                           int inactiveStroke,
                                           int inactiveText) {
        btn.setStrokeColor(ColorStateList.valueOf(selected ? activeAccent : inactiveStroke));
        btn.setBackgroundTintList(selected && activeBg != null ? activeBg : inactiveBg);
        btn.setTextColor(selected ? activeAccent : inactiveText);
        btn.setTypeface(selected ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
    }

    @NonNull
    private static MaterialSwitch addToggleRow(@NonNull Context ctx,
                                               @NonNull LinearLayout parent,
                                               int titleRes,
                                               int descRes,
                                               boolean initialChecked,
                                               int textColor,
                                               int secondaryTextColor,
                                               boolean enabled) {
        LinearLayout row = new LinearLayout(ctx);
        row.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPaddingRelative(0, dp(ctx, 4), 0, dp(ctx, 4));
        if (!enabled) {
            row.setAlpha(0.5f);
        }

        LinearLayout textCol = new LinearLayout(ctx);
        LinearLayout.LayoutParams textLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        textLp.setMarginEnd(dp(ctx, 12));
        textCol.setLayoutParams(textLp);
        textCol.setOrientation(LinearLayout.VERTICAL);

        TextView tvTitle = new TextView(ctx);
        tvTitle.setText(titleRes);
        tvTitle.setTextColor(textColor);
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        tvTitle.setTypeface(null, Typeface.BOLD);
        tvTitle.setLetterSpacing(0f);
        textCol.addView(tvTitle);

        TextView tvDesc = new TextView(ctx);
        LinearLayout.LayoutParams descLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        descLp.topMargin = dp(ctx, 2);
        tvDesc.setLayoutParams(descLp);
        tvDesc.setText(descRes);
        tvDesc.setTextColor(secondaryTextColor);
        tvDesc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        tvDesc.setLetterSpacing(0f);
        textCol.addView(tvDesc);
        row.addView(textCol);

        MaterialSwitch sw = new MaterialSwitch(ctx);
        sw.setChecked(initialChecked);
        sw.setEnabled(enabled);
        row.addView(sw);

        parent.addView(row);
        return sw;
    }

    private static void addHairlineDivider(@NonNull Context ctx, @NonNull LinearLayout parent, int color) {
        View divider = new View(ctx);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(ctx, 1)));
        lp.topMargin = dp(ctx, 8);
        lp.bottomMargin = dp(ctx, 8);
        divider.setLayoutParams(lp);
        divider.setBackgroundColor(color);
        parent.addView(divider);
    }

    private static void hideSystemBarsOnWindow(@NonNull Window w) {
        try {
            WindowCompat.setDecorFitsSystemWindows(w, false);
            WindowInsetsControllerCompat controller = WindowCompat.getInsetsController(w, w.getDecorView());
            if (controller != null) {
                controller.hide(WindowInsetsCompat.Type.systemBars());
                controller.setSystemBarsBehavior(
                        WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } catch (Throwable ignored) {
        }
    }

    private static int dp(@NonNull Context ctx, int dp) {
        return Math.round(dp * ctx.getResources().getDisplayMetrics().density);
    }
}
