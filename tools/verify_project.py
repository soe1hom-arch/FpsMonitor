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
    'app/src/main/java/com/FpsMonitor/monitor/ShizukuAccess.java',
    'app/src/main/java/com/FpsMonitor/monitor/ShellUserService.java',
]
for rel in required:
    assert (root / rel).is_file(), f'Missing required source: {rel}'
manifest_text = manifest.read_text()
assert 'rikka.shizuku.ShizukuProvider' in manifest_text
assert not (root / 'module').exists(), 'Legacy module folder must be removed'
assert not (root / 'app/src/main/assets/FpsMonitor-v1.4.0.zip').exists(), 'Embedded module asset must be removed'
gradle = (root / 'app/build.gradle').read_text()
assert 'dev.rikka.shizuku:api:13.1.5' in gradle
assert 'dev.rikka.shizuku:provider:13.1.5' in gradle
print('Manifest XML: PASS')
print('App-only source layout: PASS')
print('Shizuku API/provider dependencies: PASS')
print('Legacy module and module asset removed: PASS')
