"""Regression for TvShell's immediate coroutine starting during construction."""
import runpy
import unittest
from pathlib import Path

PATCH = Path(__file__).resolve().parents[1] / 'android/v59/browser_download_progress.py'
SHELL = runpy.run_path(str(PATCH))['shell']


class TermuxStartupOrderTest(unittest.TestCase):
    def test_state_is_initialized_before_lifecycle_collector(self):
        source = """class TvShell(private val host: BrowserShell.Host) {
    private val activity = host.activity
    init {
        activity.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onPause(owner: LifecycleOwner) {
                bridgeRenderTransfer(null)
            }
            override fun onResume(owner: LifecycleOwner) {
                bridgeRenderTransfer(BridgeTransferUi.progress.state.value)
            }
            override fun onDestroy(owner: LifecycleOwner) {
                bridgeRenderTransfer(null)
            }
        })
        lifecycleScope.launch { BridgeTransferUi.progress.state.collect(::bridgeRenderTransfer) }
    }
    private var bridgeTransferIndicator: BridgeTransferIndicator? = null
    fun update() {
        bridgeRenderTransfer(BridgeTransferUi.progress.state.value)
    }
}
"""
        result = SHELL(source)
        declaration = 'private val bridgeTermuxDownloadUi = BridgeTermuxDownloadUi(activity)'
        self.assertEqual(result.count(declaration), 1)
        self.assertLess(result.index('private val activity = host.activity'), result.index(declaration))
        self.assertLess(result.index(declaration), result.index('    init {'))
        self.assertLess(result.index('    init {'), result.index('BridgeBrowserDownloadUi.known, bridgeTermuxDownloadUi.state)'))
        self.assertIn('bridgeTermuxDownloadUi.start()', result)
        self.assertIn('bridgeTermuxDownloadUi.stop()', result)
