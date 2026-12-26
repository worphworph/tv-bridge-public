"""Repair focus and draw ordering during existing TV tab move mode."""
def apply(root, here):
    pkg=root/'app/src/main/java/com/phlox/tvwebbrowser/activity/main'
    def edit(path,pairs):
        text=path.read_text()
        for old,new in pairs:
            assert text.count(old)==1,(str(path),old[:160],text.count(old))
            text=text.replace(old,new,1)
        path.write_text(text)

    edit(pkg/'view/tabs/TabsView.kt', [
        ('''  internal var onMoveModeChanged: ((Boolean) -> Unit)? = null''',
         '''  internal var onMoveModeChanged: ((Boolean) -> Unit)? = null

  // One pending callback at most. No polling/recursive repost, and nothing
  // after the draft ends. RecyclerView can hand focus to a neighbour while
  // processing notifyItemMoved(), especially with repeated D-pad input.
  private val moveFocusRepair = Runnable { focusMovingTabNow() }

  private fun focusMovingTabNow() {
    val tab=movingTab ?: return
    if (!isAttachedToWindow || !isShown) return
    for (i in 0 until vb.rvTabs.childCount) {
      val child=vb.rvTabs.getChildAt(i)
      if (child.tag !== tab) continue
      (vb.rvTabs.getChildViewHolder(child) as? TabsAdapter.TabViewHolder)?.setMoveLayer(true)
      if (!child.hasFocus()) child.requestFocus()
      return
    }
    val index=adapter.displayedIndex(tab)
    if (index >= 0) vb.rvTabs.scrollToPosition(index)
  }

  internal fun scheduleMoveFocusRepair() {
    if (!isMovingTab || !isAttachedToWindow || !isShown) return
    vb.rvTabs.removeCallbacks(moveFocusRepair)
    vb.rvTabs.postOnAnimation(moveFocusRepair)
  }

  private fun keepMovingTabFocused() {
    focusMovingTabNow()
    scheduleMoveFocusRepair()
  }

  private fun clearMoveFocus(tab: BrowserTab) {
    vb.rvTabs.removeCallbacks(moveFocusRepair)
    for (i in 0 until vb.rvTabs.childCount) {
      val child=vb.rvTabs.getChildAt(i)
      if (child.tag === tab)
        (vb.rvTabs.getChildViewHolder(child) as? TabsAdapter.TabViewHolder)?.setMoveLayer(false)
    }
  }'''),
        ('''    adapter.previewed = tab
    focusTab(tab)
    onMoveModeChanged?.invoke(true)''',
         '''    adapter.previewed = tab
    keepMovingTabFocused()
    onMoveModeChanged?.invoke(true)'''),
        ('''    val step=draft.step(offset) ?: return''',
         '''    val step=draft.step(offset)
    if (step == null) {
      // At either physical end or the pinned boundary the key is still
      // consumed by TvShell. Retain this exact focused card, without wrapping.
      keepMovingTabFocused()
      return
    }'''),
        ('''    // Stable item identity retains focus; bring the moved card wholly on screen.
    focusTab(draft.tab)
    scrollToShow(step.to)''',
         '''    // Lift/focus this identity before the swap is drawn; a single
    // next-frame repair covers RecyclerView's own focus restoration.
    keepMovingTabFocused()
    scrollToShow(step.to)'''),
        ('''    val draft=moveDraft ?: return
    moveDraft=null
    val committed=commit && controller.commitTabMove''',
         '''    val draft=moveDraft ?: return
    clearMoveFocus(draft.tab)
    moveDraft=null
    val committed=commit && controller.commitTabMove'''),
    ])

    edit(pkg/'view/tabs/TabsAdapter.kt', [
        ('''        super.onViewAttachedToWindow(holder)
        holder.applyBridgePalette(bridgePalette)''',
         '''        super.onViewAttachedToWindow(holder)
        holder.applyBridgePalette(bridgePalette)
        val moving=tabsView.movingTab != null && holder.itemView.tag === tabsView.movingTab
        holder.setMoveLayer(moving)
        if (moving) tabsView.scheduleMoveFocusRepair()'''),
        ('''    override fun onViewRecycled(holder: TabViewHolder) {
        holder.clearFavicon()''',
         '''    override fun onViewDetachedFromWindow(holder: TabViewHolder) {
        holder.setMoveLayer(false)
        super.onViewDetachedFromWindow(holder)
    }

    override fun onViewRecycled(holder: TabViewHolder) {
        holder.setMoveLayer(false)
        holder.clearFavicon()'''),
        ('''        val vb = ViewHorizontalWebtabItemBinding.bind(itemView)
        private var appliedBridgePalette''',
         '''        val vb = ViewHorizontalWebtabItemBinding.bind(itemView)
        private var originalMoveZ: Float? = null

        /** Native Z-order only, not scale, bounds, alpha, animator or palette. */
        internal fun setMoveLayer(moving: Boolean) {
            if (moving) {
                if (originalMoveZ == null) {
                    originalMoveZ=itemView.translationZ
                    itemView.translationZ=itemView.translationZ + 2f*itemView.resources.displayMetrics.density
                }
            } else {
                originalMoveZ?.let { itemView.translationZ=it }
                originalMoveZ=null
            }
        }

        private var appliedBridgePalette'''),
        ('''            vb.root.tag = tabState

            vb.tvTitle.text''',
         '''            vb.root.tag = tabState
            setMoveLayer(tabState === tabsView.movingTab)

            vb.tvTitle.text'''),
    ])

    edit(pkg/'TvShell.kt', [
        ('''        val moving=vb.vTabs.movingTab
        val showHint = newFocus != null''',
         '''        val moving=vb.vTabs.movingTab
        // Focus events during the list's own swap must not strand focus on a
        // neighbouring card or leak it out of the tab rail. This is coalesced,
        // not an additional observer or a retry loop.
        if (moving != null && newFocus?.tag !== moving &&
            vb.rlActionBar.isVisible && !menuOverlayClosing && !vb.vTabMenu.isOpen)
            vb.vTabs.scheduleMoveFocusRepair()
        val showHint = newFocus != null'''),
    ])

    # Prevent the momentary native fallback focus change, rather than merely
    # repairing it on the next frame. No enabled/color/geometry changes.
    edit(pkg/'view/ActionBar.kt', [
        ('''    var callback: Callback? = null''',
         '''    var callback: Callback? = null
    private var moveFocusPolicy: Int? = null
    private var moveCloseFocus: Pair<Boolean,Boolean>? = null

    internal fun blockFocusForTabMove(block: Boolean) {
        if (block) {
            if (moveFocusPolicy != null) return
            moveFocusPolicy = descendantFocusability
            moveCloseFocus = vb.ibMenu.isFocusable to vb.ibMenu.isFocusableInTouchMode
            // Android can otherwise select the first focusable window child
            // (the close X) if RecyclerView temporarily loses its own focus.
            descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
            vb.ibMenu.isPressed = false
            vb.ibMenu.isHovered = false
            vb.ibMenu.isFocusableInTouchMode = false
            vb.ibMenu.isFocusable = false
        } else {
            val previous = moveFocusPolicy ?: return
            moveFocusPolicy = null
            descendantFocusability = previous
            moveCloseFocus?.let { (focusable,touch) ->
                vb.ibMenu.isFocusableInTouchMode = touch
                vb.ibMenu.isFocusable = focusable
            }
            moveCloseFocus = null
        }
    }'''),
    ])
    edit(pkg/'view/tabs/TabsView.kt', [
        ('''  private fun keepMovingTabFocused() {
    focusMovingTabNow()
    scheduleMoveFocusRepair()
  }''',
         '''  private fun keepMovingTabFocused() {
    focusMovingTabNow()
    scheduleMoveFocusRepair()
  }

  private var moveAddFocus: Pair<Boolean,Boolean>? = null

  private fun lockMoveTargets(block: Boolean) {
    if (block) {
      if (moveAddFocus == null) moveAddFocus = vb.btnAdd.isFocusable to vb.btnAdd.isFocusableInTouchMode
      vb.btnAdd.isFocusableInTouchMode = false
      vb.btnAdd.isFocusable = false
    } else {
      moveAddFocus?.let { (focusable,touch) ->
        vb.btnAdd.isFocusableInTouchMode = touch
        vb.btnAdd.isFocusable = focusable
      }
      moveAddFocus = null
    }
    for (i in 0 until vb.rvTabs.childCount) {
      val child = vb.rvTabs.getChildAt(i)
      (vb.rvTabs.getChildViewHolder(child) as? TabsAdapter.TabViewHolder)
        ?.setMoveFocusBlocked(block && child.tag !== movingTab)
    }
  }

  override fun focusSearch(focused: View?, direction: Int): View? {
    val tab = movingTab ?: return super.focusSearch(focused,direction)
    for (i in 0 until vb.rvTabs.childCount) {
      val child = vb.rvTabs.getChildAt(i)
      if (child.tag === tab && child.isFocusable) return child
    }
    // If the moving card is between layout passes, keep focus in its host;
    // never ask the outer window for a different destination.
    return this
  }'''),
        ('''    adapter.previewed = tab
    keepMovingTabFocused()
    onMoveModeChanged?.invoke(true)''',
         '''    adapter.previewed = tab
    onMoveModeChanged?.invoke(true)
    lockMoveTargets(true)
    keepMovingTabFocused()'''),
        ('''      keepMovingTabFocused()
      return
    }
    if (!adapter.moveDraft''',
         '''      if (vb.rvTabs.findFocus()?.tag !== draft.tab) keepMovingTabFocused()
      return
    }
    if (!adapter.moveDraft'''),
        ('''    clearMoveFocus(draft.tab)
    moveDraft=null
    val committed''',
         '''    clearMoveFocus(draft.tab)
    moveDraft=null
    lockMoveTargets(false)
    val committed'''),
    ])
    edit(pkg/'view/tabs/TabsAdapter.kt', [
        ('''        holder.setMoveLayer(moving)
        if (moving)''',
         '''        holder.setMoveLayer(moving)
        holder.setMoveFocusBlocked(tabsView.isMovingTab && !moving)
        if (moving)'''),
        ('''    override fun onViewDetachedFromWindow(holder: TabViewHolder) {
        holder.setMoveLayer(false)''',
         '''    override fun onViewDetachedFromWindow(holder: TabViewHolder) {
        holder.setMoveLayer(false)
        holder.setMoveFocusBlocked(false)'''),
        ('''    override fun onViewRecycled(holder: TabViewHolder) {
        holder.setMoveLayer(false)''',
         '''    override fun onViewRecycled(holder: TabViewHolder) {
        holder.setMoveLayer(false)
        holder.setMoveFocusBlocked(false)'''),
        ('''        private var originalMoveZ: Float? = null''',
         '''        private var originalMoveZ: Float? = null
        private var originalMoveFocus: Pair<Boolean,Boolean>? = null

        internal fun setMoveFocusBlocked(block: Boolean) {
            if (block) {
                if (originalMoveFocus != null) return
                originalMoveFocus = itemView.isFocusable to itemView.isFocusableInTouchMode
                itemView.isFocusableInTouchMode = false
                itemView.isFocusable = false
            } else {
                originalMoveFocus?.let { (focusable,touch) ->
                    itemView.isFocusableInTouchMode = touch
                    itemView.isFocusable = focusable
                }
                originalMoveFocus = null
            }
        }'''),
        ('''            setMoveLayer(tabState === tabsView.movingTab)''',
         '''            setMoveLayer(tabState === tabsView.movingTab)
            setMoveFocusBlocked(tabsView.isMovingTab && tabState !== tabsView.movingTab)'''),
    ])
    edit(pkg/'TvShell.kt', [
        ('''    private fun updateBridgeTabMoveHint(moving: Boolean) {
        bridgeTabMoveBack.isEnabled = moving''',
         '''    private fun updateBridgeTabMoveHint(moving: Boolean) {
        vb.vActionBar.blockFocusForTabMove(moving)
        bridgeTabMoveBack.isEnabled = moving'''),
        ('''    private fun dispatchBridgeTabMove(event: KeyEvent): Boolean {
        if (!vb.vTabs.isMovingTab) return false''',
         '''    private val moveArrowKeys = mutableSetOf<Int>()
    private fun dispatchBridgeTabMove(event: KeyEvent): Boolean {
        val arrow = event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT ||
            event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
        if (!vb.vTabs.isMovingTab) {
            // A repeat or release from a press captured by a draft may arrive
            // after OK/Back/remote abort. It is NOT a new navigation press.
            if (arrow && event.keyCode in moveArrowKeys) {
                when {
                    event.action == KeyEvent.ACTION_UP -> { moveArrowKeys.remove(event.keyCode); return true }
                    event.repeatCount > 0 -> return true
                    else -> moveArrowKeys.remove(event.keyCode)
                }
            }
            return false
        }
        if (arrow) {
            if (event.action == KeyEvent.ACTION_DOWN) moveArrowKeys.add(event.keyCode)
            else if (event.action == KeyEvent.ACTION_UP) moveArrowKeys.remove(event.keyCode)
        }'''),
    ])
