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

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class OverlayService extends Service {

    public static final String ACTION_STOP =
            "com.FpsMonitor.action.STOP_OVERLAY";

    private static final String TAG = "FpsMonitor";
    private static final int NOTIFICATION_ID = 7301;
    private static final String CHANNEL_ID = "FpsMonitor_overlay";

    private final Handler main =
            new Handler(Looper.getMainLooper());

    private final ExecutorService worker =
            Executors.newSingleThreadExecutor();

    private WindowManager windowManager;
    private WindowManager.LayoutParams params;

    private LinearLayout panel;
    private LinearLayout content;

    private TextView fpsValue;
    private TextView fpsMeta;
    private TextView cpuValue;
    private TextView gpuValue;
    private TextView ramValue;
    private TextView batteryValue;
    private TextView thermalValue;
    private TextView displayValue;
    private TextView status;

    private boolean compact = false;
    private boolean pollInFlight = false;

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {

            if (panel == null) {
                return;
            }

            if (pollInFlight) {
                main.postDelayed(this, 700);
                return;
            }

            pollInFlight = true;

            worker.execute(() -> {

                String mode = getSharedPreferences(
                        "fpsmonitor",
                        MODE_PRIVATE
                ).getString(
                        "access_mode",
                        TelemetryProvider.MODE_NORMAL
                );

                RootShell.Result result =
                        TelemetryProvider.collect(
                                OverlayService.this,
                                mode
                        );

                main.post(() -> {

                    pollInFlight = false;

                    if (panel == null) {
                        return;
                    }

                    applyTelemetry(result);

                    main.postDelayed(this, 1400);
                });
            });
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();

        createNotificationChannel();
        startAsForeground();

        windowManager = (WindowManager)
                getSystemService(WINDOW_SERVICE);

        try {
            createOverlay();
            main.post(ticker);

        } catch (Exception e) {

            Log.e(TAG, "Overlay initialization failed", e);

            Toast.makeText(
                    this,
                    "FpsMonitor overlay could not start: "
                            + e.getMessage(),
                    Toast.LENGTH_LONG
            ).show();

            stopSelf();
        }
    }

    @Override
    public int onStartCommand(
            Intent intent,
            int flags,
            int startId
    ) {

        if (intent != null &&
                ACTION_STOP.equals(intent.getAction())) {

            stopSelf();
            return START_NOT_STICKY;
        }

        return START_STICKY;
    }

    private void startAsForeground() {

        Intent open = new Intent(this, MainActivity.class);

        PendingIntent openPi =
                PendingIntent.getActivity(
                        this,
                        1,
                        open,
                        PendingIntent.FLAG_UPDATE_CURRENT
                                | PendingIntent.FLAG_IMMUTABLE
                );

        Intent stop = new Intent(
                this,
                OverlayService.class
        ).setAction(ACTION_STOP);

        PendingIntent stopPi =
                PendingIntent.getService(
                        this,
                        2,
                        stop,
                        PendingIntent.FLAG_UPDATE_CURRENT
                                | PendingIntent.FLAG_IMMUTABLE
                );

        Notification.Builder builder =
                new Notification.Builder(this, CHANNEL_ID)
                        .setSmallIcon(
                                android.R.drawable.ic_menu_info_details
                        )
                        .setContentTitle("FpsMonitor is active")
                        .setContentText(
                                "Floating performance HUD is running"
                        )
                        .setContentIntent(openPi)
                        .setOngoing(true)
                        .setCategory(Notification.CATEGORY_SERVICE)
                        .addAction(
                                new Notification.Action.Builder(
                                        android.R.drawable.ic_media_pause,
                                        "Stop HUD",
                                        stopPi
                                ).build()
                        );

        Notification notification = builder.build();

        if (Build.VERSION.SDK_INT >= 34) {

            startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            );

        } else {

            startForeground(
                    NOTIFICATION_ID,
                    notification
            );
        }
    }

    private void createNotificationChannel() {

        if (Build.VERSION.SDK_INT >= 26) {

            NotificationChannel channel =
                    new NotificationChannel(
                            CHANNEL_ID,
                            "FpsMonitor Floating HUD",
                            NotificationManager.IMPORTANCE_LOW
                    );

            channel.setDescription(
                    "Persistent notification while the floating performance HUD is active"
            );

            channel.setShowBadge(false);

            NotificationManager manager =
                    getSystemService(NotificationManager.class);

            if (manager != null) {
                manager.createNotificationChannel(channel);
            }
        }
    }

    private void createOverlay() {

        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);

        panel.setPadding(
                dp(12),
                dp(10),
                dp(12),
                dp(11)
        );

        GradientDrawable glass =
                new GradientDrawable(
                        GradientDrawable.Orientation.TL_BR,
                        new int[]{
                                0xF2182A3B,
                                0xF20B1422
                        }
                );

        glass.setCornerRadius(dp(19));
        glass.setStroke(dp(1), 0xAA62DDBD);

        panel.setBackground(glass);
        panel.setElevation(dp(12));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        TextView brand =
                label("FpsMonitor", 10, 0xFF6CE7C3, true);

        brand.setLetterSpacing(0.12f);

        header.addView(
                brand,
                new LinearLayout.LayoutParams(
                        0,
                        dp(28),
                        1
                )
        );

        TextView minimize = action("−");
        minimize.setOnClickListener(v -> toggleCompact());

        header.addView(
                minimize,
                new LinearLayout.LayoutParams(
                        dp(27),
                        dp(27)
                )
        );

        TextView close = action("×");
        close.setOnClickListener(v -> stopSelf());

        LinearLayout.LayoutParams closeLp =
                new LinearLayout.LayoutParams(
                        dp(27),
                        dp(27)
                );

        closeLp.leftMargin = dp(5);
        header.addView(close, closeLp);

        panel.addView(header);

        brand.setOnTouchListener(new View.OnTouchListener() {

            private int startX;
            private int startY;

            private float touchX;
            private float touchY;

            @Override
            public boolean onTouch(
                    View view,
                    MotionEvent event
            ) {

                if (event.getAction() ==
                        MotionEvent.ACTION_DOWN) {

                    startX = params.x;
                    startY = params.y;

                    touchX = event.getRawX();
                    touchY = event.getRawY();

                    return true;
                }

                if (event.getAction() ==
                        MotionEvent.ACTION_MOVE) {

                    params.x = Math.max(
                            0,
                            startX -
                                    (int) (
                                            event.getRawX()
                                                    - touchX
                                    )
                    );

                    params.y = Math.max(
                            0,
                            startY +
                                    (int) (
                                            event.getRawY()
                                                    - touchY
                                    )
                    );

                    try {
                        windowManager.updateViewLayout(
                                panel,
                                params
                        );
                    } catch (Exception ignored) {
                    }

                    return true;
                }

                return event.getAction() ==
                        MotionEvent.ACTION_UP;
            }
        });

        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.VERTICAL);

        hero.setPadding(
                dp(2),
                dp(9),
                dp(2),
                dp(8)
        );

        fpsValue = label("--", 30, Color.WHITE, true);
        fpsValue.setGravity(Gravity.CENTER);
        hero.addView(fpsValue);

        TextView fpsLabel =
                label("FPS", 9, 0xFF6CE7C3, true);

        fpsLabel.setGravity(Gravity.CENTER);
        hero.addView(fpsLabel);

        fpsMeta =
                label(
                        "Waiting for frame data…",
                        9,
                        0xFF9DB2C8,
                        false
                );

        fpsMeta.setGravity(Gravity.CENTER);
        hero.addView(fpsMeta);

        panel.addView(hero);

        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);

        LinearLayout firstRow = new LinearLayout(this);
        firstRow.setOrientation(LinearLayout.HORIZONTAL);

        firstRow.addView(
                metric("CPU", "—"),
                new LinearLayout.LayoutParams(0, -2, 1)
        );

        firstRow.addView(
                metric("GPU", "—"),
                new LinearLayout.LayoutParams(0, -2, 1)
        );

        content.addView(firstRow);

        LinearLayout secondRow = new LinearLayout(this);
        secondRow.setOrientation(LinearLayout.HORIZONTAL);

        secondRow.addView(
                metric("RAM", "—"),
                new LinearLayout.LayoutParams(0, -2, 1)
        );

        secondRow.addView(
                metric("BATTERY", "—"),
                new LinearLayout.LayoutParams(0, -2, 1)
        );

        content.addView(secondRow);

        LinearLayout thirdRow = new LinearLayout(this);
        thirdRow.setOrientation(LinearLayout.HORIZONTAL);

        thirdRow.addView(
                metric("THERMAL", "—"),
                new LinearLayout.LayoutParams(0, -2, 1)
        );

        thirdRow.addView(
                metric("SCREEN Hz", "—"),
                new LinearLayout.LayoutParams(0, -2, 1)
        );

        content.addView(thirdRow);

        panel.addView(content);

        status = label(
                "CONNECTING TO TELEMETRY PROVIDER",
                8,
                0xFF9DB2C8,
                false
        );

        status.setGravity(Gravity.CENTER);
        status.setPadding(0, dp(8), 0, 0);

        panel.addView(status);

        params = new WindowManager.LayoutParams(
                dp(252),
                WindowManager.LayoutParams.WRAP_CONTENT,

                Build.VERSION.SDK_INT >= 26
                        ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                        : WindowManager.LayoutParams.TYPE_PHONE,

                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,

                PixelFormat.TRANSLUCENT
        );

        params.gravity = Gravity.TOP | Gravity.RIGHT;
        params.x = dp(14);
        params.y = dp(130);

        windowManager.addView(panel, params);
    }

    private LinearLayout metric(
            String name,
            String value
    ) {

        LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.VERTICAL);

        cell.setPadding(
                dp(9),
                dp(8),
                dp(6),
                dp(8)
        );

        GradientDrawable background =
                new GradientDrawable();

        background.setColor(0x5524374D);
        background.setCornerRadius(dp(10));

        cell.setBackground(background);

        TextView title =
                label(name, 8, 0xFF9DB2C8, true);

        cell.addView(title);

        TextView valueView =
                label(value, 13, Color.WHITE, true);

        cell.addView(valueView);

        switch (name) {

            case "CPU":
                cpuValue = valueView;
                break;

            case "GPU":
                gpuValue = valueView;
                break;

            case "RAM":
                ramValue = valueView;
                break;

            case "BATTERY":
                batteryValue = valueView;
                break;

            case "THERMAL":
                thermalValue = valueView;
                break;

            case "SCREEN Hz":
                displayValue = valueView;
                break;
        }

        return cell;
    }

    private void toggleCompact() {

        compact = !compact;

        content.setVisibility(
                compact ? View.GONE : View.VISIBLE
        );

        if (status != null) {
            status.setVisibility(
                    compact ? View.GONE : View.VISIBLE
            );
        }

        params.width = dp(compact ? 168 : 252);

        try {
            windowManager.updateViewLayout(panel, params);
        } catch (Exception ignored) {
        }
    }

    private void applyTelemetry(RootShell.Result result) {

        if (panel == null) {
            return;
        }

        if (result == null || !result.ok()) {

            fpsValue.setText("N/A");

            String error = result == null
                    ? "Telemetry provider returned no result"
                    : result.diagnostic();

            if (error == null || error.trim().isEmpty()) {
                error = "Telemetry provider unavailable";
            }

            fpsMeta.setText(shortText(error));

            updateScreenRefreshRate();

            status.setText(
                    "CHECK ACCESS MODE / PERMISSION"
            );

            status.setTextColor(0xFFFFC979);

            return;
        }

        try {

            String raw = result.output == null
                    ? ""
                    : result.output.trim();

            if (raw.isEmpty()) {
                throw new IllegalArgumentException(
                        "Telemetry output is empty"
                );
            }

            JSONObject root = new JSONObject(raw);

            JSONObject fps = root.optJSONObject("fps");
            JSONObject cpu = root.optJSONObject("cpu");
            JSONObject gpu = root.optJSONObject("gpu");
            JSONObject memory = root.optJSONObject("memory");
            JSONObject battery = root.optJSONObject("battery");
            JSONObject display = root.optJSONObject("display");

            JSONArray thermal = root.optJSONArray("thermal");

            if (fps != null && !fps.isNull("value")) {

                double value =
                        fps.optDouble("value", -1);

                fpsValue.setText(
                        value >= 0
                                ? String.format(
                                        java.util.Locale.US,
                                        "%.1f",
                                        value
                                )
                                : "--"
                );

                String source =
                        fps.optString("source", "measured");

                String note =
                        fps.optString(
                                "note",
                                "Frame presentation data"
                        );

                fpsMeta.setText(
                        shortText(note + " • " + source)
                );

            } else {

                fpsValue.setText("N/A");

                String note = fps == null
                        ? "FPS source unavailable"
                        : fps.optString(
                                "note",
                                "FPS source unavailable"
                        );

                fpsMeta.setText(shortText(note));
            }

            cpuValue.setText(
                    suffix(
                            cpu == null
                                    ? null
                                    : cpu.opt("usage_percent"),
                            "%"
                    )
            );

            gpuValue.setText(
                    percent(
                            gpu == null
                                    ? null
                                    : gpu.opt("utilization")
                    )
            );

            String used = memory == null
                    ? "—"
                    : safe(memory.opt("used_mb"), "—");

            String total = memory == null
                    ? "—"
                    : safe(memory.opt("total_mb"), "—");

            ramValue.setText(
                    used.equals("—")
                            ? "—"
                            : used + "/" + total + " MB"
            );

            batteryValue.setText(
                    suffix(
                            battery == null
                                    ? null
                                    : battery.opt("level"),
                            "%"
                    )
            );

            displayValue.setText(
                    safe(
                            display == null
                                    ? null
                                    : display.opt("refresh_rate_hz"),
                            "—"
                    )
            );

            if (thermal != null && thermal.length() > 0) {

                JSONObject sensor =
                        thermal.optJSONObject(0);

                thermalValue.setText(
                        sensor == null
                                ? "—"
                                : safe(
                                        sensor.opt("raw"),
                                        "—"
                                )
                );

            } else {

                thermalValue.setText("—");
            }

            String pkg = fps == null
                    ? ""
                    : fps.optString("package", "");

            String mode = getSharedPreferences(
                    "fpsmonitor",
                    MODE_PRIVATE
            ).getString(
                    "access_mode",
                    TelemetryProvider.MODE_NORMAL
            );

            String modeText =
                    TelemetryProvider.modeLabel(mode)
                            + " MODE";

            status.setText(
                    pkg.isEmpty() || "null".equals(pkg)
                            ? modeText
                            : pkg + " • " + modeText
            );

            status.setTextColor(0xFF6CE7C3);

        } catch (Exception e) {

            Log.e(
                    TAG,
                    "Failed to parse or display telemetry",
                    e
            );

            fpsValue.setText("N/A");

            String detail =
                    e.getClass().getSimpleName();

            if (e.getMessage() != null) {
                detail += ": " + e.getMessage();
            }

            fpsMeta.setText(shortText(detail));

            status.setText(
                    "TELEMETRY UPDATE ERROR"
            );

            status.setTextColor(0xFFFF9A9A);
        }
    }

    private void updateScreenRefreshRate() {

        try {

            JSONObject info =
                    NormalTelemetry.readDisplayInfo(this);

            if (displayValue != null) {
                displayValue.setText(
                        safe(
                                info.opt("refresh_rate_hz"),
                                "—"
                        )
                );
            }

        } catch (Exception e) {

            Log.e(
                    TAG,
                    "Unable to read display refresh rate",
                    e
            );

            if (displayValue != null) {
                displayValue.setText("—");
            }
        }
    }

    private String shortText(String value) {

        if (value == null || value.trim().isEmpty()) {
            return "Unknown telemetry error";
        }

        value = value.trim();

        return value.length() > 90
                ? value.substring(0, 87) + "..."
                : value;
    }

    private String safe(
            Object value,
            String fallback
    ) {

        if (value == null || value == JSONObject.NULL) {
            return fallback;
        }

        String text = String.valueOf(value).trim();

        if (text.isEmpty() || "N/A".equals(text)) {
            return fallback;
        }

        return text;
    }

    private String suffix(
            Object value,
            String suffix
    ) {

        String text = safe(value, "—");

        return "—".equals(text)
                ? text
                : text + suffix;
    }

    private String percent(Object value) {

        String text = safe(value, "—").trim();

        if ("—".equals(text)) {
            return text;
        }

        while (text.endsWith("%")) {
            text = text.substring(
                    0,
                    text.length() - 1
            ).trim();
        }

        return text.isEmpty()
                ? "—"
                : text + "%";
    }

    private TextView action(String text) {

        TextView view =
                label(text, 16, Color.WHITE, true);

        view.setGravity(Gravity.CENTER);

        GradientDrawable background =
                new GradientDrawable();

        background.setColor(0x553A5066);
        background.setCornerRadius(dp(9));

        view.setBackground(background);
        view.setClickable(true);

        return view;
    }

    private TextView label(
            String text,
            int size,
            int color,
            boolean bold
    ) {

        TextView view = new TextView(this);

        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(color);

        view.setTypeface(
                Typeface.create(
                        "sans-serif",
                        bold ? Typeface.BOLD : Typeface.NORMAL
                )
        );

        view.setIncludeFontPadding(true);

        return view;
    }

    private int dp(float value) {

        return (int) (
                value *
                        getResources()
                                .getDisplayMetrics()
                                .density
                        + 0.5f
        );
    }

    @Override
    public void onDestroy() {

        main.removeCallbacksAndMessages(null);

        if (windowManager != null && panel != null) {

            try {
                windowManager.removeView(panel);
            } catch (Exception ignored) {
            }
        }

        panel = null;

        worker.shutdownNow();

        String mode = getSharedPreferences("fpsmonitor", MODE_PRIVATE)
                .getString("access_mode", TelemetryProvider.MODE_NORMAL);
        if (TelemetryProvider.MODE_SHIZUKU.equals(mode)) {
            ShizukuAccess.resetConnection();
        }

        stopForeground(true);

        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
