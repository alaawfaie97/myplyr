package com.myplyr.mobile;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import java.util.List;

public class IptvCategoryAdapter extends RecyclerView.Adapter<IptvCategoryAdapter.ViewHolder> {

    public interface Listener {
        void onCategorySelected(IptvModels.Category category);
    }

    public interface LongPressListener {
        void onCategoryLongPressed(IptvModels.Category category);
    }

    private final List<IptvModels.Category> categories;
    private final Listener listener;
    private LongPressListener longPressListener;
    private String selectedId = "all";

    public IptvCategoryAdapter(List<IptvModels.Category> categories, Listener listener) {
        this.categories = categories;
        this.listener = listener;
    }

    public void setOnCategoryLongClickListener(LongPressListener l) {
        this.longPressListener = l;
    }

    /** الاختيار بمعرّف القسم لا برقم الموضع: الشريط أصبح قائمة مُصفّاة (مثبّتة + آخر مستخدم). */
    public void setSelectedId(String id) {
        this.selectedId = (id == null || id.isEmpty()) ? "all" : id;
        notifyDataSetChanged();
    }

    public String getSelectedId() {
        return selectedId;
    }

    /** للتوافق مع النداءات القديمة: تُحوَّل إلى معرّف القسم في الموضع المطلوب. */
    public void setSelectedIndex(int index) {
        if (index >= 0 && index < categories.size() && categories.get(index) != null) {
            setSelectedId(categories.get(index).id);
        }
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_iptv_category_chip, parent, false);
        return new ViewHolder(v);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        IptvModels.Category category = categories.get(position);
        boolean isSelected = category != null && category.id != null && category.id.equals(selectedId);

        String text = category == null || category.name == null ? "" : category.name;
        if (category != null && category.count > 0) {
            text += " (" + category.count + ")";
        }
        holder.tvCategoryName.setText(text);

        if (isSelected) {
            holder.tvCategoryName.setBackgroundResource(R.drawable.bg_hold_indicator);
            holder.tvCategoryName.setTextColor(ContextCompat.getColor(holder.itemView.getContext(), R.color.accent));
        } else {
            holder.tvCategoryName.setBackgroundResource(R.drawable.bg_pill_indicator);
            holder.tvCategoryName.setTextColor(ContextCompat.getColor(holder.itemView.getContext(), R.color.dim));
        }

        holder.itemView.setOnClickListener(v -> {
            int pos = holder.getAdapterPosition();
            if (pos == RecyclerView.NO_POSITION || categories.get(pos) == null) return;
            IptvModels.Category c = categories.get(pos);
            if (c.id != null && c.id.equals(selectedId)) return;
            selectedId = c.id;
            notifyDataSetChanged();
            if (listener != null) listener.onCategorySelected(c);
        });

        holder.itemView.setOnLongClickListener(v -> {
            int pos = holder.getAdapterPosition();
            if (pos == RecyclerView.NO_POSITION || categories.get(pos) == null) return false;
            if (longPressListener != null) {
                longPressListener.onCategoryLongPressed(categories.get(pos));
                return true;
            }
            return false;
        });
    }

    @Override
    public int getItemCount() {
        return categories.size();
    }

    static class ViewHolder extends RecyclerView.ViewHolder {
        final TextView tvCategoryName;

        ViewHolder(@NonNull View itemView) {
            super(itemView);
            tvCategoryName = (TextView) itemView;
        }
    }
}
