package com.FpsMonitor;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.provider.Settings;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

public class SettingsActivity extends Activity {
    private static final int BG = Color.rgb(8, 15, 27);
    private static final int SURFACE = Color.rgb(17, 28, 44);
    private static final int SURFACE_2 = Color.rgb(22, 36, 54);
    private static final int MINT = Color.rgb(102, 232, 194);
    private static final int WHITE = Color.rgb(238, 245, 250);
    private static final int MUTED = Color.rgb(151, 169, 188);

    private SharedPreferences prefs;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        prefs = getSharedPreferences("fpsmonitor", MODE_PRIVATE);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG);
        scroll.setFillViewport(true);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(20), dp(22), dp(20), dp(30));
        scroll.addView(page);
        setContentView(scroll);

        page.addView(label("FLOATING HUD", 24, WHITE, true));
        page.addView(label("Choose the information and the space used by the overlay.", 12, MUTED, false));
        space(page, 20);

        page.addView(section("MAIN METRICS", "Pick the values that matter while gaming."));
        space(page, 9);
        LinearLayout mainMetrics = card();
        page.addView(mainMetrics);
        toggle(mainMetrics, "Game FPS", "hud_fps", true,
                "Measured from game frame presentation data; requires a supported ROOT or Shizuku session.");
        toggle(mainMetrics, "CPU usage", "hud_cpu", true, null);
        toggle(mainMetrics, "GPU utilization", "hud_gpu", true, null);
        toggle(mainMetrics, "RAM usage", "hud_ram", true, null);
        toggle(mainMetrics, "Battery level", "hud_battery", true, null);

        space(page, 17);
        page.addView(section("SYSTEM DETAILS", "Additional telemetry can be hidden to keep the HUD compact."));
        space(page, 9);
        LinearLayout details = card();
        page.addView(details);
        toggle(details, "Thermal sensor", "hud_thermal", false, "Sensor labels depend on the device kernel.");
        toggle(details, "Screen refresh rate", "hud_hz", true, "Screen Hz is not the same as game FPS.");
        toggle(details, "CPU frequency", "hud_cpu_freq", false, null);
        toggle(details, "GPU clock", "hud_gpu_freq", false, null);
        toggle(details, "GPU vendor", "hud_gpu_vendor", false, null);
        toggle(details, "Display measured FPS", "hud_display_fps", false,
                "This is a display-wide counter where exposed by the vendor, not isolated game FPS.");
        toggle(details, "Per-core CPU load", "hud_cores", false, null);
        toggle(details, "Frame time", "hud_refresh_note", false, null);
        toggle(details, "Telemetry status", "hud_status", false, null);

        space(page, 17);
        page.addView(section("PANEL SIZE", "Resize from the HUD handle or set exact starting dimensions here."));
        space(page, 9);
        LinearLayout sizes = card();
        page.addView(sizes);
        addSlider(sizes, "Width", "hud_width", 160, 480, 252, " dp");
        addSlider(sizes, "Height", "hud_height", 180, 680, 390, " dp");

        space(page, 17);
        page.addView(section("APPEARANCE", "Keeps the original FpsMonitor glass palette."));
        space(page, 9);
        LinearLayout appearance = card();
        page.addView(appearance);
        addSlider(appearance, "Panel opacity", "hud_opacity", 65, 100, 100, "%");

        space(page, 17);
        page.addView(section("POSITION & CONTROL", "Move the HUD by dragging its top bar. Resize from the bottom-right handle."));
        space(page, 9);
        LinearLayout controls = card();
        page.addView(controls);
        TextView reset = button("RESET FLOATING POSITION", SURFACE_2, WHITE);
        controls.addView(reset, match());
        reset.setOnClickListener(v -> {
            prefs.edit().putInt("hud_x", 14).putInt("hud_y", 130).apply();
            toast("Floating position reset. Apply settings to update the active HUD.");
        });
        space(controls, 9);
        TextView overlayPermission = button("OVERLAY PERMISSION", SURFACE_2, MINT);
        controls.addView(overlayPermission, match());
        overlayPermission.setOnClickListener(v -> {
            if (android.os.Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(this)) {
                try {
                    startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:" + getPackageName())));
                } catch (Exception e) { toast("Unable to open overlay permission settings."); }
            } else toast("Overlay permission is already granted.");
        });

        space(page, 19);
        TextView apply = button("APPLY SETTINGS", MINT, BG);
        page.addView(apply, match());
        apply.setOnClickListener(v -> {
            refreshRunningOverlay();
            finish();
        });
        space(page, 9);
        TextView back = button("BACK TO DASHBOARD", SURFACE_2, WHITE);
        page.addView(back, match());
        back.setOnClickListener(v -> finish());
    }

    private void toggle(LinearLayout parent, String title, String key, boolean defaultValue, String description) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(7), 0, dp(7));
        LinearLayout textColumn = new LinearLayout(this);
        textColumn.setOrientation(LinearLayout.VERTICAL);
        textColumn.addView(label(title, 13, WHITE, true));
        if (description != null) {
            TextView detail = label(description, 10, MUTED, false);
            detail.setPadding(0, dp(3), dp(8), 0);
            textColumn.addView(detail);
        }
        row.addView(textColumn, new LinearLayout.LayoutParams(0, -2, 1));
        Switch control = new Switch(this);
        control.setChecked(prefs.getBoolean(key, defaultValue));
        control.setOnCheckedChangeListener((button, checked) -> prefs.edit().putBoolean(key, checked).apply());
        row.addView(control);
        parent.addView(row);
        divider(parent);
    }

    private void addSlider(LinearLayout parent, String title, String key,
                           int min, int max, int defaultValue, String suffix) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(8), 0, dp(8));
        LinearLayout heading = new LinearLayout(this);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = label(title, 13, WHITE, true);
        TextView value = label("", 13, MINT, true);
        heading.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        heading.addView(value);
        box.addView(heading);
        SeekBar seek = new SeekBar(this);
        seek.setMax(max - min);
        int initial = clamp(prefs.getInt(key, defaultValue), min, max);
        seek.setProgress(initial - min);
        seek.setProgressTintList(android.content.res.ColorStateList.valueOf(MINT));
        seek.setThumbTintList(android.content.res.ColorStateList.valueOf(MINT));
        value.setText(initial + suffix);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onStartTrackingTouch(SeekBar bar) { }
            @Override public void onStopTrackingTouch(SeekBar bar) { }
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                int current = min + progress;
                value.setText(current + suffix);
                if (fromUser) prefs.edit().putInt(key, current).apply();
            }
        });
        box.addView(seek);
        parent.addView(box);
        divider(parent);
    }

    private void refreshRunningOverlay() {
        ActivityManager manager = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
        boolean running = false;
        if (manager != null) {
            for (ActivityManager.RunningServiceInfo item : manager.getRunningServices(Integer.MAX_VALUE)) {
                if (OverlayService.class.getName().equals(item.service.getClassName())) {
                    running = true;
                    break;
                }
            }
        }
        if (running) {
            startService(new Intent(this, OverlayService.class).setAction(OverlayService.ACTION_REFRESH_SETTINGS));
            toast("HUD settings applied.");
        } else toast("Settings saved. Start the HUD to use them.");
    }

    private LinearLayout section(String title, String subtitle) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(label(title, 10, MINT, true));
        box.addView(label(subtitle, 11, MUTED, false));
        return box;
    }

    private LinearLayout card() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(9), dp(16), dp(9));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(SURFACE);
        bg.setCornerRadius(dp(18));
        bg.setStroke(dp(1), 0x3345CDAF);
        box.setBackground(bg);
        return box;
    }

    private TextView button(String title, int color, int textColor) {
        TextView view = label(title, 11, textColor, true);
        view.setGravity(Gravity.CENTER);
        view.setPadding(dp(12), dp(15), dp(12), dp(15));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dp(14));
        view.setBackground(bg);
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

    private void divider(LinearLayout parent) {
        View line = new View(this);
        line.setBackgroundColor(0x223F6680);
        parent.addView(line, new LinearLayout.LayoutParams(-1, dp(1)));
    }

    private void space(LinearLayout parent, int height) {
        View spacer = new View(this);
        parent.addView(spacer, new LinearLayout.LayoutParams(1, dp(height)));
    }

    private LinearLayout.LayoutParams match() { return new LinearLayout.LayoutParams(-1, -2); }
    private int clamp(int value, int min, int max) { return Math.max(min, Math.min(max, value)); }
    private int dp(float value) { return (int) (value * getResources().getDisplayMetrics().density + 0.5f); }
    private void toast(String message) { android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_SHORT).show(); }
}
