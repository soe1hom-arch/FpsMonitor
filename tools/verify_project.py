from pathlib import Path
import xml.etree.ElementTree as ET

root = Path(__file__).resolve().parents[1]
manifest = root / 'app/src/main/AndroidManifest.xml'
ET.parse(manifest)

required = [
    'app/src/main/java/com/FpsMonitor/monitor/MainActivity.java',
    'app/src/main/java/com/FpsMonitor/monitor/OverlayService.java',
    'app/src/main/java/com/FpsMonitor/monitor/RootShell.java',
    'app/src/main/java/com/FpsMonitor/monitor/NormalTelemetry.java',
    'app/src/main/java/com/FpsMonitor/monitor/TelemetryCommand.java',
    'app/src/main/java/com/FpsMonitor/monitor/TelemetryProvider.java',
    'app/src/main/java/com/FpsMonitor/monitor/TelemetryActivity.java',
    'app/src/main/java/com/FpsMonitor/monitor/SettingsActivity.java',
    'app/src/main/java/com/FpsMonitor/monitor/DeveloperActivity.java',
    'app/src/main/java/com/FpsMonitor/monitor/ShizukuAccess.java',
    'app/src/main/java/com/FpsMonitor/monitor/ShellUserService.java',
]
for rel in required:
    assert (root / rel).is_file(), f'Missing required source: {rel}'

manifest_text = manifest.read_text()
for activity in ('.MainActivity', '.TelemetryActivity', '.SettingsActivity', '.DeveloperActivity'):
    assert f'android:name="{activity}"' in manifest_text, f'Missing activity registration: {activity}'
assert 'rikka.shizuku.ShizukuProvider' in manifest_text
assert not (root / 'module').exists(), 'Legacy module folder must be removed'
assert not (root / 'app/src/main/assets/FpsMonitor-v1.4.0.zip').exists(), 'Embedded module asset must be removed'

gradle = (root / 'app/build.gradle').read_text()
assert 'dev.rikka.shizuku:api:13.1.5' in gradle
assert 'dev.rikka.shizuku:provider:13.1.5' in gradle

main = (root / 'app/src/main/java/com/FpsMonitor/monitor/MainActivity.java').read_text()
overlay = (root / 'app/src/main/java/com/FpsMonitor/monitor/OverlayService.java').read_text()
settings = (root / 'app/src/main/java/com/FpsMonitor/monitor/SettingsActivity.java').read_text()
provider = (root / 'app/src/main/java/com/FpsMonitor/monitor/TelemetryProvider.java').read_text()
command = (root / 'app/src/main/java/com/FpsMonitor/monitor/TelemetryCommand.java').read_text()

assert 'LIVE DASHBOARD' in main
assert 'installDragGesture' in overlay and 'installResizeGesture' in overlay
assert 'hud_x' in overlay and 'hud_y' in overlay
assert 'hud_width' in overlay and 'hud_height' in overlay
assert 'hud_fps' in settings and 'hud_gpu' in settings
assert '--timestats -clear -enable' in provider
assert 'averageFPS' in command and 'SurfaceFlinger-latency' in command

print('Manifest XML and activity registration: PASS')
print('Dashboard and detail screens: PASS')
print('Floating position/resize/settings hooks: PASS')
print('Shizuku API/provider dependencies: PASS')
print('SurfaceFlinger TimeStats initialization/parser: PASS')
print('Legacy module and module asset checks: PASS')
