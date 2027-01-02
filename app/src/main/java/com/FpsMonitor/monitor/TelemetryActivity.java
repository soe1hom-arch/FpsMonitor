package com.FpsMonitor;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Live, category-focused telemetry detail screen. */
public class TelemetryActivity extends Activity {
    public static final String EXTRA_CATEGORY = "telemetry_category";
    private static final int BG = Color.rgb(8, 15, 27);
    private static final int SURFACE = Color.rgb(17, 28, 44);
    private static final int SURFACE_2 = Color.rgb(22, 36, 54);
    private static final int MINT = Color.rgb(102, 232, 194);
    private static final int WHITE = Color.rgb(238, 245, 250);
    private static final int MUTED = Color.rgb(151, 169, 188);

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private String category = "fps";
    private boolean active;
    private boolean requestPending;
    private LinearLayout detailRows;
    private TextView headlineValue;
    private TextView sourceStatus;

    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            if (!active || isFinishing()) return;
            if (!requestPending) {
                requestPending = true;
                String mode = getSharedPreferences("fpsmonitor", MODE_PRIVATE)
                        .getString("access_mode", TelemetryProvider.MODE_NORMAL);
                worker.execute(() -> {
                    RootShell.Result result = TelemetryProvider.collect(TelemetryActivity.this, mode);
                    runOnUiThread(() -> {
                        requestPending = false;
                        if (active && !isFinishing()) renderTelemetry(result);
                    });
                });
            }
            handler.postDelayed(this, 2500);
        }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        category = getIntent().getStringExtra(EXTRA_CATEGORY);
        if (category == null) category = "fps";
        buildUi();
    }

    @Override protected void onResume() {
        super.onResume();
        active = true;
        handler.removeCallbacks(ticker);
        handler.post(ticker);
    }

    @Override protected void onPause() {
        active = false;
        handler.removeCallbacks(ticker);
        super.onPause();
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG);
        scroll.setFillViewport(true);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(20), dp(22), dp(20), dp(30));
        scroll.addView(page);
        setContentView(scroll);

        page.addView(label(titleFor(category), 24, WHITE, true));
        page.addView(label(descriptionFor(category), 12, MUTED, false));
        space(page, 18);
        LinearLayout summary = card();
        summary.addView(label("CURRENT READING", 9, MINT, true));
        headlineValue = label("—", 34, WHITE, true);
        headlineValue.setPadding(0, dp(5), 0, dp(3));
        summary.addView(headlineValue);
        sourceStatus = label("Waiting for telemetry…", 10, MUTED, false);
        summary.addView(sourceStatus);
        page.addView(summary);
        space(page, 17);
        page.addView(label("DETAILS", 10, MINT, true));
        space(page, 8);
        detailRows = card();
        page.addView(detailRows);
        space(page, 18);
        TextView back = button("BACK TO DASHBOARD", SURFACE_2, WHITE);
        page.addView(back);
        back.setOnClickListener(v -> finish());
    }

    private void renderTelemetry(RootShell.Result result) {
        if (result == null || !result.ok()) {
            headlineValue.setText("N/A");
            sourceStatus.setText(result == null ? "No telemetry response" : shortText(result.diagnostic()));
            sourceStatus.setTextColor(0xFFFFC979);
            return;
        }
        try {
            JSONObject root = new JSONObject(result.output);
            JSONObject fps = root.optJSONObject("fps");
            JSONObject cpu = root.optJSONObject("cpu");
            JSONObject gpu = root.optJSONObject("gpu");
            JSONObject memory = root.optJSONObject("memory");
            JSONObject battery = root.optJSONObject("battery");
            JSONObject display = root.optJSONObject("display");
            JSONArray thermal = root.optJSONArray("thermal");
            detailRows.removeAllViews();

            switch (category) {
                case "cpu": renderCpu(cpu); break;
                case "gpu": renderGpu(gpu); break;
                case "thermal": renderThermal(thermal); break;
                case "battery": renderBattery(battery); break;
                case "memory": renderMemory(memory); break;
                default: renderFps(fps, display); break;
            }
            sourceStatus.setText(TelemetryProvider.modeLabel(getSharedPreferences("fpsmonitor", MODE_PRIVATE)
                    .getString("access_mode", TelemetryProvider.MODE_NORMAL)) + " • LIVE UPDATE");
            sourceStatus.setTextColor(MINT);
        } catch (Exception error) {
            headlineValue.setText("N/A");
            sourceStatus.setText("Unable to parse telemetry: " + error.getMessage());
            sourceStatus.setTextColor(0xFFFF9A9A);
        }
    }

    private void renderFps(JSONObject fps, JSONObject display) {
        Object value = fps == null ? null : fps.opt("value");
        headlineValue.setText(value == null || value == JSONObject.NULL ? "N/A"
                : String.format(Locale.US, "%.1f FPS", asDouble(value)));
        addRow("Game FPS", valueText(value, "N/A"));
        addRow("Frame time", valueText(fps == null ? null : fps.opt("frame_time_ms"), "N/A") + " ms");
        addRow("Foreground package", valueText(fps == null ? null : fps.opt("package"), "Unavailable"));
        addRow("Measurement source", valueText(fps == null ? null : fps.opt("source"), "Unavailable"));
        addRow("FPS note", valueText(fps == null ? null : fps.opt("note"), "No frame data"));
        addRow("Screen refresh rate", valueText(display == null ? null : display.opt("refresh_rate_hz"), "N/A") + " Hz");
        addRow("Display measured FPS", valueText(display == null ? null : display.opt("measured_fps"), "N/A"));
        addRow("Display FPS source", valueText(display == null ? null : display.opt("measured_fps_source"), "Unavailable"));
    }

    private void renderCpu(JSONObject cpu) {
        Object usage = cpu == null ? null : cpu.opt("usage_percent");
        headlineValue.setText(valueText(usage, "N/A") + "%");
        addRow("Total CPU load", valueText(usage, "N/A") + "%");
        addRow("Current frequency", formatCpu(cpu == null ? null : cpu.opt("frequency_khz")));
        JSONArray cores = cpu == null ? null : cpu.optJSONArray("cores");
        if (cores == null || cores.length() == 0) addRow("Per-core data", "Not available in this access mode");
        else {
            for (int i = 0; i < cores.length(); i++) {
                JSONObject core = cores.optJSONObject(i);
                if (core == null) continue;
                String id = core.optString("id", "CPU" + i);
                String line = valueText(core.opt("usage_percent"), "N/A") + "%  •  "
                        + formatCpu(core.opt("frequency_khz")) + "  •  "
                        + valueText(core.opt("governor"), "N/A")
                        + ("0".equals(valueText(core.opt("online"), "1")) ? "  •  Offline" : "");
                addRow(id.toUpperCase(Locale.ROOT), line);
            }
        }
    }

    private void renderGpu(JSONObject gpu) {
        Object utilization = gpu == null ? null : gpu.opt("utilization");
        headlineValue.setText(valueText(utilization, "N/A") + (isAvailable(utilization) ? "%" : ""));
        addRow("GPU vendor", valueText(gpu == null ? null : gpu.opt("vendor"), "Unknown"));
        addRow("GPU utilization", valueText(utilization, "N/A"));
        addRow("Utilization source", valueText(gpu == null ? null : gpu.opt("utilization_source"), "Unavailable"));
        addRow("Current GPU clock", formatGpu(gpu == null ? null : gpu.opt("frequency")));
        addRow("Maximum GPU clock", formatGpu(gpu == null ? null : gpu.opt("max_frequency")));
    }

    private void renderThermal(JSONArray thermal) {
        if (thermal == null || thermal.length() == 0) {
            headlineValue.setText("N/A");
            addRow("Thermal sensors", "No readable thermal zones found");
            return;
        }
        double hottest = -1000;
        String hottestLabel = "";
        for (int i = 0; i < thermal.length(); i++) {
            JSONObject sensor = thermal.optJSONObject(i);
            if (sensor == null) continue;
            String name = valueText(sensor.opt("name"), "Thermal zone " + i);
            String temp = valueText(sensor.opt("temp_c"), "N/A");
            if (isAvailable(sensor.opt("temp_c"))) {
                double current = asDouble(sensor.opt("temp_c"));
                if (current > hottest) { hottest = current; hottestLabel = name; }
            }
            addRow(name, "N/A".equals(temp) ? "Raw: " + valueText(sensor.opt("raw"), "N/A")
                    : temp + " °C  •  raw " + valueText(sensor.opt("raw"), "N/A"));
        }
        headlineValue.setText(hottest > -1000 ? String.format(Locale.US, "%.1f °C", hottest) : "N/A");
        if (!hottestLabel.isEmpty()) addRow("Highest reported sensor", hottestLabel);
    }

    private void renderBattery(JSONObject battery) {
        Object level = battery == null ? null : battery.opt("level");
        headlineValue.setText(valueText(level, "N/A") + (isAvailable(level) ? "%" : ""));
        addRow("Battery level", valueText(level, "N/A") + "%");
        addRow("Battery temperature (raw)", valueText(battery == null ? null : battery.opt("temperature_raw"), "N/A"));
        addRow("Temperature unit", "Android battery temperature is normally reported in tenths of °C when supplied by the device.");
    }

    private void renderMemory(JSONObject memory) {
        Object used = memory == null ? null : memory.opt("used_mb");
        Object total = memory == null ? null : memory.opt("total_mb");
        headlineValue.setText(valueText(used, "N/A") + " MB");
        addRow("Used memory", valueText(used, "N/A") + " MB");
        addRow("Total memory", valueText(total, "N/A") + " MB");
        addRow("Available memory", valueText(memory == null ? null : memory.opt("available_mb"), "N/A") + " MB");
    }

    private void addRow(String label, String value) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(0, dp(8), 0, dp(8));
        row.addView(label(label, 10, MUTED, true));
        TextView val = label(value, 13, WHITE, false);
        val.setPadding(0, dp(3), 0, 0);
        row.addView(val);
        detailRows.addView(row);
        View divider = new View(this);
        divider.setBackgroundColor(0x223F6680);
        detailRows.addView(divider, new LinearLayout.LayoutParams(-1, dp(1)));
    }

    private String titleFor(String id) {
        switch (id) {
            case "cpu": return "CPU MONITOR";
            case "gpu": return "GPU MONITOR";
            case "thermal": return "THERMAL MONITOR";
            case "battery": return "BATTERY MONITOR";
            case "memory": return "MEMORY MONITOR";
            default: return "FPS MONITOR";
        }
    }

    private String descriptionFor(String id) {
        switch (id) {
            case "cpu": return "Processor load, per-core frequency, and governor";
            case "gpu": return "Graphics processor load and supported clock sources";
            case "thermal": return "Available device temperature sensors";
            case "battery": return "Battery level and temperature information";
            case "memory": return "System memory usage and availability";
            default: return "Game frame presentation data and display timing";
        }
    }

    private String formatCpu(Object value) {
        if (!isAvailable(value)) return "N/A";
        try {
            double mhz = asDouble(value) / 1000.0;
            return String.format(Locale.US, mhz >= 1000 ? "%.2f GHz" : "%.0f MHz", mhz >= 1000 ? mhz / 1000.0 : mhz);
        } catch (Exception e) { return "N/A"; }
    }

    private String formatGpu(Object value) {
        if (!isAvailable(value)) return "N/A";
        try {
            double number = asDouble(value);
            double mhz = number >= 1000000 ? number / 1000000.0 : number >= 1000 ? number / 1000.0 : number;
            return String.format(Locale.US, mhz >= 1000 ? "%.2f GHz" : "%.0f MHz", mhz >= 1000 ? mhz / 1000.0 : mhz);
        } catch (Exception e) { return "N/A"; }
    }

    private boolean isAvailable(Object value) {
        return value != null && value != JSONObject.NULL && !"N/A".equalsIgnoreCase(String.valueOf(value));
    }
    private double asDouble(Object value) { try { return Double.parseDouble(String.valueOf(value)); } catch (Exception e) { return 0; } }
    private String valueText(Object value, String fallback) { return isAvailable(value) ? String.valueOf(value) : fallback; }
    private String shortText(String value) { return value == null ? "No telemetry" : value.length() > 120 ? value.substring(0, 117) + "..." : value; }

    private LinearLayout card() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(14), dp(16), dp(14));
        GradientDrawable background = new GradientDrawable();
        background.setColor(SURFACE);
        background.setCornerRadius(dp(18));
        background.setStroke(dp(1), 0x3345CDAF);
        box.setBackground(background);
        return box;
    }

    private TextView button(String text, int color, int foreground) {
        TextView view = label(text, 11, foreground, true);
        view.setGravity(android.view.Gravity.CENTER);
        view.setPadding(dp(12), dp(15), dp(12), dp(15));
        GradientDrawable background = new GradientDrawable();
        background.setColor(color);
        background.setCornerRadius(dp(14));
        view.setBackground(background);
        return view;
    }

    private TextView label(String text, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setTypeface(Typeface.create("sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
        return view;
    }

    private void space(LinearLayout parent, int height) {
        View view = new View(this);
        parent.addView(view, new LinearLayout.LayoutParams(1, dp(height)));
    }
    private int dp(float value) { return (int) (value * getResources().getDisplayMetrics().density + 0.5f); }

    @Override protected void onDestroy() {
        active = false;
        handler.removeCallbacksAndMessages(null);
        worker.shutdownNow();
        super.onDestroy();
    }
}
