package com.FpsMonitor;

import android.content.Context;

final class TelemetryProvider {
    static final String MODE_NORMAL = "normal";
    static final String MODE_SHIZUKU = "shizuku";
    static final String MODE_ROOT = "root";

    private TelemetryProvider() {}

    static RootShell.Result collect(Context context, String mode) {
        if (MODE_NORMAL.equals(mode)) return NormalTelemetry.collect(context);
        if (MODE_ROOT.equals(mode)) return RootShell.runAsRoot(TelemetryCommand.build(System.nanoTime()));
        if (MODE_SHIZUKU.equals(mode)) return ShizukuAccess.collect();
        return new RootShell.Result(2, "Unknown telemetry access mode");
    }

    static String modeLabel(String mode) {
        if (MODE_ROOT.equals(mode)) return "ROOT";
        if (MODE_SHIZUKU.equals(mode)) return "SHIZUKU";
        return "NORMAL";
    }
}
