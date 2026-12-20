package com.myplyr.mobile;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import org.json.JSONObject;

import java.util.List;
import com.myplyr.mobile.i18n.T;

public class IptvSubscriptionAdapter extends RecyclerView.Adapter<IptvSubscriptionAdapter.ViewHolder> {

    public interface Listener {
        void onOpen(JSONObject subscription);
        void onDelete(JSONObject subscription);
        void onLongClick(JSONObject subscription);
    }

    private final List<JSONObject> items;
    private final Listener listener;

    public IptvSubscriptionAdapter(List<JSONObject> items, Listener listener) {
        this.items = new java.util.ArrayList<>(items);
        this.listener = listener;
    }

    public void updateItems(List<JSONObject> newItems) {
        this.items.clear();
        if (newItems != null) {
            this.items.addAll(newItems);
        }
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_iptv_subscription, parent, false);
        return new ViewHolder(v);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        JSONObject item = items.get(position);
        String name = item.optString("name", T.tr("اشتراك", "Subscription"));
        String type = item.optString("type", IptvStore.TYPE_XTREAM);
        String server = item.optString("server", "");
        String url = item.optString("url", "");
        String username = item.optString("username", "");

        holder.tvName.setText(name);

        if (IptvStore.TYPE_M3U.equalsIgnoreCase(type)) {
            holder.tvTypeBadge.setText(R.string.iptv_type_m3u);
            holder.tvServer.setText(url);
            holder.ivTypeIcon.setImageResource(R.drawable.ic_tv);
        } else {
            holder.tvTypeBadge.setText(R.string.iptv_type_xtream);
            String sub = server + (username.isEmpty() ? "" : " (" + username + ")");
            holder.tvServer.setText(sub);
            holder.ivTypeIcon.setImageResource(R.drawable.ic_tv);
        }

        holder.itemRoot.setOnClickListener(v -> {
            if (listener != null) listener.onOpen(item);
        });
        UiPolish.attachSpringTouch(holder.itemRoot);

        bindTelemetryBadges(holder, item, type);

        holder.itemRoot.setOnLongClickListener(v -> {
            if (listener != null) {
                listener.onLongClick(item);
                return true;
            }
            return false;
        });

        // نسخة العربي: الاشتراك مدمج ولا يُحذف ⇒ لا معنى لزر الحذف.
        holder.btnDelete.setVisibility(ArabicContent.enabled() ? View.GONE : View.VISIBLE);
        holder.btnDelete.setOnClickListener(v -> {
            if (listener != null) listener.onDelete(item);
        });
    }

    private void bindTelemetryBadges(@NonNull ViewHolder holder, @NonNull JSONObject item, String type) {
        if (holder.layoutTelemetry == null || IptvStore.TYPE_M3U.equalsIgnoreCase(type)) {
            if (holder.layoutTelemetry != null) holder.layoutTelemetry.setVisibility(View.GONE);
            return;
        }
        long expSec = item.optLong("exp_date", 0L);
        String status = item.optString("sub_status", "");
        int activeCons = item.optInt("active_cons", 0);
        int maxCons = item.optInt("max_connections", 0);
        long nowMs = System.currentTimeMillis();

        String expiryText = IptvStore.formatExpiryBadge(expSec, status, nowMs);
        String connText = IptvStore.formatConnectionsBadge(activeCons, maxCons);

        boolean hasExpiry = !expiryText.isEmpty();
        boolean hasConn = !connText.isEmpty();

        if (!hasExpiry && !hasConn) {
            holder.layoutTelemetry.setVisibility(View.GONE);
            return;
        }
        holder.layoutTelemetry.setVisibility(View.VISIBLE);

        if (holder.tvExpiryBadge != null) {
            if (hasExpiry) {
                holder.tvExpiryBadge.setVisibility(View.VISIBLE);
                holder.tvExpiryBadge.setText(expiryText);
                boolean expired = IptvStore.isSubscriptionExpired(expSec, status, nowMs);
                boolean soon = !expired && IptvStore.isSubscriptionExpiringSoon(expSec, nowMs);
                holder.tvExpiryBadge.setBackgroundResource(
                        expired ? R.drawable.bg_badge_expiry_expired
                                : (soon ? R.drawable.bg_badge_expiry_warn : R.drawable.bg_badge_expiry_ok));
                int colorRes = expired ? R.color.status_blocked_text
                        : (soon ? R.color.status_auth_text : R.color.status_ok_text);
                holder.tvExpiryBadge.setTextColor(
                        androidx.core.content.ContextCompat.getColor(holder.itemView.getContext(), colorRes));
            } else {
                holder.tvExpiryBadge.setVisibility(View.GONE);
            }
        }

        if (holder.tvConnectionsBadge != null) {
            if (hasConn) {
                holder.tvConnectionsBadge.setVisibility(View.VISIBLE);
                holder.tvConnectionsBadge.setText(connText);
            } else {
                holder.tvConnectionsBadge.setVisibility(View.GONE);
            }
        }
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class ViewHolder extends RecyclerView.ViewHolder {
        final View itemRoot;
        final ImageView ivTypeIcon;
        final TextView tvName;
        final TextView tvTypeBadge;
        final TextView tvServer;
        final View layoutTelemetry;
        final TextView tvExpiryBadge;
        final TextView tvConnectionsBadge;
        final ImageButton btnDelete;

        ViewHolder(@NonNull View itemView) {
            super(itemView);
            itemRoot = itemView.findViewById(R.id.item_root);
            ivTypeIcon = itemView.findViewById(R.id.iv_type_icon);
            tvName = itemView.findViewById(R.id.tv_name);
            tvTypeBadge = itemView.findViewById(R.id.tv_type_badge);
            tvServer = itemView.findViewById(R.id.tv_server);
            layoutTelemetry = itemView.findViewById(R.id.layout_sub_telemetry);
            tvExpiryBadge = itemView.findViewById(R.id.tv_expiry_badge);
            tvConnectionsBadge = itemView.findViewById(R.id.tv_connections_badge);
            btnDelete = itemView.findViewById(R.id.btn_delete);
            UiPolish.enableTabularNums(tvExpiryBadge, tvConnectionsBadge);
        }
    }
}
