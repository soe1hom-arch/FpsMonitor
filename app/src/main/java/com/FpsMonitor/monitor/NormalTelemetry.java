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
import java.util.HashMap;
import java.util.Map;

/** Public-API telemetry path. It intentionally does not pretend display Hz is game FPS. */
final class NormalTelemetry {
    private static long previousTotal = -1;
    private static long previousIdle = -1;
    private static final Map<String, long[]> previousCoreCounters = new HashMap<>();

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
            put(cpu, "cores", readCpuCoreStats());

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

            display = readDisplayInfo(context);

            put(gpu, "utilization", "N/A");
            put(gpu, "utilization_source", "not exposed by public Android APIs");
            put(gpu, "frequency", "N/A");
            put(gpu, "max_frequency", "N/A");
            put(gpu, "vendor", "N/A");

            put(fps, "value", JSONObject.NULL);
            put(fps, "frame_time_ms", JSONObject.NULL);
            put(fps, "package", JSONObject.NULL);
            put(fps, "source", "normal-api");
            put(fps, "note", "Normal mode shows screen Hz; game FPS needs ROOT or Shizuku.");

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

    static JSONObject readDisplayInfo(Context context) throws JSONException {
        JSONObject displayInfo = new JSONObject();
        DisplayManager displayManager = (DisplayManager) context.getSystemService(Context.DISPLAY_SERVICE);
        Display defaultDisplay = displayManager == null
                ? null : displayManager.getDisplay(Display.DEFAULT_DISPLAY);

        float refreshRate = 0f;
        int modeId = -1;
        int width = 0;
        int height = 0;

        if (defaultDisplay != null) {
            Display.Mode activeMode = defaultDisplay.getMode();
            if (activeMode != null) {
                refreshRate = activeMode.getRefreshRate();
                modeId = activeMode.getModeId();
                width = activeMode.getPhysicalWidth();
                height = activeMode.getPhysicalHeight();
            }
            if (!(refreshRate > 0f)) {
                refreshRate = defaultDisplay.getRefreshRate();
            }
        }

        Object refreshValue = refreshRate > 0f && !Float.isNaN(refreshRate)
                && !Float.isInfinite(refreshRate)
                ? Double.valueOf(Math.round(refreshRate * 10.0) / 10.0)
                : JSONObject.NULL;

        put(displayInfo, "refresh_rate_hz", refreshValue);
        put(displayInfo, "screen_refresh_rate_hz", refreshValue);
        put(displayInfo, "mode_id", modeId >= 0 ? modeId : JSONObject.NULL);
        put(displayInfo, "width_px", width > 0 ? width : JSONObject.NULL);
        put(displayInfo, "height_px", height > 0 ? height : JSONObject.NULL);
        put(displayInfo, "refresh_rate_source", "Android Display API (active Display.Mode)");
        put(displayInfo, "refresh_rate_note", "Display refresh rate in Hz; not game-rendered FPS");
        String measured = firstReadable(new String[]{
                "/sys/class/drm/sde-crtc-0/measured_fps",
                "/sys/devices/virtual/graphics/fb0/measured_fps"});
        Double measuredValue = parsePositiveDouble(measured, 1000.0);
        put(displayInfo, "measured_fps", measuredValue == null ? JSONObject.NULL : measuredValue);
        put(displayInfo, "measured_fps_source", measuredValue == null
                ? "unavailable (vendor node not readable)" : "vendor measured_fps sysfs");
        return displayInfo;
    }

    private static long[] readCpuCounters() {
        try (BufferedReader reader = new BufferedReader(new FileReader("/proc/stat"))) {
            String line = reader.readLine();
            if (line == null || !line.startsWith("cpu ")) return null;
            String[] values = line.trim().split("\\s+");
            long total = 0;
            // values[0]="cpu", [1]=user..[8]=steal, [9]=guest, [10]=guest_nice
            // user includes guest, nice includes guest_nice — do not double-count.
            for (int i = 1; i < values.length && i <= 8; i++) {
                total += Long.parseLong(values[i]);
            }
            long idle = Long.parseLong(values[4]);
            if (values.length > 5) idle += Long.parseLong(values[5]);
            return new long[]{total, idle};
        } catch (Exception ignored) { return null; }
    }

    private static JSONArray readCpuCoreStats() throws JSONException {
        JSONArray result = new JSONArray();
        Map<String, long[]> current = new HashMap<>();
        try (BufferedReader reader = new BufferedReader(new FileReader("/proc/stat"))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (!line.matches("cpu[0-9]+\\s+.*")) continue;
                String[] fields = line.trim().split("\\s+");
                if (fields.length < 5) continue;
                long total = 0;
                int limit = Math.min(fields.length - 1, 8);
                for (int i = 1; i <= limit; i++) total += Long.parseLong(fields[i]);
                long idle = Long.parseLong(fields[4]);
                if (fields.length > 5) idle += Long.parseLong(fields[5]);
                current.put(fields[0], new long[]{total, idle});
            }
        } catch (Exception ignored) {
            return result;
        }

        synchronized (previousCoreCounters) {
            for (Map.Entry<String, long[]> entry : current.entrySet()) {
                String id = entry.getKey();
                long[] now = entry.getValue();
                long[] previous = previousCoreCounters.get(id);
                JSONObject core = new JSONObject();
                put(core, "id", id);
                Object usage = JSONObject.NULL;
                if (previous != null) {
                    long dt = now[0] - previous[0];
                    long di = now[1] - previous[1];
                    if (dt > 0) usage = Math.max(0, Math.min(100,
                            Math.round((dt - di) * 100.0 / dt)));
                }
                put(core, "usage_percent", usage);
                String base = "/sys/devices/system/cpu/" + id + "/cpufreq/";
                String index = id.substring(3);
                put(core, "frequency_khz", firstReadable(new String[]{base + "scaling_cur_freq",
                        "/sys/devices/system/cpu/cpufreq/policy" + index + "/scaling_cur_freq"}));
                put(core, "max_frequency_khz", firstReadable(new String[]{base + "cpuinfo_max_freq",
                        base + "scaling_max_freq"}));
                put(core, "governor", firstReadable(new String[]{base + "scaling_governor"}));
                String online = firstReadable(new String[]{"/sys/devices/system/cpu/" + id + "/online"});
                put(core, "online", "N/A".equals(online) ? "1" : online);
                result.put(core);
            }
            previousCoreCounters.clear();
            previousCoreCounters.putAll(current);
        }
        return result;
    }

    private static Double parsePositiveDouble(String value, double upperBound) {
        if (value == null || value.trim().isEmpty() || "N/A".equals(value)) return null;
        try {
            double parsed = Double.parseDouble(value.trim());
            return parsed > 0 && parsed < upperBound && !Double.isInfinite(parsed)
                    && !Double.isNaN(parsed) ? parsed : null;
        } catch (NumberFormatException ignored) {
            return null;
        }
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