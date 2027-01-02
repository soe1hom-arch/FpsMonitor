package com.FpsMonitor;

import android.content.Context;
import android.util.Log;

import org.json.JSONObject;

import java.util.Locale;

final class TelemetryProvider {
    static final String MODE_NORMAL = "normal";
    static final String MODE_SHIZUKU = "shizuku";
    static final String MODE_ROOT = "root";

    private static final String TAG = "TelemetryProvider";
    private static boolean frameStatsInitialized;
    private static String frameStatsMode = "";
    private static long frameStatsLastAttemptMs;

    private TelemetryProvider() {}

    /** Starts a fresh SurfaceFlinger TimeStats capture once per HUD session. */
    static synchronized void resetFrameStatsSession() {
        frameStatsInitialized = false;
        frameStatsMode = "";
        frameStatsLastAttemptMs = 0L;
    }

    private static synchronized void ensureFrameStatsStarted(String mode) {
        long now = System.currentTimeMillis();
        if (MODE_NORMAL.equals(mode) || (frameStatsInitialized && mode.equals(frameStatsMode))) return;
        if (mode.equals(frameStatsMode) && now - frameStatsLastAttemptMs < 15000L) return;
        frameStatsMode = mode;
        frameStatsLastAttemptMs = now;
        RootShell.Result result = MODE_ROOT.equals(mode)
                ? RootShell.runAsRoot("dumpsys SurfaceFlinger --timestats -clear -enable")
                : ShizukuAccess.prepareFrameStats();
        if (result != null && result.ok()) {
            frameStatsInitialized = true;
            frameStatsMode = mode;
            Log.i(TAG, "SurfaceFlinger TimeStats capture started for " + mode);
        } else {
            String reason = result == null ? "no result" : result.diagnostic();
            Log.w(TAG, "Unable to initialize SurfaceFlinger TimeStats: " + reason);
        }
    }

    static RootShell.Result collect(Context context, String mode) {
        String normalizedMode = normalizeMode(mode);

        if (MODE_NORMAL.equals(normalizedMode)) {
            return NormalTelemetry.collect(context);
        }

        ensureFrameStatsStarted(normalizedMode);

        RootShell.Result result;
        if (MODE_ROOT.equals(normalizedMode)) {
            long nowNs = Math.max(0L, System.nanoTime());
            result = RootShell.runAsRoot(TelemetryCommand.build(nowNs));
        } else if (MODE_SHIZUKU.equals(normalizedMode)) {
            result = ShizukuAccess.collect();
        } else {
            return new RootShell.Result(2, "Unknown telemetry access mode: " + mode);
        }

        return attachDisplayInfo(context, result);
    }

    private static String normalizeMode(String mode) {
        if (mode == null) return MODE_NORMAL;
        String trimmed = mode.trim().toLowerCase(Locale.ROOT);
        if (MODE_ROOT.equals(trimmed) || MODE_SHIZUKU.equals(trimmed) || MODE_NORMAL.equals(trimmed)) {
            return trimmed;
        }
        return trimmed;
    }

    private static RootShell.Result attachDisplayInfo(Context context, RootShell.Result result) {
        if (result == null || !result.ok() || context == null) return result;

        String raw = result.output == null ? "" : result.output.trim();
        if (raw.isEmpty()) return result;

        try {
            JSONObject root = new JSONObject(raw);
            JSONObject displayInfo = NormalTelemetry.readDisplayInfo(context);
            if (displayInfo != null) {
                JSONObject shellDisplay = root.optJSONObject("display");
                if (shellDisplay != null) {
                    java.util.Iterator<String> keys = shellDisplay.keys();
                    while (keys.hasNext()) {
                        String key = keys.next();
                        Object current = displayInfo.opt(key);
                        Object incoming = shellDisplay.opt(key);
                        boolean emptyCurrent = current == null || current == JSONObject.NULL
                                || "N/A".equals(String.valueOf(current))
                                || (key.endsWith("_source") && String.valueOf(current).startsWith("unavailable"));
                        if (!displayInfo.has(key) || emptyCurrent) {
                            displayInfo.put(key, incoming);
                        }
                    }
                }
                root.put("display", displayInfo);
            }
            return new RootShell.Result(result.code, root.toString());
        } catch (Exception e) {
            Log.w(TAG, "Failed to attach display info; keeping raw telemetry output", e);
            return result;
        }
    }

    static String modeLabel(String mode) {
        String normalized = normalizeMode(mode);
        if (MODE_ROOT.equals(normalized)) return "ROOT";
        if (MODE_SHIZUKU.equals(normalized)) return "SHIZUKU";
        return "NORMAL";
    }
}