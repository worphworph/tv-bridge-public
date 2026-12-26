"""Synthetic-only anchors and source assertions; real build uses unmodified upstream."""
from pathlib import Path

def augment(root: Path):
    shell=root/'app/src/main/java/com/phlox/tvwebbrowser/activity/main/TvShell.kt'
    s=shell.read_text()
    for anchor in (
        '            override fun onResume(owner: LifecycleOwner) {\n                vb.vPlayerScreen.onResume()',
        '        vb.rlActionBar.visibility = View.VISIBLE\n        vb.rlActionBar.translationY',
        '                    vb.rlActionBar.visibility = View.INVISIBLE',
    ):
        if anchor not in s:s+='\n'+anchor
    shell.write_text(s)

def verify(root: Path):
    src=root/'app/src/main/java/com/phlox/tvwebbrowser/activity/main'
    shell=(src/'TvShell.kt').read_text()
    files=(src/'BridgeFiles.kt').read_text()
    indicator=(src/'BridgeTransferIndicator.kt').read_text()
    assert 'BridgeTransferUi.progress.state.collect(::bridgeRenderTransfer)' in shell
    assert 'bridgeTransferIndicator?.position()' in shell
    assert 'bridgeRenderTransfer(null)' in shell
    assert 'BridgeTransferUi.progress.written(commandId, written)' in files
    assert 'BridgeTransferProgress.Stage.VERIFYING' in files
    assert 'BridgeTransferUi.progress.finish(commandId)' in files
    assert 'RelativeLayout.BELOW, chrome.id' in indicator
    assert 'isFocusable = false' in indicator
