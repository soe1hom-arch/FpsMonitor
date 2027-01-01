# FpsMonitor — single APK, optional privileged providers

**Project version:** 1.1.0
**Package:** `com.FpsMonitor`
**Minimum Android:** 8.0 / API 26
**Compile / target SDK:** 35
**Language:** Java 17
**Root module:** not required; no Magisk/KernelSU/APatch module is bundled or installed.

## Access modes

FpsMonitor is one Android APK with three selectable data providers:

- **Normal:** uses public Android APIs for memory, battery, display refresh rate and CPU counters. It does not claim to read another app's live game FPS because public Android APIs do not provide that general capability.
- **Shizuku:** runs the built-in telemetry collector through a Shizuku UserService. Shizuku may run with ADB/shell UID or root UID. ADB/shell privileges are more limited than root and vary by Android version.
- **Root:** runs the same built-in collector directly using `su`. Root authorization is requested only after the user selects this mode and connects/starts the HUD.

The app does not install scripts to `/data/adb/modules`, does not flash a root module, and does not require reboot after installation. Shizuku itself must be installed and started separately when that mode is selected. On non-rooted devices, Shizuku can be started with Wireless debugging on supported Android versions.

## FPS accuracy and limitations

The Normal provider intentionally shows FPS as unavailable for other apps/games rather than substituting the display refresh rate. Shizuku and Root providers try to obtain per-layer presentation timestamps from SurfaceFlinger. This remains best-effort: vendor firmware can restrict or omit timestamps, and not all games expose a layer that can be matched reliably. ADB-started Shizuku has shell permissions, not root permissions.

The app keeps separate fields for measured FPS and display refresh rate. GPU utilization/frequency and raw thermal sensors remain device/driver dependent. Unavailable readings are shown as N/A.

## Build

Requirements:

- Android Studio with Android SDK Platform 35 and Build Tools 35.x.
- JDK 17 or newer.
- Android Gradle Plugin 8.9.2.
- Gradle 8.11.1 or compatible wrapper.

Open the project in Android Studio and build with **Build → Build APK(s)**, or run:

```sh
gradle :app:assembleDebug
```

The debug APK is normally written to `app/build/outputs/apk/debug/app-debug.apk`.

## Permissions and behavior

- `SYSTEM_ALERT_WINDOW` is required for the floating HUD. The user must grant it in Android settings.
- `POST_NOTIFICATIONS` is requested on Android 13+ for the foreground-service notification.
- Shizuku permission is requested only when Shizuku mode is selected.
- Root permission is requested only when Root mode is selected.
- Telemetry is collected locally. The manifest does not request Internet access.

## Validation status

`tools/verify_project.py` checks the app-only source layout, manifest, Shizuku dependency declarations and removal of the legacy module. A physical-device test is still required to verify Shizuku UserService behavior and whether the target firmware exposes useful SurfaceFlinger frame timestamps.

## License

MIT License. See `LICENSE`.
