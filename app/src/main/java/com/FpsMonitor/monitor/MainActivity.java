package com.FpsMonitor;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import rikka.shizuku.Shizuku;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private static final int REQ_OVERLAY = 4101;
    private static final int REQ_NOTIFICATIONS = 4102;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private TextView selectedModeValue, providerStatusValue, overlayValue, statusText;
    private TextView connectButton, startButton, stopButton;
    private TextView normalModeButton, shizukuModeButton, rootModeButton;
    private boolean startAfterPermission = false;
    private boolean startAfterShizukuPermission = false;
    // FIX: cache status root supaya tidak hilang saat onResume/refresh
    private Boolean lastRootGranted = null;

    private final int bg = Color.rgb(8, 15, 27);
    private final int surface = Color.rgb(17, 28, 44);
    private final int surface2 = Color.rgb(22, 36, 54);
    private final int mint = Color.rgb(102, 232, 194);
    private final int white = Color.rgb(238, 245, 250);
    private final int muted = Color.rgb(151, 169, 188);
    private final int blue = Color.rgb(117, 180, 255);

    private final Shizuku.OnBinderReceivedListener shizukuBinderReceivedListener =
            () -> runOnUiThread(() -> refreshState(true));
    private final Shizuku.OnBinderDeadListener shizukuBinderDeadListener =
            () -> runOnUiThread(() -> refreshState(true));

    private final Shizuku.OnRequestPermissionResultListener shizukuPermissionListener = (requestCode, grantResult) -> {
        if (requestCode != ShizukuAccess.REQUEST_CODE) return;
        if (grantResult == PackageManager.PERMISSION_GRANTED) {
            setStatus("SHIZUKU PERMISSION GRANTED", mint);
            if (startAfterShizukuPermission) {
                startAfterShizukuPermission = false;
                activateSelectedMode(true);
            } else {
                activateSelectedMode(false);
            }
        } else {
            startAfterShizukuPermission = false;
            setStatus("SHIZUKU PERMISSION DENIED", 0xFFFF9A9A);
            refreshState(true);
        }
    };

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(bg);
        getWindow().setNavigationBarColor(bg);
        getWindow().getDecorView().setSystemUiVisibility(0);
        Shizuku.addBinderReceivedListenerSticky(shizukuBinderReceivedListener);
        Shizuku.addBinderDeadListener(shizukuBinderDeadListener);
        Shizuku.addRequestPermissionResultListener(shizukuPermissionListener);
        buildUi();
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIFICATIONS);
        }
        refreshState(true);
        setStatus("READY • Choose an access mode", muted);
    }

    @Override protected void onResume() {
        super.onResume();
        if (startAfterPermission && overlayAllowed()) {
            startAfterPermission = false;
            activateSelectedMode(true);
        }
        refreshState(true);
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(bg);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(20), dp(18), dp(20), dp(28));
        scroll.addView(page);
        setContentView(scroll);

        LinearLayout brandRow = row();
        TextView mark = text("GP", 17, mint, true);
        mark.setGravity(Gravity.CENTER);
        mark.setBackground(round(mint, 16, 0, Color.TRANSPARENT));
        mark.setTextColor(bg);
        brandRow.addView(mark, new LinearLayout.LayoutParams(dp(44), dp(44)));
        LinearLayout brandText = new LinearLayout(this);
        brandText.setOrientation(LinearLayout.VERTICAL);
        brandText.setPadding(dp(12), 0, 0, 0);
        brandText.addView(text("FpsMonitor", 19, white, true));
        brandText.addView(text("PERFORMANCE CONTROL CENTER", 9, muted, true));
        brandRow.addView(brandText, new LinearLayout.LayoutParams(0, -2, 1));
        TextView version = text("APP ONLY • 1.1.2", 9, mint, true);
        version.setPadding(dp(10), dp(8), dp(10), dp(8));
        version.setBackground(round(0x332FE1B4, 30, 1, 0x6645CDAF));
        brandRow.addView(version);
        page.addView(brandRow);
        addSpace(page, 24);

        LinearLayout hero = cardContainer();
        hero.setBackground(gradient(new int[]{0xFF142A3A, 0xFF111D30}, 24, 1, 0x5547D8B5));
        hero.addView(text("YOUR GAME. YOUR METRICS.", 10, mint, true));
        addSpace(hero, 10);
        hero.addView(text("Real-time performance,\non top of your game.", 27, white, true));
        addSpace(hero, 10);
        hero.addView(text("One APK with Normal, Shizuku and direct Root access. No Magisk module installation is required.", 13, muted, false));
        addSpace(hero, 18);
        LinearLayout chips = row();
        chips.addView(chip("NO MODULE", blue));
        chips.addView(chip("FPS HUD", mint), new LinearLayout.LayoutParams(-2, -2));
        chips.addView(chip("3 ACCESS MODES", muted));
        hero.addView(chips);
        page.addView(hero);

        addSpace(page, 14);
        LinearLayout navigation = row();
        TextView settingsNav = actionButton("HUD SETTINGS", surface2, mint);
        settingsNav.setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));
        TextView developerNav = actionButton("DEVELOPER", surface2, white);
        developerNav.setOnClickListener(v -> startActivity(new Intent(this, DeveloperActivity.class)));
        LinearLayout.LayoutParams navLp = new LinearLayout.LayoutParams(0, dp(50), 1);
        navLp.rightMargin = dp(5);
        navigation.addView(settingsNav, navLp);
        LinearLayout.LayoutParams navLp2 = new LinearLayout.LayoutParams(0, dp(50), 1);
        navLp2.leftMargin = dp(5);
        navigation.addView(developerNav, navLp2);
        page.addView(navigation);

        addSpace(page, 18);
        page.addView(sectionTitle("ACCESS MODE", "Choose how FpsMonitor reads system telemetry"));
        addSpace(page, 10);
        LinearLayout modes = row();
        normalModeButton = modeButton("NORMAL", TelemetryProvider.MODE_NORMAL);
        shizukuModeButton = modeButton("SHIZUKU", TelemetryProvider.MODE_SHIZUKU);
        rootModeButton = modeButton("ROOT", TelemetryProvider.MODE_ROOT);
        LinearLayout.LayoutParams modeLp = new LinearLayout.LayoutParams(0, dp(48), 1);
        modeLp.rightMargin = dp(5);
        modes.addView(normalModeButton, modeLp);
        LinearLayout.LayoutParams modeLp2 = new LinearLayout.LayoutParams(0, dp(48), 1);
        modeLp2.leftMargin = dp(3); modeLp2.rightMargin = dp(3);
        modes.addView(shizukuModeButton, modeLp2);
        LinearLayout.LayoutParams modeLp3 = new LinearLayout.LayoutParams(0, dp(48), 1);
        modeLp3.leftMargin = dp(5);
        modes.addView(rootModeButton, modeLp3);
        page.addView(modes);

        addSpace(page, 18);
        page.addView(sectionTitle("SYSTEM STATUS", "Selected provider and required permissions"));
        addSpace(page, 10);
        LinearLayout statusCard = cardContainer();
        selectedModeValue = statusLine(statusCard, "Selected access mode", "Normal");
        providerStatusValue = statusLine(statusCard, "Provider status", "Ready");
        overlayValue = statusLine(statusCard, "Overlay permission", overlayAllowed() ? "Granted" : "Not granted");
        page.addView(statusCard);

        addSpace(page, 20);
        page.addView(sectionTitle("QUICK ACTIONS", "Connect the selected provider or start the HUD"));
        addSpace(page, 10);
        connectButton = actionButton("CONNECT SELECTED MODE", mint, bg);
        connectButton.setOnClickListener(v -> activateSelectedMode(false));
        page.addView(connectButton, matchWrap());
        addSpace(page, 10);
        LinearLayout actions = row();
        startButton = actionButton("START FLOATING HUD", blue, bg);
        startButton.setOnClickListener(v -> activateSelectedMode(true));
        stopButton = actionButton("STOP HUD", 0xFF26374A, white);
        stopButton.setOnClickListener(v -> stopOverlay());
        LinearLayout.LayoutParams half = new LinearLayout.LayoutParams(0, dp(54), 1);
        half.rightMargin = dp(6);
        actions.addView(startButton, half);
        LinearLayout.LayoutParams half2 = new LinearLayout.LayoutParams(0, dp(54), 1);
        half2.leftMargin = dp(6);
        actions.addView(stopButton, half2);
        page.addView(actions);
        addSpace(page, 10);
        TextView refresh = actionButton("REFRESH STATUS", surface2, white);
        refresh.setOnClickListener(v -> {
            // FIX: manual refresh → cek ulang status root
            lastRootGranted = null;
            refreshState(false);
        });
        page.addView(refresh, matchWrap());

        addSpace(page, 20);
        page.addView(sectionTitle("FLOATING HUD FEATURES", "Designed for gameplay"));
        addSpace(page, 10);
        LinearLayout featureCard = cardContainer();
        featureCard.addView(feature("01", "Game FPS & screen Hz", "Game FPS uses real frame data when available; the active screen refresh rate is shown in all three access modes."));
        featureCard.addView(feature("02", "CPU, GPU & memory", "Public Android metrics in Normal mode; additional readable system data in Shizuku / Root mode."));
        featureCard.addView(feature("03", "Move, minimize, close", "Drag the glass panel away from controls; collapse it to a compact pill."));
        featureCard.addView(feature("04", "One APK, no module", "The collector runs directly from the app. Root and Shizuku are optional access providers."));
        page.addView(featureCard);

        addSpace(page, 18);
        LinearLayout note = cardContainer();
        note.setBackground(round(0xFF111D2B, 18, 1, 0x553D5872));
        note.addView(text("FPS ACCURACY", 10, blue, true));
        addSpace(note, 6);
        note.addView(text("Normal mode can read the active screen refresh rate (Hz), but Android public APIs do not expose another app's rendered game FPS. Use Shizuku or Root for best-effort SurfaceFlinger game-frame data. Screen Hz and game FPS are different measurements.", 12, muted, false));
        page.addView(note);

        addSpace(page, 16);
        statusText = text("READY • FpsMonitor is standing by", 11, muted, false);
        statusText.setGravity(Gravity.CENTER);
        page.addView(statusText);
        updateModeButtons();
    }

    private TextView modeButton(String label, String mode) {
        TextView button = actionButton(label, surface2, white);
        button.setMinHeight(dp(48));
        button.setOnClickListener(v -> selectMode(mode));
        return button;
    }

    private void selectMode(String mode) {
        // FIX: reset cached root status saat user pilih mode
        lastRootGranted = null;
        getSharedPreferences("fpsmonitor", MODE_PRIVATE).edit().putString("access_mode", mode).apply();
        updateModeButtons();
        refreshState(true);
        setStatus(TelemetryProvider.modeLabel(mode) + " MODE SELECTED", mint);
    }

    private String selectedMode() {
        return getSharedPreferences("fpsmonitor", MODE_PRIVATE)
                .getString("access_mode", TelemetryProvider.MODE_NORMAL);
    }

    private void updateModeButtons() {
        if (normalModeButton == null) return;
        String selected = selectedMode();
        styleModeButton(normalModeButton, TelemetryProvider.MODE_NORMAL.equals(selected));
        styleModeButton(shizukuModeButton, TelemetryProvider.MODE_SHIZUKU.equals(selected));
        styleModeButton(rootModeButton, TelemetryProvider.MODE_ROOT.equals(selected));
    }

    private void styleModeButton(TextView button, boolean selected) {
        button.setTextColor(selected ? bg : white);
        button.setBackground(round(selected ? mint : surface2, 14, 1, selected ? 0xFF9AF0D6 : 0x334C657C));
    }

    private void refreshState(boolean quiet) {
        if (selectedModeValue == null) return;
        String mode = selectedMode();
        selectedModeValue.setText(TelemetryProvider.modeLabel(mode));
        selectedModeValue.setTextColor(mint);
        if (TelemetryProvider.MODE_NORMAL.equals(mode)) {
            providerStatusValue.setText("Android public APIs ready");
            providerStatusValue.setTextColor(mint);
        } else if (TelemetryProvider.MODE_SHIZUKU.equals(mode)) {
            boolean running = ShizukuAccess.isRunning();
            boolean permitted = running && ShizukuAccess.hasPermission();
            if (permitted) {
                providerStatusValue.setText("Permission granted");
                providerStatusValue.setTextColor(mint);
            } else if (!running) {
                providerStatusValue.setText("Shizuku not running");
                providerStatusValue.setTextColor(0xFFFFC979);
            } else {
                providerStatusValue.setText("Permission required");
                providerStatusValue.setTextColor(0xFFFFC979);
            }
        } else {
            // FIX: ROOT mode — preserve last known state, jangan reset ke "Not checked"
            if (lastRootGranted == null) {
                providerStatusValue.setText("Not checked • tap Connect");
                providerStatusValue.setTextColor(0xFFFFC979);
            } else if (lastRootGranted) {
                providerStatusValue.setText("Granted • UID 0");
                providerStatusValue.setTextColor(mint);
            } else {
                providerStatusValue.setText("Not granted • tap Connect");
                providerStatusValue.setTextColor(0xFFFFC979);
            }
        }
        overlayValue.setText(overlayAllowed() ? "Granted" : "Permission required");
        overlayValue.setTextColor(overlayAllowed() ? mint : 0xFFFFC979);
        if (!quiet) setStatus("STATUS REFRESHED", muted);
    }

    private void activateSelectedMode(boolean startHud) {
        if (startHud && !overlayAllowed()) {
            startAfterPermission = true;
            new AlertDialog.Builder(this)
                    .setTitle("Allow floating overlay")
                    .setMessage("FpsMonitor needs Display over other apps permission so the HUD can stay above your game. Enable it on the next screen, then return here.")
                    .setNegativeButton("Cancel", (d, w) -> startAfterPermission = false)
                    .setPositiveButton("Open settings", (d, w) -> {
                        Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()));
                        startActivityForResult(intent, REQ_OVERLAY);
                    }).show();
            return;
        }

        String mode = selectedMode();
        if (TelemetryProvider.MODE_NORMAL.equals(mode)) {
            if (startHud) startHudService();
            else setStatus("NORMAL MODE READY • No root or Shizuku required", mint);
            refreshState(true);
            return;
        }

        if (TelemetryProvider.MODE_SHIZUKU.equals(mode)) {
            if (!ShizukuAccess.isRunning()) {
                new AlertDialog.Builder(this)
                        .setTitle("Shizuku is not running")
                        .setMessage("Start the Shizuku service first. On Android 11+, Shizuku can be started using Wireless debugging. Return here and retry.")
                        .setNegativeButton("Close", null)
                        .setPositiveButton("Shizuku guide", (d, w) -> openUrl("https://shizuku.rikka.app/"))
                        .show();
                return;
            }
            if (!ShizukuAccess.hasPermission()) {
                startAfterShizukuPermission = startHud;
                try { ShizukuAccess.requestPermission(); }
                catch (Exception e) {
                    startAfterShizukuPermission = false;
                    setStatus("Unable to request Shizuku permission: " + e.getMessage(), 0xFFFF9A9A);
                }
                return;
            }
            io.execute(() -> {
                RootShell.Result result = ShizukuAccess.check();
                runOnUiThread(() -> handleProviderCheck(result, "SHIZUKU", startHud));
            });
            return;
        }

        io.execute(() -> {
            RootShell.Result result = RootShell.checkRoot();
            runOnUiThread(() -> handleProviderCheck(result, "ROOT", startHud));
        });
    }

    private void handleProviderCheck(RootShell.Result result, String provider, boolean startHud) {
        if (isFinishing()) return;
        if (result.ok()) {
            String uid = result.output.trim();
            String detail = provider.equals("SHIZUKU")
                    ? ("0".equals(uid) ? "Shizuku is running with root UID" : "Shizuku is running with ADB / shell UID")
                    : "Root access granted • UID 0";
            refreshState(true);
            providerStatusValue.setText(provider.equals("ROOT")
                    ? "Granted • UID 0"
                    : ("0".equals(uid) ? "Connected • UID 0" : "Connected • shell UID"));
            providerStatusValue.setTextColor(mint);
            setStatus(detail, "0".equals(uid) || provider.equals("ROOT") || provider.equals("SHIZUKU") ? mint : 0xFFFFC979);
            // FIX: cache root status
            if (provider.equals("ROOT")) lastRootGranted = Boolean.TRUE;
            if (startHud) startHudService();
        } else {
            String details = result.diagnostic();
            if (details.isEmpty()) details = "No response from " + provider;
            new AlertDialog.Builder(this).setTitle(provider + " access unavailable")
                    .setMessage(details + "\n\nFor ROOT mode, FpsMonitor must receive UID 0. In SukiSU, allow this app and retry.")
                    .setPositiveButton("OK", null).show();
            providerStatusValue.setText(provider.equals("ROOT") ? "Unavailable • UID 0 not confirmed" : "Permission / service unavailable");
            providerStatusValue.setTextColor(0xFFFF9A9A);
            setStatus(provider + " ACCESS FAILED", 0xFFFF9A9A);
            // FIX: cache root status
            if (provider.equals("ROOT")) lastRootGranted = Boolean.FALSE;
        }
    }

    private void startHudService() {
        Intent service = new Intent(this, OverlayService.class);
        try {
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(service);
            else startService(service);
            setStatus("FLOATING HUD STARTED • " + TelemetryProvider.modeLabel(selectedMode()), mint);
        } catch (Exception e) {
            setStatus("FAILED TO START HUD: " + e.getMessage(), 0xFFFF9A9A);
        }
    }

    private void stopOverlay() {
        stopService(new Intent(this, OverlayService.class));
        setStatus("FLOATING HUD STOPPED", muted);
    }

    private void openUrl(String url) {
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); }
        catch (Exception e) { setStatus("Unable to open guide", 0xFFFF9A9A); }
    }

    private boolean overlayAllowed() {
        return Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(this);
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_OVERLAY) {
            refreshState(true);
            if (startAfterPermission && overlayAllowed()) {
                startAfterPermission = false;
                activateSelectedMode(true);
            }
        }
    }

    private void setStatus(String message, int color) {
        if (statusText != null) { statusText.setText(message); statusText.setTextColor(color); }
    }

    private TextView statusLine(LinearLayout parent, String label, String value) {
        LinearLayout line = row();
        TextView a = text(label, 13, muted, false);
        line.addView(a, new LinearLayout.LayoutParams(0, dp(38), 1));
        TextView b = text(value, 12, white, true);
        b.setGravity(Gravity.CENTER_VERTICAL | Gravity.RIGHT);
        line.addView(b);
        parent.addView(line);
        View divider = new View(this);
        divider.setBackgroundColor(0x223F6680);
        parent.addView(divider, new LinearLayout.LayoutParams(-1, dp(1)));
        return b;
    }

    private LinearLayout feature(String number, String title, String desc) {
        LinearLayout item = row();
        TextView num = text(number, 11, mint, true);
        num.setGravity(Gravity.CENTER);
        num.setBackground(round(0x222FE1B4, 10, 1, 0x5545CDAF));
        item.addView(num, new LinearLayout.LayoutParams(dp(36), dp(36)));
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(12), 0, 0, dp(14));
        content.addView(text(title, 13, white, true));
        content.addView(text(desc, 11, muted, false));
        item.addView(content, new LinearLayout.LayoutParams(0, -2, 1));
        return item;
    }

    private TextView chip(String label, int color) {
        TextView t = text(label, 8, color, true);
        t.setPadding(dp(9), dp(7), dp(9), dp(7));
        t.setBackground(round(0x222E4B60, 30, 1, 0x334E8295));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.rightMargin = dp(7);
        t.setLayoutParams(lp);
        return t;
    }

    private LinearLayout sectionTitle(String title, String subtitle) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(text(title, 10, mint, true));
        box.addView(text(subtitle, 12, muted, false));
        return box;
    }

    private LinearLayout cardContainer() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(16), dp(16), dp(16));
        box.setBackground(round(surface, 20, 1, 0x333C5871));
        return box;
    }

    private LinearLayout row() {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        return r;
    }

    private TextView actionButton(String label, int fill, int foreground) {
        TextView t = text(label, 10, foreground, true);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(54));
        t.setPadding(dp(12), dp(13), dp(12), dp(13));
        t.setBackground(round(fill, 15, 1, fill == mint ? 0xFF9AF0D6 : 0x334C657C));
        t.setClickable(true);
        t.setFocusable(true);
        return t;
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setTypeface(Typeface.create("sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
        t.setIncludeFontPadding(true);
        return t;
    }

    private GradientDrawable round(int color, int radius, int strokeWidth, int strokeColor) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        if (strokeWidth > 0) d.setStroke(dp(strokeWidth), strokeColor);
        return d;
    }

    private GradientDrawable gradient(int[] colors, int radius, int strokeWidth, int strokeColor) {
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TL_BR, colors);
        d.setCornerRadius(dp(radius));
        if (strokeWidth > 0) d.setStroke(dp(strokeWidth), strokeColor);
        return d;
    }

    private void addSpace(LinearLayout parent, int dp) {
        View v = new View(this);
        parent.addView(v, new LinearLayout.LayoutParams(1, dp(dp)));
    }

    private LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private int dp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    @Override protected void onDestroy() {
        Shizuku.removeBinderReceivedListener(shizukuBinderReceivedListener);
        Shizuku.removeBinderDeadListener(shizukuBinderDeadListener);
        Shizuku.removeRequestPermissionResultListener(shizukuPermissionListener);
        io.shutdownNow();
        super.onDestroy();
    }
}