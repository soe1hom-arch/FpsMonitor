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

    private TelemetryProvider() {}

    static RootShell.Result collect(Context context, String mode) {
        String normalizedMode = normalizeMode(mode);

        if (MODE_NORMAL.equals(normalizedMode)) {
            return NormalTelemetry.collect(context);
        }

        RootShell.Result result;
        if (MODE_ROOT.equals(normalizedMode)) {
            long nowNs = Math.max(0L, System.nanoTime());
            result = RootShell.runAsRoot(TelemetryCommand.build(nowNs));
        } else if (MODE_SHIZUKU.equals(normalizedMode)) {
            result = ShizukuAccess.collect();
        } else {
            return new RootShell.Result(2, "Unknown telemetry access mode: " + mode);
        }

        // Read screen refresh rate with the public Android API for every mode.
        // Do not parse a random "xx Hz" token from dumpsys display.
        return attachDisplayInfo(context, result);
    }

    private static String normalizeMode(String mode) {
        if (mode == null) {
            return MODE_NORMAL;
        }
        String trimmed = mode.trim().toLowerCase(Locale.ROOT);
        if (MODE_ROOT.equals(trimmed) || MODE_SHIZUKU.equals(trimmed) || MODE_NORMAL.equals(trimmed)) {
            return trimmed;
        }
        return trimmed;
    }

    private static RootShell.Result attachDisplayInfo(Context context, RootShell.Result result) {
        if (result == null || !result.ok() || context == null) {
            return result;
        }

        String raw = result.output == null ? "" : result.output.trim();
        if (raw.isEmpty()) {
            return result;
        }

        try {
            JSONObject root = new JSONObject(raw);
            JSONObject displayInfo = NormalTelemetry.readDisplayInfo(context);
            if (displayInfo != null) {
                root.put("display", displayInfo);
            }
            return new RootShell.Result(result.code, root.toString());
        } catch (Exception e) {
            Log.w(TAG, "Failed to attach display info; keeping raw telemetry output", e);
            // Do not discard otherwise valid CPU/GPU/FPS telemetry if display metadata fails.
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
