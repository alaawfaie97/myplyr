package com.myplyr.mobile;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;
import androidx.core.graphics.drawable.DrawableCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * لوحة «أقسام الاشتراك»: بدل ٩١٨ قسمًا في شريط أفقي، مجموعات بالبادئة (عربي/بريطاني/4K…)
 * + بحث فوري + تثبيت الأقسام المستخدمة في أعلى شاشة التصفح + قفل وإخفاء الأقسام (Milestone 4).
 */
public final class IptvCategoriesSheet {

    public interface Listener {
        void onCategoryPicked(IptvModels.Category category);

        void onPinsChanged();
    }

    private static final int TYPE_GROUP = 0;
    private static final int TYPE_CATEGORY = 1;

    private final Activity activity;
    private final long subId;
    private final String section;
    private final List<IptvModels.Category> all;
    private final Listener listener;

    private final List<IptvCategoryGrouper.Group> groups;
    private final Set<String> expanded = new HashSet<>();
    private final List<Object> rows = new ArrayList<>();

    private BottomSheetDialog dialog;
    private RowAdapter adapter;
    private TextView tvPinsLabel;
    private TextView btnToggleHidden;
    private EditText etSearch;
    private View sheetContent;

    private IptvCategoriesSheet(Activity activity, long subId, String section,
                                List<IptvModels.Category> all, Listener listener) {
        this.activity = activity;
        this.subId = subId;
        this.section = section;
        this.all = all;
        this.listener = listener;
        this.groups = IptvCategoryGrouper.group(all);
    }

    public static void show(Activity activity, long subId, String section,
                            List<IptvModels.Category> categories, Listener listener) {
        if (activity == null || activity.isFinishing()) return;
        new IptvCategoriesSheet(activity, subId, section, categories, listener).open();
    }

    private void open() {
        dialog = new BottomSheetDialog(activity);
        View content = LayoutInflater.from(activity).inflate(R.layout.sheet_iptv_categories, null);
        sheetContent = content;

        tvPinsLabel = content.findViewById(R.id.tv_pins_label);
        btnToggleHidden = content.findViewById(R.id.btn_toggle_hidden);
        RecyclerView recycler = content.findViewById(R.id.recycler_cat);
        recycler.setLayoutManager(new LinearLayoutManager(activity));

        adapter = new RowAdapter();
        recycler.setAdapter(adapter);

        final int primaryColor = UiPolish.resolveThemeColor(
                activity, com.google.android.material.R.attr.colorPrimary, 0xFFE65100);
        etSearch = content.findViewById(R.id.et_cat_search);
        UiPolish.attachFocusRing(etSearch, primaryColor, 14f);
        etSearch.addTextChangedListener(new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                rebuildRows(s == null ? "" : s.toString());
            }

            @Override
            public void afterTextChanged(android.text.Editable s) {
            }
        });

        if (btnToggleHidden != null) {
            CategoryPrivacyStore privacy = CategoryPrivacyStore.getInstance(activity);
            btnToggleHidden.setText(privacy.isShowHiddenEnabled() ? R.string.cat_privacy_hide_hidden : R.string.cat_privacy_show_hidden);
            UiPolish.attachSpringTouch(btnToggleHidden);
            UiPolish.attachFocusRing(btnToggleHidden, primaryColor, 20f);
            btnToggleHidden.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                CategoryPrivacyStore p = CategoryPrivacyStore.getInstance(activity);
                if (p.isSessionUnlocked()) {
                    p.setShowHiddenEnabled(!p.isShowHiddenEnabled());
                    btnToggleHidden.setText(p.isShowHiddenEnabled() ? R.string.cat_privacy_hide_hidden : R.string.cat_privacy_show_hidden);
                    rebuildRows(etSearch != null ? etSearch.getText().toString() : "");
                    if (listener != null) listener.onPinsChanged();
                } else {
                    promptPin(activity, () -> {
                        p.setShowHiddenEnabled(true);
                        btnToggleHidden.setText(R.string.cat_privacy_hide_hidden);
                        rebuildRows(etSearch != null ? etSearch.getText().toString() : "");
                        if (listener != null) listener.onPinsChanged();
                    });
                }
            });
        }

        rebuildRows("");
        rebuildPins(content);

        final int baseBottomPad = recycler.getPaddingBottom();
        ViewCompat.setOnApplyWindowInsetsListener(recycler, (v, insets) -> {
            int bottomInset = insets.getInsets(WindowInsetsCompat.Type.navigationBars()
                    | WindowInsetsCompat.Type.ime()).bottom;
            v.setPadding(v.getPaddingLeft(), v.getPaddingTop(), v.getPaddingRight(),
                    baseBottomPad + bottomInset);
            return insets;
        });

        dialog.setContentView(content);
        View bottom = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
        if (bottom != null) {
            bottom.setBackgroundResource(android.R.color.transparent);
            BottomSheetBehavior<View> behavior = BottomSheetBehavior.from(bottom);
            behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
            behavior.setSkipCollapsed(true);
            ViewGroup.LayoutParams lp = bottom.getLayoutParams();
            lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
            lp.height = (int) (activity.getResources().getDisplayMetrics().heightPixels * 0.9f);
            bottom.setLayoutParams(lp);
            behavior.setMaxWidth(dp(activity, 600));
        }
        dialog.show();
    }

    /** شريط الأقسام المثبّتة داخل اللوحة (كبسة = اختيار، ضغطة مطوّلة = إزالة التثبيت). */
    private void rebuildPins(View content) {
        LinearLayout box = content.findViewById(R.id.container_pins);
        View scroll = content.findViewById(R.id.scroll_pins);
        box.removeAllViews();

        CategoryPrivacyStore privacy = CategoryPrivacyStore.getInstance(activity);
        String sSub = String.valueOf(subId);

        List<String> pins = IptvCatPrefs.pins(activity, subId, section);
        List<IptvModels.Category> pinnedCats = new ArrayList<>();
        for (String id : pins) {
            if (privacy.isHidden(sSub, id) && !privacy.isShowHiddenEnabled()) continue;
            IptvModels.Category c = findById(id);
            if (c != null) pinnedCats.add(c);
        }

        if (pinnedCats.isEmpty()) {
            scroll.setVisibility(View.GONE);
            if (tvPinsLabel != null) tvPinsLabel.setVisibility(View.GONE);
            return;
        }
        scroll.setVisibility(View.VISIBLE);
        if (tvPinsLabel != null) tvPinsLabel.setVisibility(View.VISIBLE);

        final int primaryColor = UiPolish.resolveThemeColor(
                activity, com.google.android.material.R.attr.colorPrimary, 0xFFE65100);
        for (IptvModels.Category c : pinnedCats) {
            TextView chip = (TextView) LayoutInflater.from(activity)
                    .inflate(R.layout.item_iptv_category_chip, box, false);
            chip.setText("★ " + c.name);
            chip.setTextColor(primaryColor);
            chip.setBackground(pillBg(
                    ColorUtils.setAlphaComponent(primaryColor, 32),
                    ColorUtils.setAlphaComponent(primaryColor, 96),
                    dp(activity, 20), dp(activity, 1)));
            UiPolish.attachSpringTouch(chip);
            UiPolish.attachFocusRing(chip, primaryColor, 20f);
            UiPolish.enableTabularNums(chip);
            chip.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                pick(c);
            });
            chip.setOnLongClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                IptvCatPrefs.togglePin(activity, subId, section, c.id);
                toast(activity.getString(R.string.iptv_cat_unpin_done, c.name));
                rebuildPins(content);
                if (listener != null) listener.onPinsChanged();
                return true;
            });
            box.addView(chip);
        }
    }

    private IptvModels.Category findById(String id) {
        if (id == null) return null;
        for (IptvModels.Category c : all) {
            if (c != null && id.equals(c.id)) return c;
        }
        return null;
    }

    private void pick(IptvModels.Category c) {
        if (c == null) return;
        IptvCatPrefs.setLast(activity, subId, section, c.id);
        if (listener != null) listener.onCategoryPicked(c);
        if (dialog != null) dialog.dismiss();
    }

    private void toast(String msg) {
        Toast.makeText(activity, msg, Toast.LENGTH_SHORT).show();
    }

    /** يبني صفوف العرض: مجموعات قابلة للفتح/الطي، أو نتائج بحث مسطّحة. */
    private void rebuildRows(String query) {
        rows.clear();
        String q = IptvCategoryGrouper.normalize(query);
        CategoryPrivacyStore privacy = CategoryPrivacyStore.getInstance(activity);
        String sSub = String.valueOf(subId);

        // Add custom bouquets group at the top if no query
        if (q.isEmpty()) {
            List<BouquetStore.CustomBouquet> bouquets = BouquetStore.getBouquets(activity, subId);
            if (!bouquets.isEmpty()) {
                IptvCategoryGrouper.Group bGroup = new IptvCategoryGrouper.Group("★ " + activity.getString(R.string.bouquet_dialog_title));
                for (BouquetStore.CustomBouquet b : bouquets) {
                    IptvModels.Category bc = new IptvModels.Category("bouquet_" + b.id, "📁 " + b.name);
                    bc.count = b.channelIds.size();
                    bGroup.categories.add(bc);
                }
                rows.add(bGroup);
                if (expanded.contains(bGroup.label)) {
                    rows.addAll(bGroup.categories);
                }
            }
        }

        if (!q.isEmpty()) {
            List<IptvModels.Category> hits = new ArrayList<>();
            for (IptvModels.Category c : all) {
                if (c == null || c.name == null) continue;
                if (privacy.isHidden(sSub, c.id) && !privacy.isShowHiddenEnabled()) continue;
                if (IptvCategoryGrouper.normalize(c.name).contains(q)) hits.add(c);
            }
            if (hits.isEmpty()) {
                rows.add(activity.getString(R.string.iptv_categories_no_match));
            } else {
                rows.addAll(hits);
            }
        } else {
            for (IptvCategoryGrouper.Group g : groups) {
                List<IptvModels.Category> visible = new ArrayList<>();
                for (IptvModels.Category c : g.categories) {
                    if (privacy.isHidden(sSub, c.id) && !privacy.isShowHiddenEnabled()) continue;
                    visible.add(c);
                }
                if (visible.isEmpty()) continue;
                IptvCategoryGrouper.Group gCopy = new IptvCategoryGrouper.Group(g.label);
                gCopy.categories.addAll(visible);
                rows.add(gCopy);
                if (expanded.contains(gCopy.label)) {
                    rows.addAll(gCopy.categories);
                }
            }
            if (rows.isEmpty()) {
                rows.add(activity.getString(R.string.iptv_categories_no_match));
            }
        }
        if (adapter != null) adapter.notifyDataSetChanged();
    }

    private static String headerText(IptvCategoryGrouper.Group g, boolean open) {
        return (open ? "▾ " : "▸ ") + g.label + "  (" + g.size() + ")";
    }

    private void showCategoryOptionsDialog(IptvModels.Category c) {
        CategoryPrivacyStore privacy = CategoryPrivacyStore.getInstance(activity);
        String sSub = String.valueOf(subId);
        boolean isPinned = IptvCatPrefs.pins(activity, subId, section).contains(c.id);
        boolean isLocked = privacy.isLocked(sSub, c.id);
        boolean isHidden = privacy.isHidden(sSub, c.id);

        CharSequence[] options = new CharSequence[]{
                isPinned ? activity.getString(R.string.iptv_cat_unpin_done, "") : activity.getString(R.string.iptv_cat_pin_done, ""),
                isLocked ? activity.getString(R.string.cat_privacy_unlock) : activity.getString(R.string.cat_privacy_lock),
                isHidden ? activity.getString(R.string.cat_privacy_unhide) : activity.getString(R.string.cat_privacy_hide)
        };

        new MaterialAlertDialogBuilder(activity)
                .setTitle(c.name)
                .setItems(options, (d, which) -> {
                    if (which == 0) {
                        boolean now = IptvCatPrefs.togglePin(activity, subId, section, c.id);
                        toast(now ? activity.getString(R.string.iptv_cat_pin_done, c.name)
                                : activity.getString(R.string.iptv_cat_unpin_done, c.name));
                        if (sheetContent != null) rebuildPins(sheetContent);
                        if (listener != null) listener.onPinsChanged();
                        rebuildRows(etSearch != null ? etSearch.getText().toString() : "");
                    } else if (which == 1) {
                        if (isLocked) {
                            if (privacy.isSessionUnlocked()) {
                                privacy.unlockCategoryPermanently(sSub, c.id);
                                toast(activity.getString(R.string.cat_privacy_unlock));
                                rebuildRows(etSearch != null ? etSearch.getText().toString() : "");
                                if (listener != null) listener.onPinsChanged();
                            } else {
                                promptPin(activity, () -> {
                                    privacy.unlockCategoryPermanently(sSub, c.id);
                                    toast(activity.getString(R.string.cat_privacy_unlock));
                                    rebuildRows(etSearch != null ? etSearch.getText().toString() : "");
                                    if (listener != null) listener.onPinsChanged();
                                });
                            }
                        } else {
                            privacy.lockCategory(sSub, c.id);
                            toast(activity.getString(R.string.cat_privacy_lock));
                            rebuildRows(etSearch != null ? etSearch.getText().toString() : "");
                            if (listener != null) listener.onPinsChanged();
                        }
                    } else if (which == 2) {
                        if (isHidden) {
                            if (privacy.isSessionUnlocked()) {
                                privacy.unhideCategory(sSub, c.id);
                                toast(activity.getString(R.string.cat_privacy_unhide));
                                rebuildRows(etSearch != null ? etSearch.getText().toString() : "");
                                if (listener != null) listener.onPinsChanged();
                            } else {
                                promptPin(activity, () -> {
                                    privacy.unhideCategory(sSub, c.id);
                                    toast(activity.getString(R.string.cat_privacy_unhide));
                                    rebuildRows(etSearch != null ? etSearch.getText().toString() : "");
                                    if (listener != null) listener.onPinsChanged();
                                });
                            }
                        } else {
                            privacy.hideCategory(sSub, c.id);
                            toast(activity.getString(R.string.cat_privacy_hide));
                            rebuildRows(etSearch != null ? etSearch.getText().toString() : "");
                            if (listener != null) listener.onPinsChanged();
                        }
                    }
                })
                .show();
    }

    private void promptPin(Activity act, Runnable onUnlocked) {
        final EditText input = new EditText(act);
        input.setHint(R.string.cat_privacy_pin_hint);
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        FrameLayout container = new FrameLayout(act);
        int pad = (int) (16 * act.getResources().getDisplayMetrics().density);
        container.setPadding(pad, pad / 2, pad, 0);
        container.addView(input);

        new MaterialAlertDialogBuilder(act)
                .setTitle(R.string.cat_privacy_pin_title)
                .setView(container)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    String pin = input.getText() != null ? input.getText().toString().trim() : "";
                    CategoryPrivacyStore p = CategoryPrivacyStore.getInstance(act);
                    if (p.unlockSession(pin)) {
                        Toast.makeText(act, R.string.cat_privacy_session_unlocked, Toast.LENGTH_SHORT).show();
                        if (onUnlocked != null) onUnlocked.run();
                    } else {
                        Toast.makeText(act, R.string.cat_privacy_pin_incorrect, Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private final class RowAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

        @Override
        public int getItemViewType(int position) {
            return rows.get(position) instanceof IptvCategoryGrouper.Group ? TYPE_GROUP : TYPE_CATEGORY;
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            LayoutInflater inf = LayoutInflater.from(parent.getContext());
            if (viewType == TYPE_GROUP) {
                return new GroupHolder(inf.inflate(R.layout.item_iptv_cat_group, parent, false));
            }
            return new CatHolder(inf.inflate(R.layout.item_iptv_cat_row, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            Object o = rows.get(position);
            int primaryColor = UiPolish.resolveThemeColor(
                    activity, com.google.android.material.R.attr.colorPrimary, 0xFFE65100);
            if (holder instanceof GroupHolder) {
                IptvCategoryGrouper.Group g = (IptvCategoryGrouper.Group) o;
                boolean open = expanded.contains(g.label);
                GroupHolder gh = (GroupHolder) holder;
                gh.tv.setText(headerText(g, open));
                int surfaceCard = UiPolish.resolveThemeColor(
                        activity, com.google.android.material.R.attr.colorSurfaceContainer, 0xFF1A1E29);
                int surfaceCardHigh = UiPolish.resolveThemeColor(
                        activity, com.google.android.material.R.attr.colorSurfaceContainerHigh, 0xFF232836);
                int outlineColor = UiPolish.resolveThemeColor(
                        activity, com.google.android.material.R.attr.colorOutlineVariant, 0x33FFFFFF);
                gh.itemView.setBackground(pillBg(
                        open ? surfaceCardHigh : surfaceCard,
                        open ? ColorUtils.setAlphaComponent(primaryColor, 110) : outlineColor,
                        dp(activity, 12), dp(activity, 1)));
                Drawable folder = ContextCompat.getDrawable(activity, R.drawable.ic_folder);
                if (folder != null) {
                    folder = DrawableCompat.wrap(folder.mutate());
                    DrawableCompat.setTint(folder, primaryColor);
                    gh.tv.setCompoundDrawablePadding(dp(activity, 8));
                    gh.tv.setCompoundDrawablesRelativeWithIntrinsicBounds(folder, null, null, null);
                }
                UiPolish.enableTabularNums(gh.tv);
                gh.itemView.setOnClickListener(v -> {
                    v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                    if (open) expanded.remove(g.label);
                    else expanded.add(g.label);
                    rebuildRows("");
                });
            } else if (holder instanceof CatHolder) {
                CatHolder h = (CatHolder) holder;
                if (o instanceof IptvModels.Category) {
                    IptvModels.Category c = (IptvModels.Category) o;
                    CategoryPrivacyStore privacy = CategoryPrivacyStore.getInstance(activity);
                    String sSub = String.valueOf(subId);
                    boolean pinned = IptvCatPrefs.pins(activity, subId, section).contains(c.id);
                    boolean isLocked = privacy.isLocked(sSub, c.id);
                    boolean isHidden = privacy.isHidden(sSub, c.id);
                    StringBuilder label = new StringBuilder();
                    if (pinned) label.append("★ ");
                    label.append(c.name);
                    if (isHidden) label.append("  ·  ").append(activity.getString(R.string.cat_privacy_hide));
                    h.tv.setText(label.toString());
                    h.tv.setAlpha(isHidden ? 0.65f : 1f);
                    if (isLocked) {
                        Drawable lockIcon = ContextCompat.getDrawable(activity, R.drawable.ic_lock);
                        if (lockIcon != null) {
                            lockIcon = DrawableCompat.wrap(lockIcon.mutate());
                            DrawableCompat.setTint(lockIcon, ContextCompat.getColor(activity, R.color.status_auth_text));
                            h.tv.setCompoundDrawablePadding(dp(activity, 8));
                            h.tv.setCompoundDrawablesRelativeWithIntrinsicBounds(lockIcon, null, null, null);
                        }
                    } else {
                        h.tv.setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, null, null);
                    }
                    h.tv.setOnClickListener(v -> {
                        v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                        pick(c);
                    });
                    h.tv.setOnLongClickListener(v -> {
                        v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                        showCategoryOptionsDialog(c);
                        return true;
                    });
                } else {
                    h.tv.setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, null, null);
                    h.tv.setAlpha(1f);
                    h.tv.setText(String.valueOf(o));
                    h.tv.setOnClickListener(null);
                    h.tv.setOnLongClickListener(null);
                }
            }
        }

        @Override
        public int getItemCount() {
            return rows.size();
        }
    }

    private static int dp(Context ctx, int value) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value,
                ctx.getResources().getDisplayMetrics());
    }

    private static GradientDrawable pillBg(int fillColor, int strokeColor, int radiusPx, int strokePx) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setColor(fillColor);
        d.setCornerRadius(radiusPx);
        if (strokePx > 0) d.setStroke(strokePx, strokeColor);
        return d;
    }

    private static final class GroupHolder extends RecyclerView.ViewHolder {
        final TextView tv;

        GroupHolder(@NonNull View itemView) {
            super(itemView);
            tv = itemView.findViewById(R.id.tv_group_label);
            int primaryColor = UiPolish.resolveThemeColor(
                    itemView.getContext(), com.google.android.material.R.attr.colorPrimary, 0xFFE65100);
            UiPolish.attachSpringTouch(itemView);
            UiPolish.attachFocusRing(itemView, primaryColor, 12f);
            UiPolish.enableTabularNums(tv);
        }
    }

    private static final class CatHolder extends RecyclerView.ViewHolder {
        final TextView tv;

        CatHolder(@NonNull View itemView) {
            super(itemView);
            tv = itemView.findViewById(R.id.tv_cat_row);
            int primaryColor = UiPolish.resolveThemeColor(
                    itemView.getContext(), com.google.android.material.R.attr.colorPrimary, 0xFFE65100);
            UiPolish.attachSpringTouch(itemView);
            UiPolish.attachFocusRing(itemView, primaryColor, 10f);
            UiPolish.enableTabularNums(tv);
        }
    }
}
