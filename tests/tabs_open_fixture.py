"""Test-only anchor for remote tab persistence overlay."""
def augment(root):
    p=root/'app/src/main/java/com/phlox/tvwebbrowser/browser/BrowserController.kt'
    s=p.read_text()
    anchor='    fun saveTab(tab: BrowserTab, withFiles: Boolean = true): Job {'
    if anchor not in s:p.write_text(s+'\n'+anchor+'\n')

def verify(root):
    p=root/'app/src/main/java/com/phlox/tvwebbrowser/browser/BrowserController.kt'
    assert 'suspend fun awaitBridgeTabPersistence() = writes.awaitPending()' in p.read_text()
    actions=(root/'app/src/main/java/com/phlox/tvwebbrowser/activity/main/MainActivity.kt').read_text()
    assert 'controller.addBackgroundTab(target, android.net.Uri.parse(target).host.orEmpty()' in actions
    assert 'if (!backgroundTab && action in setOf(' in actions
    assert 'controller.awaitBridgeTabPersistence()' in actions
    assert '.put("selected_unchanged", selectedUnchanged)' in actions
