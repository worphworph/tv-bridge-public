"""Assertions for generated focus/layer repair, using existing v53 move fixture."""
def augment(root):
    base=root/'app/src/main/java/com/phlox/tvwebbrowser/activity/main/view/tabs'
    adapter=base/'TabsAdapter.kt'
    text=adapter.read_text()
    # Existing synthetic fixture owns attach/recycle anchors, but not a
    # complete binding declaration. Supply exact upstream source fragment.
    marker='        val vb = ViewHorizontalWebtabItemBinding.bind(itemView)'
    if marker not in text:
        text+='\n'+marker+'\n'
    # Earlier adaptive top/bottom overlay adds appliedBridgePalette at a
    # separate anchor. For synthetic fixture we leave its production anchor
    # ownership intact and make the move layer insertion independent below.
    if '            vb.root.tag = tabState' not in text:
        old='            vb.tvTitle.text = tabState.title'
        assert text.count(old)==1
        text=text.replace(old,'            vb.root.tag = tabState\n\n'+old,1)
    adapter.write_text(text)
    action=base.parent/'ActionBar.kt'
    text=action.read_text()
    if '    var callback: Callback? = null' not in text:
        action.write_text(text+'\n    var callback: Callback? = null\n')

def verify(root):
    base=root/'app/src/main/java/com/phlox/tvwebbrowser/activity/main'
    tabs=(base/'view/tabs/TabsView.kt').read_text()
    adapter=(base/'view/tabs/TabsAdapter.kt').read_text()
    shell=(base/'TvShell.kt').read_text()
    assert 'if (step == null)' in tabs and 'keepMovingTabFocused()' in tabs
    assert 'vb.rvTabs.removeCallbacks(moveFocusRepair)' in tabs
    assert 'vb.rvTabs.postOnAnimation(moveFocusRepair)' in tabs
    assert 'itemView.translationZ=itemView.translationZ + 2f*' in adapter
    assert 'originalMoveZ?.let { itemView.translationZ=it }' in adapter
    assert 'vb.vTabs.scheduleMoveFocusRepair()' in shell

    action=(base/'view/ActionBar.kt').read_text()
    assert 'FOCUS_BLOCK_DESCENDANTS' in action and 'vb.ibMenu.isFocusable = false' in action
    assert 'descendantFocusability = previous' in action and 'vb.ibMenu.isFocusable = focusable' in action
    assert 'vb.vActionBar.blockFocusForTabMove(moving)' in shell
    assert 'lockMoveTargets(true)' in tabs and 'lockMoveTargets(false)' in tabs
    assert 'if (vb.rvTabs.findFocus()?.tag !== draft.tab) keepMovingTabFocused()' in tabs
    assert 'override fun focusSearch(focused: View?, direction: Int)' in tabs
    assert 'setMoveFocusBlocked(tabsView.isMovingTab && !moving)' in adapter
    assert 'itemView.isFocusable = focusable' in adapter
    assert 'event.repeatCount > 0 -> return true' in shell
    assert 'event.action == KeyEvent.ACTION_UP -> { moveArrowKeys.remove(event.keyCode); return true }' in shell
