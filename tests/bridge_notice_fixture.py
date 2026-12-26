"""Synthetic-only source anchors for notification placement, plus assertions after overlay."""
from pathlib import Path
import importlib.util

def _load():
    spec=importlib.util.spec_from_file_location("notice_fixture_overlay",Path(__file__).resolve().parents[1]/"android"/"bridge_notice_placement.py")
    m=importlib.util.module_from_spec(spec);spec.loader.exec_module(m);return m

def augment(root: Path):
    m=_load()
    src=root/"app/src/main/java/com/phlox/tvwebbrowser"
    shell=src/"activity/main/TvShell.kt"
    source=shell.read_text()
    # All Toast, toolbar and lifecycle anchors are emitted by earlier
    # overlays; only the unmodified stock showMessage stub is missing.
    anchor="\n    override fun showMessage(icon: Int, message: String) {"
    if anchor not in source: source+=anchor
    if "NotificationView.show(vb.rlRoot, " not in source:
        source+="\nNotificationView.show(vb.rlRoot, icon, message)"
    shell.write_text(source)
    notice=src/"widgets/NotificationView.kt"
    notice.parent.mkdir(parents=True,exist_ok=True)
    if not notice.exists() or 'private var lastView: NotificationView? = null' not in notice.read_text():
        notice.write_text('''    private var vb: ViewNotificationBinding
        private var lastView: NotificationView? = null
    }

    /** It shows at the top: it goes away upwards */
    private var atTop = false
    init {
        vb = ViewNotificationBinding.inflate(LayoutInflater.from(context), this, true)
    }
    private fun animateDisappearing() {}
    fun setMessage(text: String) {}
    fun animateAppearing() {
            postDelayed({
                animateDisappearing()
            }, DISAPPEARING_DELAY)
    }
''')
    res=root/"app/src/main/res/layout/view_notification.xml"
    if not res.exists() or 'android:layout_height="@dimen/ds_size_toast_height"' not in res.read_text():
        res.write_text('<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"\n    android:layout_height="@dimen/ds_size_toast_height"/>')

def verify(root: Path):
    src=root/"app/src/main/java/com/phlox/tvwebbrowser"
    shell=(src/"activity/main/TvShell.kt").read_text()
    notice=(src/"widgets/NotificationView.kt").read_text()
    layout=(root/"app/src/main/res/layout/view_notification.xml").read_text()
    assert "NotificationView.moveAbove(vb.rlRoot, tools)" in shell
    assert "NotificationView.moveAbove(vb.rlRoot, null)" in shell
    assert "NotificationView.dismiss(vb.rlRoot)" in shell
    assert "RelativeLayout.ABOVE, above.id" in notice
    assert "isFocusable = false" in notice
    assert "ACCESSIBILITY_LIVE_REGION_POLITE" in notice
    assert "onDetachedFromWindow()" in notice
    assert "else if (stayInPlace) 0f else height.toFloat()" in notice
    assert "tvPlacement = true" in shell
    assert 'android:minHeight="@dimen/ds_size_toast_height"' in layout
