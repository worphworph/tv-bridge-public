"""Opt-in VPN patch, applied after the normal overlay. No changes when disabled."""
from pathlib import Path

def apply(root, here):
    def one(text, old, new):
        if text.count(old) != 1:
            raise SystemExit("VPN overlay anchor changed: " + old[:80])
        return text.replace(old, new, 1)
    pkg = root/'app/src/main/java/com/phlox/tvwebbrowser/activity/main'
    shell = pkg/'TvShell.kt'
    manifest = root/'app/src/main/AndroidManifest.xml'
    gradle = root/'app/build.gradle.kts'
    icon = root/'app/src/main/res/drawable/ic_bridge_vpn.xml'
    source = here/'vpn'
    if 'BridgeVpnActivity' in shell.read_text() or (pkg/'BridgeVpn.kt').exists():
        raise SystemExit('VPN overlay already applied')
    outputs = {
        shell: one(shell.read_text(),
            '            button(R.drawable.ic_site, "Ustawienia witryny") { showSitePanel() }',
            '''            if (!policy.kids && !AppContext.provideConfig().incognitoMode) {
                button(R.drawable.ic_bridge_vpn, "VPN — połączenia i serwery") {
                    if (!AppContext.kidsProfile && !AppContext.provideConfig().incognitoMode) {
                        activity.startActivity(android.content.Intent(activity, BridgeVpnActivity::class.java))
                    }
                }
            }
            button(R.drawable.ic_site, "Ustawienia witryny") { showSitePanel() }'''),
        manifest: one(manifest.read_text(),
            '        <!-- the built-in player in a picture-in-picture window',
            '''        <activity android:name=".activity.main.BridgeVpnActivity"
            android:exported="false" android:label="TV Bridge VPN" />
        <service android:name="com.wireguard.android.backend.GoBackend$VpnService"
            android:permission="android.permission.BIND_VPN_SERVICE" android:exported="false">
            <meta-data android:name="android.net.VpnService.SUPPORTS_ALWAYS_ON" android:value="false" />
        </service>
        <!-- the built-in player in a picture-in-picture window'''),
        gradle: one(gradle.read_text(), 'dependencies {',
            'dependencies {\n    implementation("com.wireguard.android:tunnel:1.0.20260102")'),
        pkg/'BridgeVpn.kt': (source/'BridgeVpn.kt').read_text(),
        pkg/'BridgeVpnActivity.kt': (source/'BridgeVpnActivity.kt').read_text(),
        icon: (source/'ic_bridge_vpn.xml').read_text()
    }
    # Validate all anchors and files before the first write.
    for path, content in outputs.items():
        path.write_text(content)
