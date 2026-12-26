import tempfile, unittest, sys
from pathlib import Path
sys.path.insert(0,str(Path(__file__).resolve().parents[1]/'android'))
import vpn_overlay
class VpnOverlayTest(unittest.TestCase):
    def test_isolated_patch(self):
        with tempfile.TemporaryDirectory() as folder:
            root=Path(folder)
            pkg=root/'app/src/main/java/com/phlox/tvwebbrowser/activity/main'
            pkg.mkdir(parents=True)
            (root/'app/src/main/res/drawable').mkdir(parents=True)
            shell=pkg/'TvShell.kt'
            shell.write_text('            button(R.drawable.ic_site, "Ustawienia witryny") { showSitePanel() }')
            (root/'app/src/main/AndroidManifest.xml').write_text('        <!-- the built-in player in a picture-in-picture window')
            (root/'app/build.gradle.kts').write_text('dependencies {')
            here=Path(__file__).resolve().parents[1]/'android'
            vpn_overlay.apply(root,here)
            self.assertIn('BridgeVpnActivity',shell.read_text())
            self.assertIn('incognitoMode',shell.read_text())
            self.assertIn('includeApplication(packageName)',(pkg/'BridgeVpn.kt').read_text())
            self.assertIn('android:exported="false"',(root/'app/src/main/AndroidManifest.xml').read_text())
            self.assertIn('com.wireguard.android:tunnel:1.0.20260102',(root/'app/build.gradle.kts').read_text())
            with self.assertRaises(SystemExit):vpn_overlay.apply(root,here)
