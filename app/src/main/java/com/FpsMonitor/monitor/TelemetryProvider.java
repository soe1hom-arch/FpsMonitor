package com.FpsMonitor;

import android.content.Context;

final class TelemetryProvider {
    static final String MODE_NORMAL = "normal";
    static final String MODE_SHIZUKU = "shizuku";
    static final String MODE_ROOT = "root";

    private TelemetryProvider() {}

    static RootShell.Result collect(Context context, String mode) {
        if (MODE_NORMAL.equals(mode)) return NormalTelemetry.collect(context);

        RootShell.Result result;
        if (MODE_ROOT.equals(mode)) {
            result = RootShell.runAsRoot(TelemetryCommand.build(System.nanoTime()));
        } else if (MODE_SHIZUKU.equals(mode)) {
            result = ShizukuAccess.collect();
        } else {
            return new RootShell.Result(2, "Unknown telemetry access mode");
        }

        // Read screen refresh rate with the public Android API for every mode.
        // Do not parse a random "xx Hz" token from dumpsys display.
        return attachDisplayInfo(context, result);
    }

    private static RootShell.Result attachDisplayInfo(Context context, RootShell.Result result) {
        if (result == null || !result.ok()) return result;
        try {
            org.json.JSONObject root = new org.json.JSONObject(result.output);
            root.put("display", NormalTelemetry.readDisplayInfo(context));
            return new RootShell.Result(0, root.toString());
        } catch (Exception e) {
            // Do not discard otherwise valid CPU/GPU/FPS telemetry if display metadata fails.
            return result;
        }
    }

    static String modeLabel(String mode) {
        if (MODE_ROOT.equals(mode)) return "ROOT";
        if (MODE_SHIZUKU.equals(mode)) return "SHIZUKU";
        return "NORMAL";
    }
}
