"""Durable tab pinning; apply immediately after tab_move_overlay."""
import copy
import xml.etree.ElementTree as ET

def apply(root, here):
    main=root/'app/src/main/java/com/phlox/tvwebbrowser'
    common=root/'app/common/src/main/java/com/phlox/tvwebbrowser'
    pkg=main/'activity/main'
    tests=root/'app/src/test/java/com/phlox/tvwebbrowser'
    def edit(path,pairs):
        text=path.read_text()
        for old,new in pairs:
            assert text.count(old)==1,(str(path),old[:160],text.count(old))
            text=text.replace(old,new,1)
        path.write_text(text)

    # Same existing database and serialized tab writes. No sidecar IDs, no
    # destructive fallback, and no new persistence for incognito pin state.
    edit(common/'model/TabEntity.kt', [
        ('    val wvStateFileName: String? = null','    val wvStateFileName: String? = null,\n    @ColumnInfo(defaultValue = "0") val pinned: Boolean = false'),
    ])
    edit(common/'model/BrowserTab.kt', [
        ('                 var wvStateFileName: String? = null) {',
         '                 var wvStateFileName: String? = null,\n                 var pinned: Boolean = false) {'),
        ('            entity.thumbnailHash, entity.incognito, entity.position, entity.wvStateFileName)',
         '            entity.thumbnailHash, entity.incognito, entity.position, entity.wvStateFileName,\n            entity.pinned && !entity.incognito)'),
        ('    fun toEntity() = TabEntity(id, url, title, selected, thumbnailHash, incognito, position, wvStateFileName)',
         '    fun toEntity() = TabEntity(id, url, title, selected, thumbnailHash, incognito, position, wvStateFileName, pinned && !incognito)'),
    ])
    edit(main/'singleton/AppDatabase.kt', [
        ('    version = 32, exportSchema = true)', '    version = 33, exportSchema = true)'),
        ('        private fun createHostsTable(db: SupportSQLiteDatabase) {',
         '''        private val MIGRATION_32_33 = object : Migration(32, 33) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `tabs` ADD `pinned` INTEGER NOT NULL DEFAULT 0")
            }
        }

        private fun createHostsTable(db: SupportSQLiteDatabase) {'''),
        ('            MIGRATION_29_30, MIGRATION_30_31, MIGRATION_31_32',
         '            MIGRATION_29_30, MIGRATION_30_31, MIGRATION_31_32, MIGRATION_32_33'),
    ])
    edit(main/'model/dao/TabsDao.kt', [
        ('    /** @param positions positions by tab ids */', '''    @Query("UPDATE tabs SET pinned = :pinned WHERE id = :id")
    suspend fun updatePinned(id: Long, pinned: Boolean)

    @Transaction
    suspend fun updatePinnedAndPositions(id: Long, pinned: Boolean, positions: Map<Long,Int>) {
        if (id != 0L) updatePinned(id,pinned)
        positions.forEach { (tabId,position) -> updatePosition(position,tabId) }
    }

    /** @param positions positions by tab ids */'''),
    ])
    edit(main/'data/TabsRepository.kt', [
        ('    /** @param positions positions by tab ids */', '''    suspend fun updatePinnedAndPositions(id: Long, pinned: Boolean, positions: Map<Long,Int>) =
        dao.updatePinnedAndPositions(id,pinned,positions)

    /** @param positions positions by tab ids */'''),
    ])
    edit(main/'browser/BrowserController.kt', [
        ('    private val writes = TVBro.container.tabWrites',
         '    private val writes = TVBro.container.tabWrites\n    private var bridgePinPositionMutation = false'),
        ('''            if (positionsChanged) {
                writes.enqueue {
                    //ids of new tabs are known only when their inserts (enqueued earlier) are done
                    val positions = tabsStates.filter { it.id != 0L }.associate { it.id to it.position }
                    data.tabs.updatePositions(positions)
                }
            }''',
         '''            if (positionsChanged && !bridgePinPositionMutation) {
                // Snapshot this order now; IDs are resolved later, when earlier
                // queued inserts have completed. Never persist a later draft.
                val ordered = tabsStates.map { it to it.position }
                writes.enqueue {
                    val positions = ordered.filter { it.first.id != 0L }.associate { it.first.id to it.second }
                    data.tabs.updatePositions(positions)
                }
            }'''),
        ('        tabsStates.replaceAll(rows.map { row ->',
         '        tabsStates.replaceAll(rows.sortedByDescending { it.pinned && !it.incognito }.map { row ->'),
        ('    fun onCloseTab(tab: BrowserTab) = removeTabs(listOf(tab))',
         '    fun onCloseTab(tab: BrowserTab) { if (!tab.pinned) removeTabs(listOf(tab)) }'),
        ('    fun closeTab(tab: BrowserTab) {\n        val position = tabsStates.indexOf(tab)',
         '    fun closeTab(tab: BrowserTab) {\n        if (tab.pinned) return\n        val position = tabsStates.indexOf(tab)'),
        ('        removeTabs(tabsStates.filter { it != tab })',
         '        removeTabs(tabsStates.filter { it != tab && !it.pinned })'),
        ('        tabsStates.add(index.coerceIn(0, tabsStates.size), tab)',
         '        tabsStates.add(unpinnedInsertionIndex(index), tab)'),
        ('''        host.createTabView(tab) ?: return null
        tabsStates.add(index, tab)''',
         '''        host.createTabView(tab) ?: return null
        tabsStates.add(unpinnedInsertionIndex(index), tab)'''),
        ('''        tab.openerTab = currentTab
        tabsStates.add(index, tab)''',
         '''        tab.openerTab = currentTab
        tabsStates.add(unpinnedInsertionIndex(index), tab)'''),
        ('''    /** Commit one validated whole order, once. Selection and engines are untouched. */''',
         '''    private fun unpinnedInsertionIndex(index: Int): Int =
        index.coerceIn(tabsStates.count { it.pinned },tabsStates.size)

    /** Pin at the end of the leading group, or unpin at its following boundary. */
    internal fun setTabPinned(tab: BrowserTab, pinned: Boolean): Boolean {
        if (tab !in tabsStates || tab.pinned == pinned) return false
        val reordered=tabsStates.filter { it !== tab }.toMutableList()
        tab.pinned=pinned
        reordered.add(reordered.count { it.pinned },tab)
        bridgePinPositionMutation=true
        try { tabsStates.replaceAll(reordered) } finally { bridgePinPositionMutation=false }
        val ordered=tabsStates.map { it to it.position }
        val persistentPin=pinned && !tab.incognito
        // Earlier queued inserts resolve the stable ID. Pin state and exact
        // order commit together, without rewriting page files or selection.
        writes.enqueue {
            val positions=ordered.filter { it.first.id != 0L }.associate { it.first.id to it.second }
            data.tabs.updatePinnedAndPositions(tab.id,persistentPin,positions)
        }
        sendUiEvent(BrowserUiEvent.TabUpdated(tab))
        return true
    }

    /** Commit one validated whole order, once. Selection and engines are untouched. */'''),
        ('''            !BridgeTabMove.sameMembers(expected, order)) return false''',
         '''            !BridgeTabMove.sameMembers(expected, order) ||
            order.zipWithNext().any { (a,b) -> !a.pinned && b.pinned }) return false'''),
        ('''        if (offset == 0 || to < 0 || to >= tabsStates.size) return false''',
         '''        if (offset == 0 || to < 0 || to >= tabsStates.size ||
            tabsStates[to].pinned != tab.pinned) return false'''),
    ])
    edit(main/'browser/BridgeTabMove.kt', [
        ('internal class BridgeTabMove<T : Any>(initial: List<T>, val tab: T) {',
         'internal class BridgeTabMove<T : Any>(initial: List<T>, val tab: T,\n    private val canCross: (T,T) -> Boolean = { _,_ -> true }) {'),
        ('        if (to !in draft.indices) return null','        if (to !in draft.indices || !canCross(tab,draft[to])) return null'),
    ])
    edit(pkg/'view/tabs/TabsView.kt', [
        ('    moveDraft = BridgeTabMove(controller.tabsStates,tab)',
         '    moveDraft = BridgeTabMove(controller.tabsStates,tab) { moving,other -> moving.pinned == other.pinned }'),
        ('        controller.tabsStates.none { it === tab }) return false',
         '        controller.tabsStates.none { it === tab } ||\n        controller.tabsStates.count { it.pinned == tab.pinned } < 2) return false'),
    ])

    # Native monochrome status icon at the tab's far end; no extra focus stop.
    edit(pkg/'view/tabs/TabsAdapter.kt', [
        ('            BridgeAdaptiveTopBottom.paintText(vb.tvTitle, palette?.text, R.attr.tbColorDsInk)',
         '''            BridgeAdaptiveTopBottom.paintText(vb.tvTitle, palette?.text, R.attr.tbColorDsInk)
            BridgeAdaptiveTopBottom.paintIcon(vb.ivBridgeTabPin, palette?.text)'''),
        ('            vb.tvTitle.text = BridgeDisplayText.title(tabState.title, tabState.url)',
         '''            vb.tvTitle.text = BridgeDisplayText.title(tabState.title, tabState.url)
            vb.ivBridgeTabPin.visibility = if (tabState.pinned) View.VISIBLE else View.GONE'''),
    ])
    res=root/'app/src/main/res'
    item=res/'layout/view_horizontal_webtab_item.xml'
    text=item.read_text()
    assert text.count('</LinearLayout>')==1
    item.write_text(text.replace('</LinearLayout>','''    <ImageView
        android:id="@+id/ivBridgeTabPin"
        android:layout_width="16dp"
        android:layout_height="16dp"
        android:layout_marginStart="4dp"
        android:src="@drawable/ic_bridge_pin_tab"
        android:tint="?attr/tbColorDsIcon"
        android:contentDescription="@string/bridge_tab_pinned"
        android:visibility="gone" />
</LinearLayout>''',1))

    edit(pkg/'view/TabMenuView.kt', [
        ('        fun beginMoveTab(tab: BrowserTab)','        fun beginMoveTab(tab: BrowserTab)\n        fun togglePinTab(tab: BrowserTab)'),
        ('        onRow(vb.llMoveTab) { callback?.beginMoveTab(it) }',
         '        onRow(vb.llPinTab) { callback?.togglePinTab(it) }\n        onRow(vb.llMoveTab) { callback?.beginMoveTab(it) }'),
        ('    fun show(tab: BrowserTab, anchor: View, index: Int, count: Int) {',
         '    fun show(tab: BrowserTab, anchor: View, index: Int, count: Int, canMove: Boolean, canCloseOthers: Boolean) {'),
        ('        setUsable(vb.llCloseOtherTabs, count > 1)',
         '''        setUsable(vb.llCloseOtherTabs, canCloseOthers)
        vb.tvBridgePinLabel.setText(if (tab.pinned) R.string.bridge_unpin_tab else R.string.bridge_pin_tab)'''),
        ('        setUsable(vb.llMoveTab, count > 1 && index in 0 until count)',
         '        setUsable(vb.llMoveTab, canMove && index in 0 until count)'),
    ])

    layout=res/'layout/view_tab_menu.xml'
    a='{http://schemas.android.com/apk/res/android}'
    ET.register_namespace('android','http://schemas.android.com/apk/res/android')
    ET.register_namespace('tools','http://schemas.android.com/tools')
    doc=ET.parse(layout)
    menu=next(v for v in doc.iter() if v.get(a+'id')=='@+id/llMenu')
    rows=list(menu)
    move=next(v for v in rows if v.get(a+'id')=='@+id/llMoveTab')
    new=next(v for v in rows if v.get(a+'id')=='@+id/llNewTabToTheRight')
    separator=rows[rows.index(move)-1]
    assert separator.tag=='View'
    pin=copy.deepcopy(move)
    pin.set(a+'id','@+id/llPinTab')
    pin.set(a+'nextFocusUp','@id/llNewTabToTheRight')
    pin.set(a+'nextFocusDown','@id/llMoveTab')
    pin.set(a+'nextFocusLeft','@id/llPinTab')
    pin.set(a+'nextFocusRight','@id/llPinTab')
    next(v for v in pin.iter('ImageView')).set(a+'src','@drawable/ic_bridge_pin_tab')
    label=next(v for v in pin.iter('TextView'))
    label.set(a+'id','@+id/tvBridgePinLabel')
    label.set(a+'text','@string/bridge_pin_tab')
    new.set(a+'nextFocusDown','@id/llPinTab')
    move.set(a+'nextFocusUp','@id/llPinTab')
    menu.insert(rows.index(move),pin)
    menu.insert(rows.index(move)+1,copy.deepcopy(separator))
    doc.write(layout,encoding='utf-8',xml_declaration=True)

    edit(pkg/'TvShell.kt', [
        ('            vb.vTabMenu.show(tab, view, controller.tabsStates.indexOf(tab), controller.tabsStates.size)',
         '''            vb.vTabMenu.show(tab, view, controller.tabsStates.indexOf(tab), controller.tabsStates.size,
                canMove=controller.tabsStates.count { it.pinned == tab.pinned } > 1,
                canCloseOthers=controller.tabsStates.any { it !== tab && !it.pinned })'''),
        ('''        override fun beginMoveTab(tab: BrowserTab) {''',
         '''        override fun togglePinTab(tab: BrowserTab) {
            if (controller.setTabPinned(tab,!tab.pinned)) vb.vTabs.post { vb.vTabs.focusTab(tab) }
        }

        override fun beginMoveTab(tab: BrowserTab) {'''),
        ('''    private fun closeTabInPlace(tab: BrowserTab) {
        val tabs = controller.tabsStates''',
         '''    private fun closeTabInPlace(tab: BrowserTab) {
        if (tab.pinned) {
            showMessage(R.drawable.ic_bridge_pin_tab,activity.getString(R.string.bridge_unpin_first))
            return
        }
        val tabs = controller.tabsStates'''),
    ])
    edit(pkg/'MainActivity.kt', [
        ('''            val tab = controller.currentTab.value ?: return
            shell.showPage()
            controller.closeTab(tab)''',
         '''            val tab = controller.currentTab.value ?: return
            if (tab.pinned) {
                shell.showMessage(R.drawable.ic_bridge_pin_tab,getString(R.string.bridge_unpin_first))
                return
            }
            shell.showPage()
            controller.closeTab(tab)'''),
        ('''                        shell.showPage()
                        if (action == "tabs.select") controller.changeTab(tab) else controller.closeTab(tab)''',
         '''                        if (action == "tabs.close" && tab.pinned) {
                            out.put("state","rejected").put("error","tab_pinned_unpin_first")
                        } else {
                            shell.showPage()
                            if (action == "tabs.select") controller.changeTab(tab) else controller.closeTab(tab)
                        }'''),
    ])
    edit(pkg/'PhoneShell.kt', [
        ('        override fun closeTab(tab: BrowserTab) = controller.closeTab(tab)',
         '''        override fun closeTab(tab: BrowserTab) {
            if (tab.pinned) showMessage(R.drawable.ic_bridge_pin_tab,activity.getString(R.string.bridge_unpin_first))
            else controller.closeTab(tab)
        }'''),
    ])
    edit(tests/'singleton/AppDatabaseMigrationTest.kt', [
        ('        assertEquals(32, sqlDb.version)','        assertEquals(33, sqlDb.version)'),
        ('''    @Test
    fun migrate31To32AddsTheSitesTheSiteFilterLetsIn() {''',
         '''    @Test
    fun migrate32To33PreservesTabsAndDefaultsToUnpinned() {
        createDatabase(32) { db ->
            db.insert("tabs", null, ContentValues().apply {
                put("id", 42L)
                put("url", "https://example.com/")
                put("title", "Existing")
                put("selected", 1)
                put("incognito", 0)
                put("position", 0)
            })
        }
        val db=openMigrated()
        val existing=runBlocking { db.tabsDao().getAll(false) }.single()
        assertEquals(42L,existing.id)
        assertEquals("Existing",existing.title)
        assertFalse(existing.pinned)
        assertEquals(33,db.openHelper.readableDatabase.version)
    }

    @Test
    fun migrate31To32AddsTheSitesTheSiteFilterLetsIn() {'''),
    ])
    edit(tests/'browser/BrowserControllerTabsTest.kt', [
        ('''    @Test
    fun closingCurrentTabSelectsTheOneTakingItsPlace() {''',
         '''    @Test
    fun pinnedGroupIsStableAndOrdinaryCloseCannotRemoveIt() {
        val (a,b,c)=open("https://a.com/","https://b.com/","https://c.com/")
        assertTrue(controller.setTabPinned(b,true))
        assertSame(c,current)
        assertEquals(listOf(b,a,c),controller.tabsStates.toList())
        val newTab=controller.addBackgroundTab("https://new.com/","New",0)
        assertEquals(listOf(b,newTab,a,c),controller.tabsStates.toList())
        controller.closeTab(b)
        assertTrue(b in controller.tabsStates)
        assertFalse(controller.moveTab(newTab,-1))
        controller.closeOtherTabs(c)
        assertEquals(listOf(b,c),controller.tabsStates.toList())
        assertTrue(controller.setTabPinned(b,false))
        controller.closeTab(b)
        assertEquals(listOf(c),controller.tabsStates.toList())
    }

    @Test
    fun closingCurrentTabSelectsTheOneTakingItsPlace() {'''),
    ])
    edit(tests/'browser/BridgeTabMoveTest.kt', [
        ('    @Test fun commitValidationRejectsMissingOrDuplicateIdentity() {',
         '''    @Test fun aPinnedGroupCannotBeCrossed() {
        val a=Tab("p1"); val b=Tab("p2"); val c=Tab("ordinary")
        val move=BridgeTabMove(listOf(a,b,c),b) { moving,other ->
            moving.name.startsWith("p") == other.name.startsWith("p")
        }
        assertNull(move.step(1))
        assertEquals(BridgeTabMove.Step(1,0),move.step(-1))
    }

    @Test fun commitValidationRejectsMissingOrDuplicateIdentity() {'''),
    ])
    (res/'drawable/ic_bridge_pin_tab.xml').write_bytes((here/'ic_bridge_pin_tab.xml').read_bytes())
    for locale,name in [('values','bridge_tab_pin.xml'),('values-pl','bridge_tab_pin_pl.xml')]:
        target=res/locale/'bridge_tab_pin.xml'
        target.parent.mkdir(parents=True,exist_ok=True)
        target.write_bytes((here/name).read_bytes())
