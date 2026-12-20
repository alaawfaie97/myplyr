package com.myplyr.mobile;

import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.FragmentManager;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.button.MaterialButton;

import java.util.Locale;

/**
 * Feature 12 (Milestone 5): Stream Diagnostic & Speed Test BottomSheetDialogFragment.
 * Displays real-time progress across 4 diagnostic phases, metrics cards,
 * color-coded verdict, and actions.
 */
public class StreamDiagnosticSheet extends BottomSheetDialogFragment {

    public static final String TAG = "StreamDiagnosticSheet";
    private static final String ARG_STREAM_URL = "arg_stream_url";
    private static final String ARG_STREAM_TITLE = "arg_stream_title";

    private String streamUrl;
    private String streamTitle;
    private StreamDiagnosticEngine diagnosticEngine;
    private StreamDiagnosticEngine.StreamDiagnosticResult lastResult;

    // View references
    private TextView tvTitle;
    private TextView tvSubtitle;
    private ImageButton btnCloseHeader;
    private ProgressBar pbOverall;
    private TextView tvPhaseStatus;
    private TextView tvChipPing, tvChipHeaders, tvChipSpeed, tvChipManifest;
    private TextView tvTtfbVal, tvTtfbChip;
    private TextView tvHttpVal, tvHttpBadge;
    private TextView tvSpeedVal, tvSpeedSub;
    private TextView tvManifestVal, tvManifestBadge;
    private TextView tvServerSoftware, tvContentType;
    private LinearLayout cardVerdict;
    private ImageView ivVerdictIcon;
    private TextView tvVerdictTitle, tvVerdictRec;
    private MaterialButton btnRetest, btnCopy, btnClose;

    public static StreamDiagnosticSheet newInstance(String streamUrl, String streamTitle) {
        StreamDiagnosticSheet sheet = new StreamDiagnosticSheet();
        Bundle args = new Bundle();
        args.putString(ARG_STREAM_URL, streamUrl);
        args.putString(ARG_STREAM_TITLE, streamTitle);
        sheet.setArguments(args);
        return sheet;
    }

    public static void show(FragmentManager fm, String streamUrl, String streamTitle) {
        if (fm == null || fm.isStateSaved()) return;
        if (fm.findFragmentByTag(TAG) != null) return;
        newInstance(streamUrl, streamTitle).show(fm, TAG);
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (getArguments() != null) {
            streamUrl = getArguments().getString(ARG_STREAM_URL);
            streamTitle = getArguments().getString(ARG_STREAM_TITLE);
        }
        diagnosticEngine = new StreamDiagnosticEngine();
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        BottomSheetDialog dialog = (BottomSheetDialog) super.onCreateDialog(savedInstanceState);
        View v = LayoutInflater.from(getContext()).inflate(R.layout.dialog_stream_diagnostic, null);
        dialog.setContentView(v);

        dialog.setOnShowListener(d -> {
            BottomSheetDialog bsd = (BottomSheetDialog) d;
            View bottomSheet = bsd.findViewById(com.google.android.material.R.id.design_bottom_sheet);
            if (bottomSheet != null) {
                bottomSheet.setBackgroundColor(Color.TRANSPARENT);
                BottomSheetBehavior<View> behavior = BottomSheetBehavior.from(bottomSheet);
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

        initViews(v);
        return dialog;
    }

    private void initViews(View v) {
        tvTitle = v.findViewById(R.id.tv_diagnostic_title);
        tvSubtitle = v.findViewById(R.id.tv_diagnostic_subtitle);
        btnCloseHeader = v.findViewById(R.id.btn_diagnostic_close_header);
        pbOverall = v.findViewById(R.id.pb_diagnostic_overall);
        tvPhaseStatus = v.findViewById(R.id.tv_phase_status);

        tvChipPing = v.findViewById(R.id.tv_chip_step_ping);
        tvChipHeaders = v.findViewById(R.id.tv_chip_step_headers);
        tvChipSpeed = v.findViewById(R.id.tv_chip_step_speed);
        tvChipManifest = v.findViewById(R.id.tv_chip_step_manifest);

        tvTtfbVal = v.findViewById(R.id.tv_metric_ttfb_value);
        tvTtfbChip = v.findViewById(R.id.tv_metric_ttfb_chip);
        tvHttpVal = v.findViewById(R.id.tv_metric_http_value);
        tvHttpBadge = v.findViewById(R.id.tv_metric_http_badge);
        tvSpeedVal = v.findViewById(R.id.tv_metric_speed_value);
        tvSpeedSub = v.findViewById(R.id.tv_metric_speed_sub);
        tvManifestVal = v.findViewById(R.id.tv_metric_manifest_value);
        tvManifestBadge = v.findViewById(R.id.tv_metric_manifest_badge);

        tvServerSoftware = v.findViewById(R.id.tv_server_software);
        tvContentType = v.findViewById(R.id.tv_content_type);

        cardVerdict = v.findViewById(R.id.card_diagnostic_verdict);
        ivVerdictIcon = v.findViewById(R.id.iv_verdict_icon);
        tvVerdictTitle = v.findViewById(R.id.tv_verdict_title);
        tvVerdictRec = v.findViewById(R.id.tv_verdict_recommendation);

        btnRetest = v.findViewById(R.id.btn_diagnostic_retest);
        btnCopy = v.findViewById(R.id.btn_diagnostic_copy);
        btnClose = v.findViewById(R.id.btn_diagnostic_close);

        UiPolish.enableTabularNums(tvTtfbVal, tvHttpVal, tvSpeedVal, tvSpeedSub);
        int focusColor = UiPolish.resolveThemeColor(
                requireContext(),
                androidx.appcompat.R.attr.colorPrimary,
                ContextCompat.getColor(requireContext(), R.color.accent));
        for (View action : new View[]{btnCloseHeader, btnRetest, btnCopy, btnClose}) {
            UiPolish.attachSpringTouch(action);
            UiPolish.attachFocusRing(action, focusColor, 20f);
        }

        if (streamTitle != null && !streamTitle.isEmpty()) {
            tvSubtitle.setText(streamTitle);
        } else if (streamUrl != null) {
            tvSubtitle.setText(streamUrl);
        }

        btnCloseHeader.setOnClickListener(x -> dismiss());
        btnClose.setOnClickListener(x -> dismiss());
        btnRetest.setOnClickListener(x -> startDiagnostic());
        btnCopy.setOnClickListener(x -> copyReport());

        startDiagnostic();
    }

    private void startDiagnostic() {
        if (!isAdded()) return;

        if (streamUrl == null || streamUrl.trim().isEmpty()) {
            tvPhaseStatus.setText(R.string.stream_diagnostic_no_url);
            return;
        }

        // Reset UI
        btnRetest.setEnabled(false);
        cardVerdict.setVisibility(View.GONE);
        pbOverall.setProgress(0);
        tvPhaseStatus.setText(R.string.stream_diagnostic_phase_ping);

        tvTtfbVal.setText("—");
        tvTtfbChip.setText("");
        tvHttpVal.setText("—");
        tvHttpBadge.setText("");
        tvSpeedVal.setText("—");
        tvSpeedSub.setText("");
        tvManifestVal.setText("—");
        tvManifestBadge.setText("");
        tvServerSoftware.setText(R.string.stream_diagnostic_metric_server);
        tvContentType.setText(R.string.stream_diagnostic_metric_content_type);

        resetChips();

        diagnosticEngine.runDiagnostic(streamUrl, new StreamDiagnosticEngine.DiagnosticCallback() {
            @Override
            public void onProgress(int phase, int progressPercent, String statusMessage) {
                if (!isAdded() || getActivity() == null) return;
                requireActivity().runOnUiThread(() -> {
                    if (!isAdded()) return;
                    pbOverall.setProgress(progressPercent);
                    if (statusMessage != null) tvPhaseStatus.setText(statusMessage);
                    updatePhaseChips(phase);
                });
            }

            @Override
            public void onComplete(StreamDiagnosticEngine.StreamDiagnosticResult result) {
                if (!isAdded() || getActivity() == null) return;
                requireActivity().runOnUiThread(() -> {
                    if (!isAdded()) return;
                    lastResult = result;
                    pbOverall.setProgress(100);
                    tvPhaseStatus.setText(R.string.stream_diagnostic_phase_done);
                    btnRetest.setEnabled(true);

                    // 1. Latency TTFB
                    if (result.ttfbMs >= 0) {
                        tvTtfbVal.setText(String.format(Locale.US, "%d ms", result.ttfbMs));
                        if (result.ttfbMs < 150) {
                            tvTtfbChip.setText("Ultra Fast (<150ms)");
                            tvTtfbChip.setTextColor(ContextCompat.getColor(requireContext(), R.color.status_ok_text));
                        } else if (result.ttfbMs < 400) {
                            tvTtfbChip.setText("Normal (<400ms)");
                            tvTtfbChip.setTextColor(ContextCompat.getColor(requireContext(), R.color.status_auth_text));
                        } else {
                            tvTtfbChip.setText("Slow (>400ms)");
                            tvTtfbChip.setTextColor(ContextCompat.getColor(requireContext(), R.color.status_blocked_text));
                        }
                    }

                    // 2. HTTP Status
                    if (result.httpStatusCode > 0) {
                        tvHttpVal.setText(String.valueOf(result.httpStatusCode));
                        if (result.httpStatusCode >= 200 && result.httpStatusCode < 300) {
                            tvHttpBadge.setText("OK");
                            tvHttpBadge.setTextColor(ContextCompat.getColor(requireContext(), R.color.status_ok_text));
                        } else if (result.httpStatusCode == 401 || result.httpStatusCode == 403) {
                            tvHttpBadge.setText("Auth Error");
                            tvHttpBadge.setTextColor(ContextCompat.getColor(requireContext(), R.color.status_blocked_text));
                        } else if (result.httpStatusCode == 404) {
                            tvHttpBadge.setText("Not Found (404)");
                            tvHttpBadge.setTextColor(ContextCompat.getColor(requireContext(), R.color.status_blocked_text));
                        } else {
                            tvHttpBadge.setText("Error " + result.httpStatusCode);
                            tvHttpBadge.setTextColor(ContextCompat.getColor(requireContext(), R.color.status_blocked_text));
                        }
                    }

                    // Headers
                    if (result.responseHeaders != null) {
                        String srv = result.getHeader("Server");
                        if (srv != null) {
                            tvServerSoftware.setText("Server: " + srv);
                        }
                        String ct = result.getHeader("Content-Type");
                        if (ct != null) {
                            tvContentType.setText(ct);
                        }
                    }

                    // 3. Speed Throughput
                    tvSpeedVal.setText(String.format(Locale.US, "%.1f Mbps", result.throughputMbps));
                    double mbSec = result.throughputMbps / 8.0;
                    tvSpeedSub.setText(String.format(Locale.US, "%.2f MB/s", mbSec));

                    // 4. Manifest Health
                    if (result.isHlsValid) {
                        if (StreamDiagnosticEngine.isDirectMedia(result.streamUrl)) {
                            tvManifestVal.setText(R.string.stream_diagnostic_manifest_valid);
                            tvManifestBadge.setText("Direct Media ✓");
                        } else {
                            tvManifestVal.setText(R.string.stream_diagnostic_manifest_valid);
                            tvManifestBadge.setText("Valid HLS ✓");
                        }
                        tvManifestBadge.setTextColor(ContextCompat.getColor(requireContext(), R.color.status_ok_text));
                    } else {
                        tvManifestVal.setText(R.string.stream_diagnostic_manifest_invalid);
                        tvManifestBadge.setText("Corrupted ✖");
                        tvManifestBadge.setTextColor(ContextCompat.getColor(requireContext(), R.color.status_blocked_text));
                    }

                    // 5. Verdict Card
                    renderVerdictCard(result);
                });
            }
        });
    }

    private void renderVerdictCard(StreamDiagnosticEngine.StreamDiagnosticResult r) {
        if (!isAdded()) return;
        int slidePx = Math.round(10f * getResources().getDisplayMetrics().density);
        UiPolish.animateVisibility(cardVerdict, true, slidePx);
        tvVerdictRec.setText(r.recommendation);

        if (r.isSuccess) {
            if (r.throughputMbps >= 20.0) {
                cardVerdict.setBackgroundResource(R.drawable.bg_status_ok);
                ivVerdictIcon.setImageResource(R.drawable.ic_check);
                ivVerdictIcon.setColorFilter(ContextCompat.getColor(requireContext(), R.color.status_ok_text));
                tvVerdictTitle.setText(R.string.stream_diagnostic_verdict_4k);
                tvVerdictTitle.setTextColor(ContextCompat.getColor(requireContext(), R.color.status_ok_text));
            } else if (r.throughputMbps >= 8.0) {
                cardVerdict.setBackgroundResource(R.drawable.bg_status_ok);
                ivVerdictIcon.setImageResource(R.drawable.ic_check);
                ivVerdictIcon.setColorFilter(ContextCompat.getColor(requireContext(), R.color.status_ok_text));
                tvVerdictTitle.setText(R.string.stream_diagnostic_verdict_1080p);
                tvVerdictTitle.setTextColor(ContextCompat.getColor(requireContext(), R.color.status_ok_text));
            } else {
                cardVerdict.setBackgroundResource(R.drawable.bg_status_auth);
                ivVerdictIcon.setImageResource(R.drawable.ic_stats);
                ivVerdictIcon.setColorFilter(ContextCompat.getColor(requireContext(), R.color.status_auth_text));
                tvVerdictTitle.setText(R.string.stream_diagnostic_verdict_720p);
                tvVerdictTitle.setTextColor(ContextCompat.getColor(requireContext(), R.color.status_auth_text));
            }
        } else {
            cardVerdict.setBackgroundResource(R.drawable.bg_status_blocked);
            ivVerdictIcon.setImageResource(R.drawable.ic_close);
            ivVerdictIcon.setColorFilter(ContextCompat.getColor(requireContext(), R.color.status_blocked_text));
            if (r.httpStatusCode == 401 || r.httpStatusCode == 403) {
                tvVerdictTitle.setText(R.string.stream_diagnostic_verdict_auth);
            } else if (r.httpStatusCode == 404) {
                tvVerdictTitle.setText(R.string.stream_diagnostic_verdict_not_found);
            } else if (!r.isHlsValid) {
                tvVerdictTitle.setText(R.string.stream_diagnostic_verdict_corrupt);
            } else {
                tvVerdictTitle.setText(R.string.stream_diagnostic_verdict_poor);
            }
            tvVerdictTitle.setTextColor(ContextCompat.getColor(requireContext(), R.color.status_blocked_text));
        }
    }

    private void resetChips() {
        if (!isAdded()) return;
        int dim = ContextCompat.getColor(requireContext(), R.color.dim);
        for (TextView chip : new TextView[]{tvChipPing, tvChipHeaders, tvChipSpeed, tvChipManifest}) {
            if (chip == null) continue;
            chip.setTextColor(dim);
            chip.setTypeface(Typeface.DEFAULT);
            chip.setBackgroundTintList(null);
        }
    }

    private void updatePhaseChips(int phase) {
        if (!isAdded()) return;
        Context ctx = requireContext();
        int active = UiPolish.resolveThemeColor(
                ctx, androidx.appcompat.R.attr.colorPrimary, ContextCompat.getColor(ctx, R.color.accent));
        int done = ContextCompat.getColor(ctx, R.color.status_ok_text);
        int dim = ContextCompat.getColor(ctx, R.color.dim);
        ColorStateList activeTint = ContextCompat.getColorStateList(ctx, R.color.glass_primary_soft);
        TextView[] chips = {tvChipPing, tvChipHeaders, tvChipSpeed, tvChipManifest};
        for (int i = 0; i < chips.length; i++) {
            TextView chip = chips[i];
            if (chip == null) continue;
            int step = i + 1;
            if (phase == step) {
                chip.setTextColor(active);
                chip.setTypeface(Typeface.DEFAULT_BOLD);
                chip.setBackgroundTintList(activeTint);
            } else if (phase > step) {
                chip.setTextColor(done);
                chip.setTypeface(Typeface.DEFAULT);
                chip.setBackgroundTintList(null);
            } else {
                chip.setTextColor(dim);
                chip.setTypeface(Typeface.DEFAULT);
                chip.setBackgroundTintList(null);
            }
        }
    }

    private void copyReport() {
        if (!isAdded() || lastResult == null) return;
        StringBuilder sb = new StringBuilder();
        sb.append(getString(R.string.stream_diagnostic_report_header)).append("\n");
        sb.append("URL: ").append(lastResult.streamUrl).append("\n");
        sb.append("Ping (TTFB): ").append(lastResult.ttfbMs).append(" ms\n");
        sb.append("HTTP Status: ").append(lastResult.httpStatusCode).append("\n");
        sb.append("Throughput: ").append(String.format(Locale.US, "%.2f Mbps", lastResult.throughputMbps)).append("\n");
        sb.append("Manifest Valid: ").append(lastResult.isHlsValid).append("\n");
        sb.append("Recommendation: ").append(lastResult.recommendation).append("\n");
        if (lastResult.responseHeaders != null && !lastResult.responseHeaders.isEmpty()) {
            sb.append("Headers: ").append(lastResult.responseHeaders.toString()).append("\n");
        }

        ClipboardManager cm = (ClipboardManager) requireContext().getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("stream_diagnostic", sb.toString()));
            Toast.makeText(requireContext(), R.string.stream_diagnostic_copied, Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        if (diagnosticEngine != null) {
            diagnosticEngine.cancel();
        }
    }
}
