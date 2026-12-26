"""Expose existing serial tab-write queue drain for exact remote tab receipts."""
def apply(root, here):
    p=root/'app/src/main/java/com/phlox/tvwebbrowser/browser/BrowserController.kt'
    s=p.read_text()
    anchor='    fun saveTab(tab: BrowserTab, withFiles: Boolean = true): Job {'
    if s.count(anchor)!=1: raise RuntimeError('tabs.open persistence anchor changed')
    s=s.replace(anchor,'''    suspend fun awaitBridgeTabPersistence() = writes.awaitPending()

'''+anchor,1)
    p.write_text(s)
