package com.FpsMonitor;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/** User-controlled floating performance HUD. */
public class OverlayService extends Service {

    public static final String ACTION_STOP = "com.FpsMonitor.action.STOP_OVERLAY";
    public static final String ACTION_REFRESH_SETTINGS = "com.FpsMonitor.action.REFRESH_SETTINGS";
    private static final String TAG = "FpsMonitor";
    private static final int NOTIFICATION_ID = 7301;
    private static final String CHANNEL_ID = "FpsMonitor_overlay";

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final AtomicBoolean pollInFlight = new AtomicBoolean(false);
    private volatile boolean destroyed;

    private WindowManager windowManager;
    private WindowManager.LayoutParams params;
    private LinearLayout panel;
    private LinearLayout content;
    private ScrollView contentScroll;
    private LinearLayout fpsHero;
    private TextView fpsValue, fpsMeta, status;
    private boolean compact;

    private final Map<String, TextView> values = new HashMap<>();
    private final Map<String, View> cells = new HashMap<>();

    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            if (destroyed || panel == null || worker.isShutdown()) return;
            if (!pollInFlight.compareAndSet(false, true)) {
                main.postDelayed(this, 700);
                return;
            }
            try {
                worker.execute(() -> {
                    RootShell.Result result;
                    try {
                        String mode = getSharedPreferences("fpsmonitor", MODE_PRIVATE)
                                .getString("access_mode", TelemetryProvider.MODE_NORMAL);
                        result = TelemetryProvider.collect(OverlayService.this, mode);
                    } catch (Throwable error) {
                        Log.e(TAG, "Telemetry worker failed", error);
                        result = new RootShell.Result(1, "Worker error: " + error.getClass().getSimpleName()
                                + (error.getMessage() == null ? "" : ": " + error.getMessage()));
                    }
                    RootShell.Result finalResult = result;
                    main.post(() -> {
                        pollInFlight.set(false);
                        if (destroyed || panel == null) return;
                        applyTelemetry(finalResult);
                        main.postDelayed(ticker, 1500);
                    });
                });
            } catch (Throwable error) {
                pollInFlight.set(false);
                Log.e(TAG, "Unable to schedule telemetry", error);
                if (!destroyed) main.postDelayed(this, 1500);
            }
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        destroyed = false;
        TelemetryProvider.resetFrameStatsSession();
        try {
            createNotificationChannel();
            startAsForeground();
        } catch (Exception error) {
            Log.e(TAG, "Foreground service startup failed", error);
            Toast.makeText(this, "FpsMonitor could not start: " + error.getMessage(), Toast.LENGTH_LONG).show();
            stopSelf();
            return;
        }

        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        try {
            createOverlay();
            main.post(ticker);
        } catch (Exception error) {
            Log.e(TAG, "Overlay initialization failed", error);
            Toast.makeText(this, "Floating HUD could not start: " + error.getMessage(), Toast.LENGTH_LONG).show();
            stopSelf();
        }
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (intent != null && ACTION_REFRESH_SETTINGS.equals(intent.getAction())) applyHudPreferences();
        return START_STICKY;
    }

    private void startAsForeground() {
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent openPi = PendingIntent.getActivity(this, 1, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Intent stop = new Intent(this, OverlayService.class).setAction(ACTION_STOP);
        PendingIntent stopPi = PendingIntent.getService(this, 2, stop,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification notification = new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_menu_info_details)
                .setContentTitle("FpsMonitor is active")
                .setContentText("Floating performance HUD is running")
                .setContentIntent(openPi)
                .setOngoing(true)
                .setCategory(Notification.CATEGORY_SERVICE)
                .addAction(new Notification.Action.Builder(android.R.drawable.ic_media_pause, "Stop HUD", stopPi).build())
                .build();

        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                "FpsMonitor Floating HUD", NotificationManager.IMPORTANCE_LOW);
        channel.setDescription("Persistent notification while the floating performance HUD is active");
        channel.setShowBadge(false);
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager != null) manager.createNotificationChannel(channel);
    }

    private void createOverlay() {
        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(11), dp(9), dp(11), dp(9));
        GradientDrawable glass = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xF2182A3B, 0xF20B1422});
        glass.setCornerRadius(dp(19));
        glass.setStroke(dp(1), 0xAA62DDBD);
        panel.setBackground(glass);
        panel.setElevation(dp(12));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView brand = label("FpsMonitor", 10, 0xFF6CE7C3, true);
        brand.setLetterSpacing(0.12f);
        header.addView(brand, new LinearLayout.LayoutParams(0, dp(28), 1));
        TextView minimize = action("−");
        minimize.setOnClickListener(v -> toggleCompact());
        header.addView(minimize, new LinearLayout.LayoutParams(dp(27), dp(27)));
        TextView close = action("×");
        close.setOnClickListener(v -> stopSelf());
        LinearLayout.LayoutParams closeLp = new LinearLayout.LayoutParams(dp(27), dp(27));
        closeLp.leftMargin = dp(5);
        header.addView(close, closeLp);
        installDragGesture(header);
        panel.addView(header);

        fpsHero = new LinearLayout(this);
        fpsHero.setOrientation(LinearLayout.VERTICAL);
        fpsHero.setPadding(dp(2), dp(8), dp(2), dp(7));
        fpsValue = label("--", 29, Color.WHITE, true);
        fpsValue.setGravity(Gravity.CENTER);
        fpsHero.addView(fpsValue);
        TextView fpsLabel = label("GAME FPS", 9, 0xFF6CE7C3, true);
        fpsLabel.setGravity(Gravity.CENTER);
        fpsHero.addView(fpsLabel);
        fpsMeta = label("Waiting for frame data…", 8, 0xFF9DB2C8, false);
        fpsMeta.setGravity(Gravity.CENTER);
        fpsHero.addView(fpsMeta);
        fpsHero.setTag("hud_fps");
        panel.addView(fpsHero);

        contentScroll = new ScrollView(this);
        contentScroll.setFillViewport(false);
        contentScroll.setVerticalScrollBarEnabled(false);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        addMetricRow("hud_cpu", "CPU", "hud_gpu", "GPU");
        addMetricRow("hud_ram", "RAM", "hud_battery", "BATTERY");
        addMetricRow("hud_thermal", "THERMAL", "hud_hz", "SCREEN Hz");
        addMetricRow("hud_cpu_freq", "CPU FREQ", "hud_gpu_freq", "GPU CLOCK");
        addMetricRow("hud_gpu_vendor", "GPU TYPE", "hud_display_fps", "DISPLAY FPS");
        addMetricRow("hud_cores", "CPU CORES", "hud_refresh_note", "FRAME TIME");
        contentScroll.addView(content);
        panel.addView(contentScroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        status = label("CONNECTING TO TELEMETRY PROVIDER", 8, 0xFF9DB2C8, false);
        status.setGravity(Gravity.CENTER);
        status.setPadding(0, dp(6), 0, dp(4));
        panel.addView(status);

        TextView resize = label("↘  DRAG TO RESIZE", 8, 0xFF9DB2C8, true);
        resize.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        resize.setPadding(0, dp(6), dp(2), dp(2));
        panel.addView(resize);
        installResizeGesture(resize);

        android.content.SharedPreferences prefs = getSharedPreferences("fpsmonitor", MODE_PRIVATE);
        int width = clamp(prefs.getInt("hud_width", 252), 160, 480);
        int height = clamp(prefs.getInt("hud_height", 390), 180, 680);
        params = new WindowManager.LayoutParams(dp(width), dp(height),
                Build.VERSION.SDK_INT >= 26 ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                        : WindowManager.LayoutParams.TYPE_PHONE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.LEFT;
        params.x = Math.max(0, dp(prefs.getInt("hud_x", 14)));
        params.y = Math.max(0, dp(prefs.getInt("hud_y", 130)));
        clampWindowPosition();
        windowManager.addView(panel, params);
        applyHudPreferences();
    }

    private void addMetricRow(String keyA, String titleA, String keyB, String titleB) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(-1, -2);
        rowLp.topMargin = dp(4);
        LinearLayout cellA = metric(keyA, titleA);
        LinearLayout cellB = metric(keyB, titleB);
        LinearLayout.LayoutParams a = new LinearLayout.LayoutParams(0, -2, 1);
        a.rightMargin = dp(3);
        LinearLayout.LayoutParams b = new LinearLayout.LayoutParams(0, -2, 1);
        b.leftMargin = dp(3);
        row.addView(cellA, a);
        row.addView(cellB, b);
        content.addView(row, rowLp);
        row.setTag("hud_row");
    }

    private LinearLayout metric(String key, String title) {
        LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setPadding(dp(8), dp(7), dp(6), dp(7));
        GradientDrawable background = new GradientDrawable();
        background.setColor(0x5524374D);
        background.setCornerRadius(dp(10));
        cell.setBackground(background);
        TextView name = label(title, 8, 0xFF9DB2C8, true);
        cell.addView(name);
        TextView value = label("—", 12, Color.WHITE, true);
        value.setMaxLines(2);
        cell.addView(value);
        cell.setTag(key);
        cells.put(key, cell);
        values.put(key, value);
        return cell;
    }

    private void installDragGesture(View dragHandle) {
        dragHandle.setOnTouchListener(new View.OnTouchListener() {
            private int startX, startY;
            private float downX, downY;
            private boolean moved;
            @Override public boolean onTouch(View view, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        startX = params.x; startY = params.y;
                        downX = event.getRawX(); downY = event.getRawY(); moved = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        int dx = Math.round(event.getRawX() - downX);
                        int dy = Math.round(event.getRawY() - downY);
                        moved |= Math.abs(dx) > dp(3) || Math.abs(dy) > dp(3);
                        params.x = startX + dx; params.y = startY + dy;
                        clampWindowPosition();
                        updateWindow();
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        savePosition();
                        return true;
                }
                return false;
            }
        });
    }

    private void installResizeGesture(View resizeHandle) {
        resizeHandle.setOnTouchListener(new View.OnTouchListener() {
            private float downX, downY;
            private int startWidth, startHeight;
            @Override public boolean onTouch(View view, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = event.getRawX(); downY = event.getRawY();
                        startWidth = params.width; startHeight = params.height;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        int maxWidth = Math.max(dp(160), screenWidthPx() - params.x - dp(8));
                        int maxHeight = Math.max(dp(180), screenHeightPx() - params.y - dp(8));
                        params.width = clamp(startWidth + Math.round(event.getRawX() - downX), dp(160), Math.min(dp(480), maxWidth));
                        params.height = clamp(startHeight + Math.round(event.getRawY() - downY), dp(180), Math.min(dp(680), maxHeight));
                        updateWindow();
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        saveSize();
                        return true;
                }
                return false;
            }
        });
    }

    private void applyHudPreferences() {
        if (panel == null || params == null) return;
        android.content.SharedPreferences prefs = getSharedPreferences("fpsmonitor", MODE_PRIVATE);
        if (!compact) {
            params.width = dp(clamp(prefs.getInt("hud_width", 252), 160, 480));
            params.height = dp(clamp(prefs.getInt("hud_height", 390), 180, 680));
        } else {
            params.width = dp(164);
            params.height = dp(58);
        }
        for (Map.Entry<String, View> entry : cells.entrySet()) {
            boolean visible = prefs.getBoolean(entry.getKey(), defaultMetricVisible(entry.getKey()));
            entry.getValue().setVisibility(visible ? View.VISIBLE : View.GONE);
        }
        for (int i = 0; i < content.getChildCount(); i++) {
            View child = content.getChildAt(i);
            if (!(child instanceof LinearLayout)) continue;
            LinearLayout row = (LinearLayout) child;
            boolean any = false;
            for (int j = 0; j < row.getChildCount(); j++) {
                if (row.getChildAt(j).getVisibility() == View.VISIBLE) any = true;
            }
            row.setVisibility(any ? View.VISIBLE : View.GONE);
        }
        fpsHero.setVisibility(prefs.getBoolean("hud_fps", true) ? View.VISIBLE : View.GONE);
        contentScroll.setVisibility(compact ? View.GONE : View.VISIBLE);
        status.setVisibility(!compact && prefs.getBoolean("hud_status", false) ? View.VISIBLE : View.GONE);
        int opacity = clamp(prefs.getInt("hud_opacity", 100), 65, 100);
        panel.setAlpha(opacity / 100f);
        if (compact) {
            fpsHero.setVisibility(prefs.getBoolean("hud_fps", true) ? View.VISIBLE : View.GONE);
            if (!prefs.getBoolean("hud_fps", true)) fpsValue.setText("FpsMonitor");
        }
        clampWindowPosition();
        updateWindow();
    }

    private boolean defaultMetricVisible(String key) {
        return "hud_cpu".equals(key) || "hud_gpu".equals(key) || "hud_ram".equals(key)
                || "hud_battery".equals(key) || "hud_hz".equals(key);
    }

    private void toggleCompact() {
        compact = !compact;
        applyHudPreferences();
    }

    private void applyTelemetry(RootShell.Result result) {
        if (panel == null || destroyed) return;
        if (result == null || !result.ok()) {
            fpsValue.setText("N/A");
            fpsMeta.setText(shortText(result == null ? "No telemetry response" : result.diagnostic()));
            status.setText("CHECK ACCESS MODE / PERMISSION");
            status.setTextColor(0xFFFFC979);
            return;
        }
        try {
            String raw = result.output == null ? "" : result.output.trim();
            if (raw.isEmpty()) throw new IllegalArgumentException("Telemetry output is empty");
            JSONObject root = new JSONObject(raw);
            JSONObject fps = root.optJSONObject("fps");
            JSONObject cpu = root.optJSONObject("cpu");
            JSONObject gpu = root.optJSONObject("gpu");
            JSONObject memory = root.optJSONObject("memory");
            JSONObject battery = root.optJSONObject("battery");
            JSONObject display = root.optJSONObject("display");
            JSONArray thermal = root.optJSONArray("thermal");

            if (fps != null && !fps.isNull("value")) {
                double value = fps.optDouble("value", -1);
                fpsValue.setText(value > 0 ? String.format(Locale.US, "%.1f", value) : "N/A");
                fpsMeta.setText(shortText(fps.optString("note", "SurfaceFlinger frame data")
                        + " • " + fps.optString("source", "unknown")));
            } else {
                fpsValue.setText("N/A");
                fpsMeta.setText(shortText(fps == null ? "Game frame data unavailable"
                        : fps.optString("note", "Game frame data unavailable")));
            }

            setValue("hud_cpu", suffix(cpu == null ? null : cpu.opt("usage_percent"), "%"));
            setValue("hud_gpu", percent(gpu == null ? null : gpu.opt("utilization")));
            String used = safe(memory == null ? null : memory.opt("used_mb"), "—");
            String total = safe(memory == null ? null : memory.opt("total_mb"), "—");
            setValue("hud_ram", "—".equals(used) ? "—" : used + "/" + total + " MB");
            setValue("hud_battery", suffix(battery == null ? null : battery.opt("level"), "%"));
            setValue("hud_hz", suffix(display == null ? null : display.opt("refresh_rate_hz"), " Hz"));
            setValue("hud_cpu_freq", formatCpuFrequency(cpu == null ? null : cpu.opt("frequency_khz")));
            setValue("hud_gpu_freq", formatGpuFrequency(gpu == null ? null : gpu.opt("frequency")));
            setValue("hud_gpu_vendor", safe(gpu == null ? null : gpu.opt("vendor"), "—"));
            setValue("hud_display_fps", formatFps(display == null ? null : display.opt("measured_fps")));
            setValue("hud_cores", formatCoreUsage(cpu == null ? null : cpu.optJSONArray("cores")));
            setValue("hud_refresh_note", safe(fps == null ? null : fps.opt("frame_time_ms"), "—") + " ms");

            String temp = "—";
            if (thermal != null) {
                for (int i = 0; i < thermal.length(); i++) {
                    JSONObject sensor = thermal.optJSONObject(i);
                    if (sensor == null) continue;
                    String name = sensor.optString("name", "").toLowerCase(Locale.ROOT);
                    if (name.contains("cpu") || name.contains("gpu") || name.contains("soc")) {
                        temp = safe(sensor.opt("temp_c"), safe(sensor.opt("raw"), "—"));
                        break;
                    }
                }
                if ("—".equals(temp) && thermal.length() > 0) {
                    JSONObject sensor = thermal.optJSONObject(0);
                    if (sensor != null) temp = safe(sensor.opt("temp_c"), safe(sensor.opt("raw"), "—"));
                }
            }
            setValue("hud_thermal", "—".equals(temp) ? temp : temp + " °C");

            String packageName = fps == null ? "" : fps.optString("package", "");
            String mode = getSharedPreferences("fpsmonitor", MODE_PRIVATE)
                    .getString("access_mode", TelemetryProvider.MODE_NORMAL);
            status.setText(packageName.isEmpty() || "null".equals(packageName)
                    ? TelemetryProvider.modeLabel(mode) + " MODE"
                    : packageName + " • " + TelemetryProvider.modeLabel(mode));
            status.setTextColor(0xFF6CE7C3);
        } catch (Exception error) {
            Log.e(TAG, "Telemetry display error", error);
            fpsValue.setText("N/A");
            fpsMeta.setText(shortText(error.getClass().getSimpleName() + ": " + error.getMessage()));
            status.setText("TELEMETRY UPDATE ERROR");
            status.setTextColor(0xFFFF9A9A);
        }
    }

    private void setValue(String key, String value) {
        TextView view = values.get(key);
        if (view != null) view.setText(value);
    }

    private String formatCpuFrequency(Object value) {
        String raw = safe(value, "—");
        if ("—".equals(raw)) return raw;
        try {
            double mhz = Double.parseDouble(raw) / 1000.0;
            return mhz >= 1000 ? String.format(Locale.US, "%.2f GHz", mhz / 1000.0)
                    : String.format(Locale.US, "%.0f MHz", mhz);
        } catch (NumberFormatException ignored) { return "—"; }
    }

    private String formatGpuFrequency(Object value) {
        String raw = safe(value, "—");
        if ("—".equals(raw)) return raw;
        try {
            double number = Double.parseDouble(raw);
            double mhz = number >= 1000000 ? number / 1000000.0 : number >= 1000 ? number / 1000.0 : number;
            return mhz >= 1000 ? String.format(Locale.US, "%.2f GHz", mhz / 1000.0)
                    : String.format(Locale.US, "%.0f MHz", mhz);
        } catch (NumberFormatException ignored) { return "—"; }
    }

    private String formatFps(Object value) {
        String raw = safe(value, "—");
        if ("—".equals(raw)) return raw;
        try { return String.format(Locale.US, "%.1f", Double.parseDouble(raw)); }
        catch (NumberFormatException ignored) { return "—"; }
    }

    private String formatCoreUsage(JSONArray cores) {
        if (cores == null || cores.length() == 0) return "—";
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < cores.length(); i++) {
            JSONObject core = cores.optJSONObject(i);
            if (core == null || core.isNull("usage_percent")) continue;
            if (out.length() > 0) out.append("  ");
            out.append(core.optString("id", "cpu" + i).replace("cpu", ""))
                    .append(':').append(core.optInt("usage_percent", 0)).append('%');
        }
        if (out.length() == 0) return "Sampling…";
        return out.length() > 80 ? out.substring(0, 77) + "…" : out.toString();
    }

    private String shortText(String text) {
        if (text == null || text.trim().isEmpty()) return "Telemetry unavailable";
        text = text.trim();
        return text.length() > 100 ? text.substring(0, 97) + "..." : text;
    }

    private String safe(Object value, String fallback) {
        if (value == null || value == JSONObject.NULL) return fallback;
        String result = String.valueOf(value).trim();
        return result.isEmpty() || "N/A".equalsIgnoreCase(result) ? fallback : result;
    }

    private String suffix(Object value, String suffix) {
        String raw = safe(value, "—");
        return "—".equals(raw) ? raw : raw + suffix;
    }

    private String percent(Object value) {
        String raw = safe(value, "—");
        if ("—".equals(raw)) return raw;
        return raw.endsWith("%") ? raw : raw + "%";
    }

    private TextView action(String text) {
        TextView view = label(text, 16, Color.WHITE, true);
        view.setGravity(Gravity.CENTER);
        GradientDrawable background = new GradientDrawable();
        background.setColor(0x553A5066);
        background.setCornerRadius(dp(9));
        view.setBackground(background);
        view.setClickable(true);
        return view;
    }

    private TextView label(String text, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setTypeface(Typeface.create("sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
        view.setIncludeFontPadding(true);
        return view;
    }

    private void savePosition() {
        getSharedPreferences("fpsmonitor", MODE_PRIVATE).edit()
                .putInt("hud_x", Math.max(0, Math.round(params.x / getResources().getDisplayMetrics().density)))
                .putInt("hud_y", Math.max(0, Math.round(params.y / getResources().getDisplayMetrics().density)))
                .apply();
    }

    private void saveSize() {
        float density = getResources().getDisplayMetrics().density;
        getSharedPreferences("fpsmonitor", MODE_PRIVATE).edit()
                .putInt("hud_width", Math.round(params.width / density))
                .putInt("hud_height", Math.round(params.height / density))
                .apply();
    }

    private void clampWindowPosition() {
        if (params == null) return;
        params.x = clamp(params.x, 0, Math.max(0, screenWidthPx() - params.width));
        params.y = clamp(params.y, 0, Math.max(0, screenHeightPx() - params.height));
    }

    private void updateWindow() {
        if (windowManager == null || panel == null || params == null) return;
        try { windowManager.updateViewLayout(panel, params); }
        catch (Exception error) { Log.w(TAG, "Window layout update failed", error); }
    }

    private int screenWidthPx() {
        DisplayMetrics metrics = new DisplayMetrics();
        windowManager.getDefaultDisplay().getRealMetrics(metrics);
        return metrics.widthPixels;
    }

    private int screenHeightPx() {
        DisplayMetrics metrics = new DisplayMetrics();
        windowManager.getDefaultDisplay().getRealMetrics(metrics);
        return metrics.heightPixels;
    }

    private int clamp(int value, int min, int max) { return Math.max(min, Math.min(max, value)); }
    private int dp(float value) { return (int) (value * getResources().getDisplayMetrics().density + 0.5f); }

    @Override public void onDestroy() {
        destroyed = true;
        pollInFlight.set(false);
        main.removeCallbacksAndMessages(null);
        if (windowManager != null && panel != null) {
            try { windowManager.removeView(panel); } catch (Exception ignored) { }
        }
        panel = null;
        worker.shutdownNow();
        String mode = getSharedPreferences("fpsmonitor", MODE_PRIVATE)
                .getString("access_mode", TelemetryProvider.MODE_NORMAL);
        if (TelemetryProvider.MODE_SHIZUKU.equals(mode)) {
            try { ShizukuAccess.resetConnection(); } catch (Exception ignored) { }
        }
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE);
        else stopForeground(true);
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
