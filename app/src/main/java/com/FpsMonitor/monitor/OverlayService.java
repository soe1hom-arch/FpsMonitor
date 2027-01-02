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
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

public class OverlayService extends Service {

    public static final String ACTION_STOP = "com.FpsMonitor.action.STOP_OVERLAY";
    public static final String ACTION_REFRESH_SETTINGS = "com.FpsMonitor.action.REFRESH_SETTINGS";
    private static final String TAG = "FpsMonitor";
    private static final int NOTIFICATION_ID = 7301;
    private static final String CHANNEL_ID = "FpsMonitor_overlay";

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final AtomicBoolean pollInFlight = new AtomicBoolean(false);
    private volatile boolean destroyed = false;

    private WindowManager windowManager;
    private WindowManager.LayoutParams params;

    private LinearLayout panel;
    private LinearLayout content;

    private TextView fpsValue, fpsMeta, cpuValue, gpuValue, ramValue;
    private TextView batteryValue, thermalValue, displayValue, status;
    private TextView cpuFreqValue, gpuFreqValue, gpuVendorValue, displayFpsValue, coresValue;

    private boolean compact = false;

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            if (destroyed || panel == null || worker.isShutdown()) return;

            if (!pollInFlight.compareAndSet(false, true)) {
                main.postDelayed(ticker, 700);
                return;
            }

            try {
                worker.execute(() -> {
                    RootShell.Result result = null;
                    try {
                        if (!destroyed) {
                            String mode = getSharedPreferences("fpsmonitor", MODE_PRIVATE)
                                    .getString("access_mode", TelemetryProvider.MODE_NORMAL);
                            result = TelemetryProvider.collect(OverlayService.this, mode);
                        }
                    } catch (Throwable t) {
                        Log.e(TAG, "Telemetry worker failed", t);
                        // FIX: set error Result supaya error ASLI terlihat di overlay,
                        // bukan "Telemetry provider returned no result"
                        String detail = t.getClass().getSimpleName();
                        if (t.getMessage() != null && !t.getMessage().isEmpty()) {
                            detail += ": " + t.getMessage();
                        }
                        result = new RootShell.Result(1, "Worker exception: " + detail);
                    } finally {
                        final RootShell.Result finalResult = result;
                        main.post(() -> {
                            pollInFlight.set(false);
                            if (destroyed || panel == null) return;
                            applyTelemetry(finalResult);
                            main.postDelayed(ticker, 1400);
                        });
                    }
                });
            } catch (Throwable t) {
                pollInFlight.set(false);
                Log.e(TAG, "Failed to schedule telemetry worker", t);
                if (!destroyed) main.postDelayed(ticker, 1400);
            }
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        destroyed = false;

        try {
            createNotificationChannel();
            startAsForeground();
        } catch (Exception e) {
            Log.e(TAG, "Failed to start foreground service", e);
            Toast.makeText(this, "FpsMonitor could not start foreground service: "
                    + e.getMessage(), Toast.LENGTH_LONG).show();
            stopSelf();
            return;
        }

        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);

        try {
            createOverlay();
            main.post(ticker);
        } catch (Exception e) {
            Log.e(TAG, "Overlay initialization failed", e);
            Toast.makeText(this, "FpsMonitor overlay could not start: "
                    + e.getMessage(), Toast.LENGTH_LONG).show();
            stopSelf();
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (intent != null && ACTION_REFRESH_SETTINGS.equals(intent.getAction())) {
            applyHudPreferences();
        }
        return START_STICKY;
    }

    private void startAsForeground() {
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent openPi = PendingIntent.getActivity(this, 1, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Intent stop = new Intent(this, OverlayService.class).setAction(ACTION_STOP);
        PendingIntent stopPi = PendingIntent.getService(this, 2, stop,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification.Builder builder = new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_menu_info_details)
                .setContentTitle("FpsMonitor is active")
                .setContentText("Floating performance HUD is running")
                .setContentIntent(openPi)
                .setOngoing(true)
                .setCategory(Notification.CATEGORY_SERVICE)
                .addAction(new Notification.Action.Builder(
                        android.R.drawable.ic_media_pause, "Stop HUD", stopPi).build());

        Notification notification = builder.build();

        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "FpsMonitor Floating HUD",
                    NotificationManager.IMPORTANCE_LOW);
            channel.setDescription(
                    "Persistent notification while the floating performance HUD is active");
            channel.setShowBadge(false);
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) manager.createNotificationChannel(channel);
        }
    }

    private void createOverlay() {
        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(12), dp(10), dp(12), dp(11));

        GradientDrawable glass = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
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

        header.setOnTouchListener(new View.OnTouchListener() {
            private int startX, startY;
            private float touchX, touchY;
            private boolean dragging;

            @Override
            public boolean onTouch(View view, MotionEvent event) {
                switch (event.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        startX = params.x;
                        startY = params.y;
                        touchX = event.getRawX();
                        touchY = event.getRawY();
                        dragging = false;
                        return true;
                    case MotionEvent.ACTION_MOVE: {
                        float dx = event.getRawX() - touchX;
                        float dy = event.getRawY() - touchY;
                        if (Math.abs(dx) > dp(3) || Math.abs(dy) > dp(3)) dragging = true;
                        params.x = Math.max(0, startX - (int) dx);
                        params.y = Math.max(0, startY + (int) dy);
                        try {
                            if (windowManager != null && panel != null) {
                                windowManager.updateViewLayout(panel, params);
                            }
                        } catch (Exception ignored) { }
                        return true;
                    }
                    case MotionEvent.ACTION_UP:
                        return dragging;
                }
                return false;
            }
        });

        panel.addView(header);

        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setPadding(dp(2), dp(9), dp(2), dp(8));

        fpsValue = label("--", 30, Color.WHITE, true);
        fpsValue.setGravity(Gravity.CENTER);
        hero.addView(fpsValue);

        TextView fpsLabel = label("FPS", 9, 0xFF6CE7C3, true);
        fpsLabel.setGravity(Gravity.CENTER);
        hero.addView(fpsLabel);

        fpsMeta = label("Waiting for frame data…", 9, 0xFF9DB2C8, false);
        fpsMeta.setGravity(Gravity.CENTER);
        hero.addView(fpsMeta);

        hero.setTag("hud_fps");
        panel.addView(hero);

        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);

        LinearLayout r1 = new LinearLayout(this);
        r1.setOrientation(LinearLayout.HORIZONTAL);
        r1.addView(metric("CPU", "—"), new LinearLayout.LayoutParams(0, -2, 1));
        r1.addView(metric("GPU", "—"), new LinearLayout.LayoutParams(0, -2, 1));
        content.addView(r1);

        LinearLayout r2 = new LinearLayout(this);
        r2.setOrientation(LinearLayout.HORIZONTAL);
        r2.addView(metric("RAM", "—"), new LinearLayout.LayoutParams(0, -2, 1));
        r2.addView(metric("BATTERY", "—"), new LinearLayout.LayoutParams(0, -2, 1));
        content.addView(r2);

        LinearLayout r3 = new LinearLayout(this);
        r3.setOrientation(LinearLayout.HORIZONTAL);
        r3.addView(metric("THERMAL", "—"), new LinearLayout.LayoutParams(0, -2, 1));
        r3.addView(metric("SCREEN Hz", "—"), new LinearLayout.LayoutParams(0, -2, 1));
        content.addView(r3);

        LinearLayout r4 = new LinearLayout(this);
        r4.setOrientation(LinearLayout.HORIZONTAL);
        r4.addView(metric("CPU FREQ", "—"), new LinearLayout.LayoutParams(0, -2, 1));
        r4.addView(metric("GPU CLOCK", "—"), new LinearLayout.LayoutParams(0, -2, 1));
        content.addView(r4);

        LinearLayout r5 = new LinearLayout(this);
        r5.setOrientation(LinearLayout.HORIZONTAL);
        r5.addView(metric("GPU TYPE", "—"), new LinearLayout.LayoutParams(0, -2, 1));
        r5.addView(metric("DISPLAY FPS", "—"), new LinearLayout.LayoutParams(0, -2, 1));
        content.addView(r5);

        LinearLayout r6 = new LinearLayout(this);
        r6.setOrientation(LinearLayout.HORIZONTAL);
        r6.addView(metric("CPU CORES", "—"), new LinearLayout.LayoutParams(1, -2, 1));
        content.addView(r6);

        panel.addView(content);

        // A small resize grip lets the player widen/narrow the HUD without opening the app.
        TextView resize = label("↘  RESIZE", 8, 0xFF9DB2C8, true);
        resize.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        resize.setPadding(0, dp(5), dp(2), 0);
        panel.addView(resize);
        resize.setOnTouchListener(new View.OnTouchListener() {
            private float downX; private int startWidth;
            public boolean onTouch(View v, MotionEvent e) {
                if (e.getAction() == MotionEvent.ACTION_DOWN) { downX=e.getRawX(); startWidth=params.width; return true; }
                if (e.getAction() == MotionEvent.ACTION_MOVE) {
                    int width=Math.max(dp(180),Math.min(dp(400),startWidth+(int)(downX-e.getRawX())));
                    params.width=width; getSharedPreferences("fpsmonitor",MODE_PRIVATE).edit().putInt("hud_width",Math.round(width/getResources().getDisplayMetrics().density)).apply();
                    try { windowManager.updateViewLayout(panel,params); } catch(Exception ignored){} return true;
                }
                return e.getAction()==MotionEvent.ACTION_UP;
            }
        });

        status = label("CONNECTING TO TELEMETRY PROVIDER", 8, 0xFF9DB2C8, false);
        status.setGravity(Gravity.CENTER);
        status.setPadding(0, dp(8), 0, 0);
        panel.addView(status);

        params = new WindowManager.LayoutParams(
                dp(getSharedPreferences("fpsmonitor", MODE_PRIVATE).getInt("hud_width", 252)),
                WindowManager.LayoutParams.WRAP_CONTENT,
                Build.VERSION.SDK_INT >= 26
                        ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                        : WindowManager.LayoutParams.TYPE_PHONE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);

        params.gravity = Gravity.TOP | Gravity.RIGHT;
        params.x = dp(14);
        params.y = dp(130);

        windowManager.addView(panel, params);
        applyHudPreferences();
    }

    private void applyHudPreferences() {
        if (panel == null || params == null) return;
        android.content.SharedPreferences p=getSharedPreferences("fpsmonitor",MODE_PRIVATE);
        params.width=dp(compact ? 168 : p.getInt("hud_width",252));
        View fps=panel.findViewWithTag("hud_fps"); if(fps!=null) fps.setVisibility(p.getBoolean("hud_fps",true)?View.VISIBLE:View.GONE);
        for(int i=0;i<content.getChildCount();i++){
            View row=content.getChildAt(i); if(row instanceof LinearLayout){
                LinearLayout r=(LinearLayout)row; int visible=0;
                for(int j=0;j<r.getChildCount();j++){View cell=r.getChildAt(j);Object tag=cell.getTag();boolean show=tag==null||p.getBoolean(String.valueOf(tag),true);cell.setVisibility(show?View.VISIBLE:View.GONE);if(show)visible++;}
                r.setVisibility(visible==0?View.GONE:View.VISIBLE);
            }
        }
        if(status!=null) status.setVisibility(p.getBoolean("hud_status",false)&&!compact?View.VISIBLE:View.GONE);
        try{windowManager.updateViewLayout(panel,params);}catch(Exception ignored){}
    }

    private LinearLayout metric(String name, String value) {
        LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setPadding(dp(9), dp(8), dp(6), dp(8));

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0x5524374D);
        bg.setCornerRadius(dp(10));
        cell.setBackground(bg);

        TextView title = label(name, 8, 0xFF9DB2C8, true);
        cell.addView(title);

        TextView valueView = label(value, 13, Color.WHITE, true);
        cell.addView(valueView);

        switch (name) {
            case "CPU": cpuValue = valueView; cell.setTag("hud_cpu"); break;
            case "GPU": gpuValue = valueView; cell.setTag("hud_gpu"); break;
            case "RAM": ramValue = valueView; cell.setTag("hud_ram"); break;
            case "BATTERY": batteryValue = valueView; cell.setTag("hud_battery"); break;
            case "THERMAL": thermalValue = valueView; cell.setTag("hud_thermal"); break;
            case "SCREEN Hz": displayValue = valueView; cell.setTag("hud_hz"); break;
            case "CPU FREQ": cpuFreqValue = valueView; cell.setTag("hud_cpu_freq"); break;
            case "GPU CLOCK": gpuFreqValue = valueView; cell.setTag("hud_gpu_freq"); break;
            case "GPU TYPE": gpuVendorValue = valueView; cell.setTag("hud_gpu_vendor"); break;
            case "DISPLAY FPS": displayFpsValue = valueView; cell.setTag("hud_display_fps"); break;
            case "CPU CORES": coresValue = valueView; valueView.setTextSize(10); cell.setTag("hud_cores"); break;
        }
        return cell;
    }

    private void toggleCompact() {
        compact = !compact;
        content.setVisibility(compact ? View.GONE : View.VISIBLE);
        if (status != null) status.setVisibility(compact ? View.GONE : View.VISIBLE);
        applyHudPreferences();
    }

    private void applyTelemetry(RootShell.Result result) {
        if (panel == null || destroyed) return;

        if (result == null || !result.ok()) {
            fpsValue.setText("N/A");
            String error = result == null
                    ? "Telemetry provider returned no result"
                    : result.diagnostic();
            if (error == null || error.trim().isEmpty()) error = "Telemetry provider unavailable";
            fpsMeta.setText(shortText(error));
            updateScreenRefreshRate();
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
                fpsValue.setText(value >= 0 ? String.format(Locale.US, "%.1f", value) : "--");
                String source = fps.optString("source", "measured");
                String note = fps.optString("note", "Frame presentation data");
                fpsMeta.setText(shortText(note + " • " + source));
            } else {
                fpsValue.setText("N/A");
                String note = fps == null ? "FPS source unavailable"
                        : fps.optString("note", "FPS source unavailable");
                fpsMeta.setText(shortText(note));
            }

            cpuValue.setText(suffix(cpu == null ? null : cpu.opt("usage_percent"), "%"));
            gpuValue.setText(percent(gpu == null ? null : gpu.opt("utilization")));
            cpuFreqValue.setText(formatCpuFrequency(cpu == null ? null : cpu.opt("frequency_khz")));
            gpuFreqValue.setText(formatGpuFrequency(gpu == null ? null : gpu.opt("frequency")));
            gpuVendorValue.setText(safe(gpu == null ? null : gpu.opt("vendor"), "—"));
            displayFpsValue.setText(formatFps(display == null ? null : display.opt("measured_fps")));
            coresValue.setText(formatCoreUsage(cpu == null ? null : cpu.optJSONArray("cores")));

            String used = memory == null ? "—" : safe(memory.opt("used_mb"), "—");
            String total = memory == null ? "—" : safe(memory.opt("total_mb"), "—");
            ramValue.setText(used.equals("—") ? "—" : used + "/" + total + " MB");

            batteryValue.setText(suffix(battery == null ? null : battery.opt("level"), "%"));
            displayValue.setText(safe(display == null ? null : display.opt("refresh_rate_hz"), "—"));

            if (thermal != null && thermal.length() > 0) {
                JSONObject sensor = thermal.optJSONObject(0);
                if (sensor == null) {
                    thermalValue.setText("—");
                } else {
                    String tempC = safe(sensor.opt("temp_c"), "—");
                    thermalValue.setText("—".equals(tempC) ? safe(sensor.opt("raw"), "—")
                            : tempC + " °C");
                }
            } else {
                thermalValue.setText("—");
            }

            String pkg = fps == null ? "" : fps.optString("package", "");
            String mode = getSharedPreferences("fpsmonitor", MODE_PRIVATE)
                    .getString("access_mode", TelemetryProvider.MODE_NORMAL);
            String modeText = TelemetryProvider.modeLabel(mode) + " MODE";
            status.setText(pkg.isEmpty() || "null".equals(pkg)
                    ? modeText : pkg + " • " + modeText);
            status.setTextColor(0xFF6CE7C3);

        } catch (Exception e) {
            Log.e(TAG, "Failed to parse or display telemetry", e);
            fpsValue.setText("N/A");
            String detail = e.getClass().getSimpleName();
            if (e.getMessage() != null) detail += ": " + e.getMessage();
            fpsMeta.setText(shortText(detail));
            status.setText("TELEMETRY UPDATE ERROR");
            status.setTextColor(0xFFFF9A9A);
        }
    }

    private void updateScreenRefreshRate() {
        try {
            JSONObject info = NormalTelemetry.readDisplayInfo(this);
            if (displayValue != null) displayValue.setText(safe(info.opt("refresh_rate_hz"), "—"));
        } catch (Exception e) {
            Log.e(TAG, "Unable to read display refresh rate", e);
            if (displayValue != null) displayValue.setText("—");
        }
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
            double mhz = number >= 1000000 ? number / 1000000.0
                    : number >= 1000 ? number / 1000.0 : number;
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
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < cores.length(); i++) {
            JSONObject core = cores.optJSONObject(i);
            if (core == null || core.isNull("usage_percent")) continue;
            String id = core.optString("id", "cpu" + i).replace("cpu", "");
            if (result.length() > 0) result.append("  ");
            result.append(id).append(':').append(core.optInt("usage_percent", 0)).append('%');
        }
        if (result.length() == 0) return "Sampling…";
        String text = result.toString();
        return text.length() > 64 ? text.substring(0, 61) + "…" : text;
    }

    private String shortText(String value) {
        if (value == null || value.trim().isEmpty()) return "Unknown telemetry error";
        value = value.trim();
        return value.length() > 90 ? value.substring(0, 87) + "..." : value;
    }

    private String safe(Object value, String fallback) {
        if (value == null || value == JSONObject.NULL) return fallback;
        String text = String.valueOf(value).trim();
        if (text.isEmpty() || "N/A".equals(text)) return fallback;
        return text;
    }

    private String suffix(Object value, String suffix) {
        String text = safe(value, "—");
        return "—".equals(text) ? text : text + suffix;
    }

    private String percent(Object value) {
        String text = safe(value, "—").trim();
        if ("—".equals(text)) return text;
        while (text.endsWith("%")) text = text.substring(0, text.length() - 1).trim();
        return text.isEmpty() ? "—" : text + "%";
    }

    private TextView action(String text) {
        TextView view = label(text, 16, Color.WHITE, true);
        view.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0x553A5066);
        bg.setCornerRadius(dp(9));
        view.setBackground(bg);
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

    private int dp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    @Override
    public void onDestroy() {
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

        if (Build.VERSION.SDK_INT >= 24) {
            stopForeground(STOP_FOREGROUND_REMOVE);
        } else {
            stopForeground(true);
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}