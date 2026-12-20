package com.myplyr.mobile;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.text.InputFilter;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.core.widget.NestedScrollView;
import androidx.media3.common.util.UnstableApi;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Material 3 RTL Arabic BottomSheetDialog for managing per-video timestamped bookmarks.
 * Matches {@link EqualizerSheet} cinema styling.
 */
@OptIn(markerClass = UnstableApi.class)
public final class VideoBookmarkSheet {

    public interface Host {
        @NonNull
        Activity hostActivity();

        boolean isHostAlive();

        @NonNull
        String mediaKey();

        @Nullable
        String mediaTitle();

        long currentPositionMs();

        boolean isLiveStream();

        void onSeekToBookmark(long positionMs);

        void onBookmarksChanged();

        default void onSheetDismissed() {
        }
    }

    private final Host host;
    @Nullable
    private BottomSheetDialog dialog;
    private boolean dismissed = false;

    private TextView tvCountBadge;
    private MaterialButton btnClearAll;
    private RecyclerView rvBookmarks;
    private View layoutEmpty;
    private BookmarkAdapter adapter;

    public VideoBookmarkSheet(@NonNull Host host) {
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
        final int textColor = ContextCompat.getColor(activity, R.color.text);
        final int secondaryTextColor = ContextCompat.getColor(activity, R.color.text_secondary);
        final int dimColor = ContextCompat.getColor(activity, R.color.dim);
        final int blockedTextColor = ContextCompat.getColor(activity, R.color.status_blocked_text);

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

        // Header Row (Title + Count Badge + Clear All)
        LinearLayout headerRow = new LinearLayout(activity);
        headerRow.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView tvTitle = new TextView(activity);
        tvTitle.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tvTitle.setText(R.string.player_pro_bookmarks_title);
        tvTitle.setTextColor(textColor);
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18.5f);
        tvTitle.setTypeface(null, Typeface.BOLD);
        tvTitle.setLetterSpacing(0f);
        headerRow.addView(tvTitle);

        tvCountBadge = new TextView(activity);
        LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        badgeLp.setMarginStart(dp(activity, 8));
        tvCountBadge.setLayoutParams(badgeLp);
        tvCountBadge.setBackgroundResource(R.drawable.bg_player_pill_glass);
        tvCountBadge.setPaddingRelative(dp(activity, 10), dp(activity, 4), dp(activity, 10), dp(activity, 4));
        tvCountBadge.setTextColor(secondaryTextColor);
        tvCountBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        tvCountBadge.setTypeface(null, Typeface.BOLD);
        UiPolish.enableTabularNums(tvCountBadge);
        headerRow.addView(tvCountBadge);

        btnClearAll = new MaterialButton(activity, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        LinearLayout.LayoutParams clearLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(activity, 32));
        clearLp.setMarginStart(dp(activity, 8));
        btnClearAll.setLayoutParams(clearLp);
        btnClearAll.setInsetTop(0);
        btnClearAll.setInsetBottom(0);
        btnClearAll.setMinHeight(0);
        btnClearAll.setMinimumHeight(0);
        btnClearAll.setMinWidth(0);
        btnClearAll.setMinimumWidth(0);
        btnClearAll.setPaddingRelative(dp(activity, 10), 0, dp(activity, 10), 0);
        btnClearAll.setText(R.string.player_pro_bookmark_clear_all);
        btnClearAll.setAllCaps(false);
        btnClearAll.setLetterSpacing(0f);
        btnClearAll.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        btnClearAll.setTextColor(blockedTextColor);
        btnClearAll.setCornerRadius(activity.getResources().getDimensionPixelSize(R.dimen.radius_pill));
        btnClearAll.setStrokeColor(ColorStateList.valueOf(ColorUtils.setAlphaComponent(blockedTextColor, 0x55)));
        btnClearAll.setStrokeWidth(dp(activity, 1));
        UiPolish.attachSpringTouch(btnClearAll);
        UiPolish.attachFocusRing(btnClearAll, activeAccent, 18f);
        headerRow.addView(btnClearAll);

        container.addView(headerRow);

        String mediaTitle = host.mediaTitle();
        if (mediaTitle != null && !mediaTitle.trim().isEmpty()) {
            TextView tvMediaSubtitle = new TextView(activity);
            LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            subLp.topMargin = dp(activity, 4);
            tvMediaSubtitle.setLayoutParams(subLp);
            tvMediaSubtitle.setText(mediaTitle.trim());
            tvMediaSubtitle.setTextColor(secondaryTextColor);
            tvMediaSubtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            tvMediaSubtitle.setSingleLine(true);
            tvMediaSubtitle.setEllipsize(TextUtils.TruncateAt.END);
            tvMediaSubtitle.setLetterSpacing(0f);
            container.addView(tvMediaSubtitle);
        }

        // Quick-Add Card
        final boolean isLive = host.isLiveStream();
        final long currentPosMs = Math.max(0L, host.currentPositionMs());

        LinearLayout quickAddCard = new LinearLayout(activity);
        LinearLayout.LayoutParams addCardLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        addCardLp.topMargin = dp(activity, 12);
        addCardLp.bottomMargin = dp(activity, 12);
        quickAddCard.setLayoutParams(addCardLp);
        quickAddCard.setBackgroundResource(R.drawable.bg_player_tonal_card);
        quickAddCard.setOrientation(LinearLayout.VERTICAL);
        quickAddCard.setPaddingRelative(dp(activity, 14), dp(activity, 12), dp(activity, 14), dp(activity, 12));

        LinearLayout inputRow = new LinearLayout(activity);
        inputRow.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        inputRow.setOrientation(LinearLayout.HORIZONTAL);
        inputRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView tvCurrentPosPill = new TextView(activity);
        LinearLayout.LayoutParams posPillLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(activity, 38));
        posPillLp.setMarginEnd(dp(activity, 8));
        tvCurrentPosPill.setLayoutParams(posPillLp);
        tvCurrentPosPill.setBackgroundResource(R.drawable.bg_hold_indicator);
        tvCurrentPosPill.setGravity(Gravity.CENTER);
        tvCurrentPosPill.setPaddingRelative(dp(activity, 12), 0, dp(activity, 12), 0);
        tvCurrentPosPill.setText(isLive ? "--:--" : PlayerExtrasHelper.formatDurationCompact(currentPosMs));
        tvCurrentPosPill.setTextColor(activeAccent);
        tvCurrentPosPill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        tvCurrentPosPill.setTypeface(null, Typeface.BOLD);
        UiPolish.enableTabularNums(tvCurrentPosPill);
        inputRow.addView(tvCurrentPosPill);

        final EditText etNote = new EditText(activity);
        LinearLayout.LayoutParams etLp = new LinearLayout.LayoutParams(0, dp(activity, 40), 1f);
        etNote.setLayoutParams(etLp);
        etNote.setBackgroundResource(R.drawable.bg_social_input);
        etNote.setPaddingRelative(dp(activity, 12), 0, dp(activity, 12), 0);
        etNote.setHint(R.string.player_pro_bookmark_note_hint);
        etNote.setTextColor(textColor);
        etNote.setHintTextColor(dimColor);
        etNote.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        etNote.setSingleLine(true);
        etNote.setImeOptions(EditorInfo.IME_ACTION_DONE);
        etNote.setFilters(new InputFilter[]{new InputFilter.LengthFilter(80)});
        etNote.setEnabled(!isLive);
        inputRow.addView(etNote);
        quickAddCard.addView(inputRow);

        MaterialButton btnAddCurrent = new MaterialButton(activity);
        LinearLayout.LayoutParams btnAddLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 42));
        btnAddLp.topMargin = dp(activity, 10);
        btnAddCurrent.setLayoutParams(btnAddLp);
        btnAddCurrent.setInsetTop(0);
        btnAddCurrent.setInsetBottom(0);
        btnAddCurrent.setMinHeight(0);
        btnAddCurrent.setMinimumHeight(0);
        btnAddCurrent.setText(isLive ? R.string.player_pro_bookmarks_live_unsupported : R.string.player_pro_bookmark_add_at_current);
        btnAddCurrent.setAllCaps(false);
        btnAddCurrent.setLetterSpacing(0f);
        btnAddCurrent.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        btnAddCurrent.setTypeface(null, Typeface.BOLD);
        btnAddCurrent.setIconResource(R.drawable.ic_bookmark_player);
        btnAddCurrent.setIconGravity(MaterialButton.ICON_GRAVITY_TEXT_START);
        btnAddCurrent.setIconSize(dp(activity, 18));
        btnAddCurrent.setIconPadding(dp(activity, 8));
        btnAddCurrent.setCornerRadius(activity.getResources().getDimensionPixelSize(R.dimen.radius_pill));
        btnAddCurrent.setBackgroundTintList(ColorStateList.valueOf(activeAccent));
        int onPrimary = UiPolish.contrastTextColor(activeAccent);
        btnAddCurrent.setTextColor(onPrimary);
        btnAddCurrent.setIconTint(ColorStateList.valueOf(onPrimary));
        if (isLive) {
            quickAddCard.setAlpha(0.55f);
        }
        UiPolish.attachSpringTouch(btnAddCurrent);
        UiPolish.attachFocusRing(btnAddCurrent, activeAccent, 20f);
        quickAddCard.addView(btnAddCurrent);
        container.addView(quickAddCard);

        // Bookmarks RecyclerView
        rvBookmarks = new RecyclerView(activity);
        rvBookmarks.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        rvBookmarks.setLayoutManager(new LinearLayoutManager(activity));
        rvBookmarks.setNestedScrollingEnabled(false);
        rvBookmarks.setItemAnimator(null);
        adapter = new BookmarkAdapter(activity, activeAccent, textColor, secondaryTextColor, blockedTextColor);
        rvBookmarks.setAdapter(adapter);
        container.addView(rvBookmarks);

        // Clean Empty State
        LinearLayout emptyBox = new LinearLayout(activity);
        LinearLayout.LayoutParams emptyLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        emptyLp.topMargin = dp(activity, 8);
        emptyBox.setLayoutParams(emptyLp);
        emptyBox.setOrientation(LinearLayout.VERTICAL);
        emptyBox.setGravity(Gravity.CENTER);
        emptyBox.setPaddingRelative(dp(activity, 16), dp(activity, 24), dp(activity, 16), dp(activity, 20));
        emptyBox.setBackgroundResource(R.drawable.bg_player_tonal_card);

        ImageView ivEmpty = new ImageView(activity);
        LinearLayout.LayoutParams ivEmptyLp = new LinearLayout.LayoutParams(dp(activity, 40), dp(activity, 40));
        ivEmpty.setLayoutParams(ivEmptyLp);
        ivEmpty.setImageResource(R.drawable.ic_bookmark_player);
        ivEmpty.setColorFilter(ColorUtils.setAlphaComponent(activeAccent, 0xCC));
        ivEmpty.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        emptyBox.addView(ivEmpty);

        TextView tvEmptyTitle = new TextView(activity);
        LinearLayout.LayoutParams emptyTitleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        emptyTitleLp.topMargin = dp(activity, 10);
        tvEmptyTitle.setLayoutParams(emptyTitleLp);
        tvEmptyTitle.setText(R.string.player_pro_bookmarks_empty_title);
        tvEmptyTitle.setTextColor(textColor);
        tvEmptyTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        tvEmptyTitle.setTypeface(null, Typeface.BOLD);
        tvEmptyTitle.setGravity(Gravity.CENTER);
        tvEmptyTitle.setLetterSpacing(0f);
        emptyBox.addView(tvEmptyTitle);

        TextView tvEmptyHint = new TextView(activity);
        LinearLayout.LayoutParams emptyHintLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        emptyHintLp.topMargin = dp(activity, 6);
        tvEmptyHint.setLayoutParams(emptyHintLp);
        tvEmptyHint.setText(R.string.player_pro_bookmarks_empty_hint);
        tvEmptyHint.setTextColor(secondaryTextColor);
        tvEmptyHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        tvEmptyHint.setGravity(Gravity.CENTER);
        tvEmptyHint.setLetterSpacing(0f);
        emptyBox.addView(tvEmptyHint);

        this.layoutEmpty = emptyBox;
        container.addView(emptyBox);

        final Runnable addCurrentAction = () -> {
            if (isLive) {
                Toast.makeText(activity, R.string.player_pro_bookmarks_live_unsupported, Toast.LENGTH_SHORT).show();
                return;
            }
            String key = host.mediaKey();
            long pos = host.currentPositionMs();
            if (key.isEmpty() || pos < 0L) {
                Toast.makeText(activity, R.string.player_pro_bookmarks_live_unsupported, Toast.LENGTH_SHORT).show();
                return;
            }
            String note = etNote.getText() != null ? etNote.getText().toString().trim() : "";
            VideoBookmarkStore.Bookmark added = VideoBookmarkStore.get(activity).add(key, pos, note);
            if (added != null) {
                etNote.setText("");
                refreshList(activity);
                host.onBookmarksChanged();
                Toast.makeText(activity,
                        activity.getString(R.string.player_pro_bookmark_added_toast,
                                PlayerExtrasHelper.formatDurationCompact(added.positionMs)),
                        Toast.LENGTH_SHORT).show();
            }
        };

        btnAddCurrent.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            addCurrentAction.run();
        });

        etNote.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                addCurrentAction.run();
                return true;
            }
            return false;
        });

        btnClearAll.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            new MaterialAlertDialogBuilder(activity)
                    .setTitle(R.string.player_pro_bookmark_clear_confirm_title)
                    .setMessage(R.string.player_pro_bookmark_clear_confirm_msg)
                    .setPositiveButton(R.string.player_pro_bookmark_clear_all, (d, w) -> {
                        if (VideoBookmarkStore.get(activity).clearForMedia(host.mediaKey())) {
                            refreshList(activity);
                            host.onBookmarksChanged();
                        }
                    })
                    .setNegativeButton(R.string.cancel, null)
                    .show();
        });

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

        refreshList(activity);

        Window w = bsd.getWindow();
        if (w != null) {
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            w.setFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
        }
        bsd.show();
        if (w != null) {
            hideSystemBarsOnWindow(w);
            w.clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
        }
    }

    private void refreshList(@NonNull Activity activity) {
        String key = host.mediaKey();
        List<VideoBookmarkStore.Bookmark> items = key.isEmpty()
                ? Collections.emptyList()
                : VideoBookmarkStore.get(activity).getForMedia(key);
        adapter.setItems(items);
        if (tvCountBadge != null) {
            tvCountBadge.setText(activity.getString(R.string.player_pro_bookmarks_count_badge, items.size()));
        }
        boolean empty = items.isEmpty();
        if (btnClearAll != null) {
            btnClearAll.setVisibility(empty ? View.GONE : View.VISIBLE);
        }
        if (layoutEmpty != null) {
            layoutEmpty.setVisibility(empty ? View.VISIBLE : View.GONE);
        }
        if (rvBookmarks != null) {
            rvBookmarks.setVisibility(empty ? View.GONE : View.VISIBLE);
        }
    }

    private void showEditLabelDialog(@NonNull Activity activity, @NonNull VideoBookmarkStore.Bookmark bm) {
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        int pad = dp(activity, 18);
        box.setPaddingRelative(pad, dp(activity, 12), pad, dp(activity, 4));

        final EditText input = new EditText(activity);
        input.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 44)));
        input.setBackgroundResource(R.drawable.bg_social_input);
        input.setPaddingRelative(dp(activity, 12), 0, dp(activity, 12), 0);
        input.setHint(R.string.player_pro_bookmark_edit_hint);
        input.setText(bm.label);
        input.setSelection(bm.label.length());
        input.setSingleLine(true);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(80)});
        input.setTextColor(ContextCompat.getColor(activity, R.color.text));
        input.setHintTextColor(ContextCompat.getColor(activity, R.color.dim));
        box.addView(input);

        new MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.player_pro_bookmark_edit_title)
                .setView(box)
                .setPositiveButton(R.string.player_pro_bookmark_save, (d, w) -> {
                    String updated = input.getText() != null ? input.getText().toString().trim() : "";
                    if (VideoBookmarkStore.get(activity).updateLabel(host.mediaKey(), bm.id, updated)) {
                        refreshList(activity);
                        host.onBookmarksChanged();
                        Toast.makeText(activity, R.string.player_pro_bookmark_updated_toast, Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private final class BookmarkAdapter extends RecyclerView.Adapter<BookmarkAdapter.BMVH> {
        private final Activity activity;
        private final int accentColor;
        private final int textColor;
        private final int secondaryTextColor;
        private final int deleteTint;
        private List<VideoBookmarkStore.Bookmark> items = Collections.emptyList();

        BookmarkAdapter(@NonNull Activity activity, int accentColor, int textColor,
                        int secondaryTextColor, int deleteTint) {
            this.activity = activity;
            this.accentColor = accentColor;
            this.textColor = textColor;
            this.secondaryTextColor = secondaryTextColor;
            this.deleteTint = deleteTint;
        }

        void setItems(@NonNull List<VideoBookmarkStore.Bookmark> next) {
            this.items = new ArrayList<>(next);
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public BMVH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            LinearLayout card = new LinearLayout(activity);
            RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(activity, 4);
            lp.bottomMargin = dp(activity, 4);
            card.setLayoutParams(lp);
            card.setOrientation(LinearLayout.HORIZONTAL);
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setBackgroundResource(R.drawable.bg_player_tonal_card);
            card.setForeground(ContextCompat.getDrawable(activity, R.drawable.bg_player_drawer_item_ripple));
            card.setPaddingRelative(dp(activity, 12), dp(activity, 10), dp(activity, 10), dp(activity, 10));
            card.setClickable(true);
            card.setFocusable(true);
            card.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
            UiPolish.attachSpringTouch(card);
            UiPolish.attachFocusRing(card, accentColor, 16f);

            TextView tvTimePill = new TextView(activity);
            LinearLayout.LayoutParams pillLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(activity, 32));
            pillLp.setMarginEnd(dp(activity, 10));
            tvTimePill.setLayoutParams(pillLp);
            tvTimePill.setBackgroundResource(R.drawable.bg_hold_indicator);
            tvTimePill.setGravity(Gravity.CENTER);
            tvTimePill.setPaddingRelative(dp(activity, 10), 0, dp(activity, 10), 0);
            tvTimePill.setTextColor(accentColor);
            tvTimePill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            tvTimePill.setTypeface(null, Typeface.BOLD);
            UiPolish.enableTabularNums(tvTimePill);
            card.addView(tvTimePill);

            TextView tvLabel = new TextView(activity);
            LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            labelLp.setMarginEnd(dp(activity, 8));
            tvLabel.setLayoutParams(labelLp);
            tvLabel.setMaxLines(2);
            tvLabel.setEllipsize(TextUtils.TruncateAt.END);
            tvLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            tvLabel.setLetterSpacing(0f);
            card.addView(tvLabel);

            TextView btnEdit = new TextView(activity);
            LinearLayout.LayoutParams editLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(activity, 34));
            editLp.setMarginEnd(dp(activity, 6));
            btnEdit.setLayoutParams(editLp);
            btnEdit.setBackgroundResource(R.drawable.bg_glass_pill);
            btnEdit.setGravity(Gravity.CENTER);
            btnEdit.setPaddingRelative(dp(activity, 10), 0, dp(activity, 10), 0);
            btnEdit.setText(R.string.player_pro_bookmark_edit_btn);
            btnEdit.setContentDescription(activity.getString(R.string.player_pro_bookmark_edit_desc));
            btnEdit.setTextColor(secondaryTextColor);
            btnEdit.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            btnEdit.setTypeface(null, Typeface.BOLD);
            btnEdit.setClickable(true);
            btnEdit.setFocusable(true);
            UiPolish.attachSpringTouch(btnEdit);
            UiPolish.attachFocusRing(btnEdit, accentColor, 17f);
            card.addView(btnEdit);

            ImageButton btnDelete = new ImageButton(activity);
            LinearLayout.LayoutParams delLp = new LinearLayout.LayoutParams(dp(activity, 34), dp(activity, 34));
            btnDelete.setLayoutParams(delLp);
            btnDelete.setBackgroundResource(R.drawable.bg_glass_circle);
            btnDelete.setImageResource(R.drawable.ic_delete);
            btnDelete.setScaleType(ImageView.ScaleType.FIT_CENTER);
            btnDelete.setPadding(dp(activity, 7), dp(activity, 7), dp(activity, 7), dp(activity, 7));
            btnDelete.setColorFilter(deleteTint);
            btnDelete.setContentDescription(activity.getString(R.string.player_pro_bookmark_delete_desc));
            UiPolish.attachSpringTouch(btnDelete);
            UiPolish.attachFocusRing(btnDelete, accentColor, 17f);
            card.addView(btnDelete);

            return new BMVH(card, tvTimePill, tvLabel, btnEdit, btnDelete);
        }

        @Override
        public void onBindViewHolder(@NonNull BMVH h, int position) {
            VideoBookmarkStore.Bookmark bm = items.get(position);
            String formattedTime = PlayerExtrasHelper.formatDurationCompact(bm.positionMs);
            h.tvTimePill.setText(formattedTime);
            if (!bm.label.isEmpty()) {
                h.tvLabel.setText(bm.label);
                h.tvLabel.setTextColor(textColor);
                h.tvLabel.setTypeface(null, Typeface.BOLD);
            } else {
                h.tvLabel.setText(activity.getString(R.string.player_pro_bookmark_default_label, formattedTime));
                h.tvLabel.setTextColor(secondaryTextColor);
                h.tvLabel.setTypeface(null, Typeface.NORMAL);
            }

            h.itemView.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                host.onSeekToBookmark(bm.positionMs);
                dismiss();
            });
            h.btnEdit.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                showEditLabelDialog(activity, bm);
            });
            h.btnDelete.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                if (VideoBookmarkStore.get(activity).delete(host.mediaKey(), bm.id)) {
                    refreshList(activity);
                    host.onBookmarksChanged();
                    Toast.makeText(activity, R.string.player_pro_bookmark_deleted_toast, Toast.LENGTH_SHORT).show();
                }
            });
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        final class BMVH extends RecyclerView.ViewHolder {
            final TextView tvTimePill;
            final TextView tvLabel;
            final TextView btnEdit;
            final ImageButton btnDelete;

            BMVH(@NonNull View itemView, TextView tvTimePill, TextView tvLabel,
                 TextView btnEdit, ImageButton btnDelete) {
                super(itemView);
                this.tvTimePill = tvTimePill;
                this.tvLabel = tvLabel;
                this.btnEdit = btnEdit;
                this.btnDelete = btnDelete;
            }
        }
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
