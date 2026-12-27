"""Reuse the incoming transfer indicator for actual ordinary download DB progress."""
from pathlib import Path
def once(s,a,b):
    assert s.count(a)==1,(a[:100],s.count(a))
    return s.replace(a,b,1)

def progress(s):
    s=once(s,'enum class Stage { RECEIVING, VERIFYING, SAVING }','enum class Stage { RECEIVING, VERIFYING, SAVING, DOWNLOADING }')
    return once(s,'''                        val stage: Stage) {
        val percent: Int get() = if (total == 0L) {
            if (stage == Stage.RECEIVING) 0 else 100
        } else (written * 100L / total).toInt().coerceIn(0, 100)''','''                        val stage: Stage, val additional: Int = 0) {
        val indeterminate: Boolean get() = stage == Stage.DOWNLOADING && total <= 0L
        val percent: Int get() = if (indeterminate) 0 else if (total == 0L) {
            if (stage == Stage.RECEIVING) 0 else 100
        } else (written.toDouble() * 100.0 / total.toDouble()).toInt().coerceIn(0, 100)''')

def indicator(s):
    s=once(s,'            paintProgress(bar, value)','''            paintProgress(bar, value)
            bar.indeterminateTintList = bar.progressTintList''')
    s=once(s,'        val name = BridgeDisplayText.label(value.name)','''        val baseName = BridgeDisplayText.label(value.name)
        val name = if (value.additional > 0) context.getString(R.string.bridge_transfer_additional, baseName, value.additional)
            else baseName''')
    s=once(s,'            BridgeTransferProgress.Stage.VERIFYING ->','''            BridgeTransferProgress.Stage.DOWNLOADING -> if (value.indeterminate) context.getString(
                R.string.bridge_browser_download_unknown,
                android.text.format.Formatter.formatFileSize(context, value.written))
                else context.getString(R.string.bridge_browser_download_progress, value.percent,
                    android.text.format.Formatter.formatFileSize(context, value.written),
                    android.text.format.Formatter.formatFileSize(context, value.total))
            BridgeTransferProgress.Stage.VERIFYING ->''')
    return once(s,'        if (bar.progress != value.percent) bar.progress = value.percent','''        if (bar.isIndeterminate != value.indeterminate) bar.isIndeterminate = value.indeterminate
        if (!value.indeterminate && bar.progress != value.percent) bar.progress = value.percent''')

def launcher(s):
    s=once(s,'        //a page, not about:blank or the like\n        val referer', '''        //Capture eligibility at request start, not after a profile switch during async service binding.
        val showBrowserProgress = notify && !AppContext.provideConfig().incognitoMode && !AppContext.kidsProfile
        //a page, not about:blank or the like
        val referer''')
    return once(s,'                    sent = true\n                    if (folderUnavailable)', '''                    sent = true
                    if (showBrowserProgress) BridgeBrowserDownloadUi.register(download.id)
                    if (folderUnavailable)''')

def shell(s):
    # Kotlin initializes properties in declaration order. Main.immediate can run
    # the collector inside TvShell.init, before later properties are assigned.
    s=once(s,'    private val activity = host.activity', '''    private val activity = host.activity
    private val bridgeTermuxDownloadUi = BridgeTermuxDownloadUi(activity)''')
    s=once(s,'    private var bridgeTransferIndicator: BridgeTransferIndicator? = null','''    private var bridgeTransferIndicator: BridgeTransferIndicator? = null

    private fun bridgeDownloadPresentation(incoming: BridgeTransferProgress.Snapshot?,
        items: List<com.phlox.tvwebbrowser.browser.DownloadItem>, known: Set<Long>,
        external: BridgeTransferProgress.Snapshot?): BridgeTransferProgress.Snapshot? {
        val rows = items.asSequence().filter { it.status == com.phlox.tvwebbrowser.model.Download.Status.IN_PROGRESS &&
            !it.kids && (it.id in known || it.referer != null) }.map {
            BridgeBrowserDownloadPresentation.Row(it.id, it.time, it.filename, it.size, it.bytesReceived)
        }.toList()
        return BridgeBrowserDownloadPresentation.select(incoming, rows, external)
    }

    private fun bridgeCurrentDownloadPresentation(): BridgeTransferProgress.Snapshot? = bridgeDownloadPresentation(
        BridgeTransferUi.progress.state.value, downloadsModel.downloads.value, BridgeBrowserDownloadUi.known.value, bridgeTermuxDownloadUi.state.value)''')
    s=once(s,'            override fun onPause(owner: LifecycleOwner) {\n                bridgeRenderTransfer(null)', '''            override fun onPause(owner: LifecycleOwner) {
                bridgeTermuxDownloadUi.stop()
                bridgeRenderTransfer(null)''')
    s=once(s,'            override fun onResume(owner: LifecycleOwner) {\n                bridgeRenderTransfer(BridgeTransferUi.progress.state.value)', '''            override fun onResume(owner: LifecycleOwner) {
                bridgeTermuxDownloadUi.start()
                bridgeRenderTransfer(BridgeTransferUi.progress.state.value)''')
    s=once(s,'            override fun onDestroy(owner: LifecycleOwner) {\n                bridgeRenderTransfer(null)', '''            override fun onDestroy(owner: LifecycleOwner) {
                bridgeTermuxDownloadUi.stop()
                bridgeRenderTransfer(null)''')
    # Keep the existing lifecycle and tab identity rendering, using current shared display selection.
    assert s.count('bridgeRenderTransfer(BridgeTransferUi.progress.state.value)')==2
    s=s.replace('bridgeRenderTransfer(BridgeTransferUi.progress.state.value)','bridgeRenderTransfer(bridgeCurrentDownloadPresentation())')
    s=once(s,'        lifecycleScope.launch { BridgeTransferUi.progress.state.collect(::bridgeRenderTransfer) }','''        lifecycleScope.launch {
            kotlinx.coroutines.flow.combine(BridgeTransferUi.progress.state, downloadsModel.downloads,
                BridgeBrowserDownloadUi.known, bridgeTermuxDownloadUi.state) { incoming, items, known, external ->
                BridgeBrowserDownloadUi.forgetTerminal(items.asSequence().filter {
                    it.status != com.phlox.tvwebbrowser.model.Download.Status.IN_PROGRESS &&
                    it.status != com.phlox.tvwebbrowser.model.Download.Status.PAUSED
                }.map { it.id })
                bridgeDownloadPresentation(incoming, items, known, external)
            }.collect(::bridgeRenderTransfer)
        }''')
    assert s.index('private val bridgeTermuxDownloadUi =') < s.index('    init {') < s.index('BridgeBrowserDownloadUi.known, bridgeTermuxDownloadUi.state)')
    return s

def resources(s,pl):
    extra= '''
    <string name="bridge_browser_download_progress">Pobieranie %1$d%% · %2$s / %3$s</string>
    <string name="bridge_browser_download_unknown">Pobieranie · %1$s</string>
    <string name="bridge_transfer_additional">%1$s (+%2$d w toku)</string>
''' if pl else '''
    <string name="bridge_browser_download_progress">Downloading %1$d%% · %2$s / %3$s</string>
    <string name="bridge_browser_download_unknown">Downloading · %1$s</string>
    <string name="bridge_transfer_additional">%1$s (+%2$d in progress)</string>
'''
    return once(s,'</resources>',extra+'</resources>')

def apply(root,here=None):
    root=Path(root); here=Path(here) if here else Path(__file__).parent
    src=root/'app/src/main/java/com/phlox/tvwebbrowser/activity/main'
    for name,fn in [('BridgeTransferUi.kt',progress),('BridgeTransferIndicator.kt',indicator),('DownloadLauncher.kt',launcher),('TvShell.kt',shell)]:
        p=src/name; p.write_text(fn(p.read_text()))
    for locale,pl in [('values',False),('values-pl',True)]:
        p=root/'app/src/main/res'/locale/'bridge_transfer_progress.xml';p.write_text(resources(p.read_text(),pl))
    (src/'BridgeBrowserDownloadPresentation.kt').write_text((here/'BridgeBrowserDownloadPresentation.kt').read_text())
    (src/'BridgeTermuxDownloadUi.kt').write_text((here/'BridgeTermuxDownloadUi.kt').read_text())
    test=root/'app/src/test/java/com/phlox/tvwebbrowser/activity/main/BridgeBrowserDownloadPresentationTest.kt'
    test.write_text((here/'BridgeBrowserDownloadPresentationTest.kt').read_text())
    (test.parent/'BridgeTermuxProgressPolicyTest.kt').write_text((here/'BridgeTermuxProgressPolicyTest.kt').read_text())
