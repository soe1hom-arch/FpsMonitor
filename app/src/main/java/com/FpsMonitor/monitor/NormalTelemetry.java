package com.FpsMonitor;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.display.DisplayManager;
import android.os.BatteryManager;
import android.view.Display;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;
import java.util.Locale;

/** Public-API telemetry path. It intentionally does not pretend display Hz is game FPS. */
final class NormalTelemetry {
    private static long previousTotal = -1;
    private static long previousIdle = -1;

    private NormalTelemetry() {}

    static RootShell.Result collect(Context context) {
        JSONObject root = new JSONObject();
        JSONObject cpu = new JSONObject();
        JSONObject gpu = new JSONObject();
        JSONObject memory = new JSONObject();
        JSONObject battery = new JSONObject();
        JSONObject display = new JSONObject();
        JSONObject fps = new JSONObject();
        JSONArray thermal = new JSONArray();
        try {
            put(root, "timestamp", System.currentTimeMillis() / 1000L);

            long[] counters = readCpuCounters();
            Object cpuPercent = JSONObject.NULL;
            if (counters != null && previousTotal >= 0) {
                long totalDelta = counters[0] - previousTotal;
                long idleDelta = counters[1] - previousIdle;
                if (totalDelta > 0) {
                    cpuPercent = Math.max(0, Math.min(100,
                            Math.round((totalDelta - idleDelta) * 100.0 / totalDelta)));
                }
            }
            if (counters != null) {
                previousTotal = counters[0];
                previousIdle = counters[1];
            }
            put(cpu, "usage_percent", cpuPercent);
            put(cpu, "frequency_khz", firstReadable(new String[]{
                    "/sys/devices/system/cpu/cpu0/cpufreq/scaling_cur_freq",
                    "/sys/devices/system/cpu/cpufreq/policy0/scaling_cur_freq"}));

            ActivityManager activityManager = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            ActivityManager.MemoryInfo memoryInfo = new ActivityManager.MemoryInfo();
            if (activityManager != null) activityManager.getMemoryInfo(memoryInfo);
            long totalMb = memoryInfo.totalMem > 0 ? memoryInfo.totalMem / (1024L * 1024L) : 0;
            long availableMb = memoryInfo.availMem > 0 ? memoryInfo.availMem / (1024L * 1024L) : 0;
            put(memory, "total_mb", totalMb > 0 ? totalMb : JSONObject.NULL);
            put(memory, "used_mb", totalMb > 0 ? Math.max(0, totalMb - availableMb) : JSONObject.NULL);
            put(memory, "available_mb", availableMb > 0 ? availableMb : JSONObject.NULL);

            BatteryManager batteryManager = (BatteryManager) context.getSystemService(Context.BATTERY_SERVICE);
            int level = batteryManager == null ? -1
                    : batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
            put(battery, "level", level >= 0 && level <= 100 ? String.valueOf(level) : "N/A");
            Intent batteryIntent = context.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            int batteryTemp = batteryIntent == null ? Integer.MIN_VALUE
                    : batteryIntent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Integer.MIN_VALUE);
            put(battery, "temperature_raw", batteryTemp == Integer.MIN_VALUE ? "N/A" : String.valueOf(batteryTemp));

            DisplayManager displayManager = (DisplayManager) context.getSystemService(Context.DISPLAY_SERVICE);
            Display defaultDisplay = displayManager == null ? null : displayManager.getDisplay(Display.DEFAULT_DISPLAY);
            float refreshRate = defaultDisplay == null ? 0f : defaultDisplay.getRefreshRate();
            put(display, "refresh_rate_hz", refreshRate > 0
                    ? String.format(Locale.US, "%.1f", refreshRate) : "N/A");

            put(gpu, "utilization", "N/A");
            put(gpu, "frequency", "N/A");

            put(fps, "value", JSONObject.NULL);
            put(fps, "frame_time_ms", JSONObject.NULL);
            put(fps, "package", JSONObject.NULL);
            put(fps, "source", "normal-api");
            put(fps, "note", "Android public APIs do not expose live FPS for other apps or games");

            // The public thermal API reports a severity level, not a raw sensor temperature.
            // Keep this array empty rather than presenting a severity code as degrees.

            put(root, "cpu", cpu);
            put(root, "gpu", gpu);
            put(root, "memory", memory);
            put(root, "battery", battery);
            put(root, "display", display);
            put(root, "fps", fps);
            put(root, "thermal", thermal);
            return new RootShell.Result(0, root.toString());
        } catch (Exception e) {
            return new RootShell.Result(1, "Normal telemetry failed: " + e.getMessage());
        }
    }

    private static long[] readCpuCounters() {
        try (BufferedReader reader = new BufferedReader(new FileReader("/proc/stat"))) {
            String line = reader.readLine();
            if (line == null || !line.startsWith("cpu ")) return null;
            String[] values = line.trim().split("\\s+");
            long total = 0;
            for (int i = 1; i < values.length; i++) total += Long.parseLong(values[i]);
            long idle = Long.parseLong(values[4]) + (values.length > 5 ? Long.parseLong(values[5]) : 0);
            return new long[]{total, idle};
        } catch (Exception ignored) { return null; }
    }

    private static String firstReadable(String[] paths) {
        for (String path : paths) {
            try (BufferedReader reader = new BufferedReader(new FileReader(path))) {
                String value = reader.readLine();
                if (value != null && !value.trim().isEmpty()) return value.trim();
            } catch (IOException ignored) { }
        }
        return "N/A";
    }

    private static void put(JSONObject object, String key, Object value) throws JSONException {
        object.put(key, value == null ? JSONObject.NULL : value);
    }
}
