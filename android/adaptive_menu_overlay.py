"""Build-time semantic bindings for native TV menu layouts. No live color matching."""
from pathlib import Path
import re, xml.etree.ElementTree as ET

A='{http://schemas.android.com/apk/res/android}'
P='{http://schemas.android.com/apk/res-auto}'
for prefix, uri in [('android',A[1:-1]),('app',P[1:-1]),('tools','http://schemas.android.com/tools')]:
    ET.register_namespace(prefix,uri)
ROLES={
 'tbColorDsBgChrome':'toolbar','tbColorSurfaceBar':'toolbar',
 'tbColorDsMenu':'menu','tbColorDsSurface':'panel','tbColorSurface':'panel','tbColorDsBgPage':'panel','tbColorSurfaceHeader':'panel',
 'tbColorDsControl':'button','tbColorButton':'button','tbColorDsControlFocused':'focused','tbColorDsSurfaceFocused':'focused','tbColorSurfaceFocused':'focused','tbColorButtonFocused':'focused','tbColorButtonPressed':'focused',
 'tbColorDsControlSelected':'selected','tbColorDsSelected':'accent','tbColorDsAccent':'accent','tbColorAccent':'accent',
 'tbColorDsFocus':'focusBorder','tbColorButtonStrokeFocused':'focusBorder',
 'tbColorDsInk':'text','tbColorOnSurface':'text','tbColorDsInkFaint':'secondary','tbColorOnSurfaceVariant':'secondary',
 'tbColorDsIcon':'text','tbColorIcon':'text','tbColorIconDisabled':'secondary','tbColorIconSubtle':'secondary','tbColorIconPlaceholder':'secondary',
 'tbColorDsLine':'line','tbColorDsLineStrong':'line','tbColorDsDivider':'line','tbColorDsDividerStrong':'line','tbColorDivider':'line','tbColorDividerStrong':'line','tbColorButtonStroke':'line',
 'bridgeAddressField':'panel','bridgeAddressFocused':'focused',
}
STATIC=['view_popup_menu','view_bookmarks_panel','view_downloads_panel','view_downloads_screen','view_history_screen','view_settings_screen','view_site_panel','view_site_settings','view_tab_menu','view_cursor_menu','view_tv_send_screen','view_bar_layout_editor','view_page_videos_panel','view_tv_find_bar']
DYNAMIC=['view_popup_menu_row','view_popup_menu_separator','view_bookmark_row','view_download_row','view_download_filter','view_downloads_section','view_history_row','view_settings_group','view_settings_category','view_settings_row_text','view_settings_row_action','view_settings_row_choice','view_settings_row_field','view_settings_row_info','view_settings_row_key','view_settings_row_link','view_settings_row_notice','view_settings_row_slider','view_settings_row_toggle','view_settings_segment','view_settings_segment_separator','view_bar_layout_empty','view_bar_layout_header','view_bar_layout_item','view_toolbar_separator','view_page_video_row','view_address_suggestion_row']
# These layouts are shared by phone, but the registry only binds in TV owner.
FAVICON_LAYOUTS={'view_bookmark_row','view_history_row','view_address_suggestion_row'}

def read_xml(path):
    try: return ET.parse(path,parser=ET.XMLParser(target=ET.TreeBuilder(insert_comments=True)))
    except ET.ParseError as e: raise RuntimeError(f"Invalid XML {path.name}: {e}") from e

def item_map(styles,name):
    if not name: return {}
    name=name.removeprefix('@style/')
    if name not in styles: return {}
    el=styles[name]
    parent=el.attrib.get('parent')
    if parent is None: parent=name.rsplit('.',1)[0] if '.' in name else ''
    out=item_map(styles,parent)
    out.update({i.attrib['name']:i.text for i in el.findall('item')})
    return out

def role(value):
    if value and value.startswith('?attr/'): return ROLES.get(value[6:])
    return None

def resolve(value):
    if value=='?attr/tbSettingsRowBackground': return '@drawable/ds_settings_row_bg'
    return value

def apply(root: Path, here: Path):
    res=root/'app/src/main/res'
    src=root/'app/src/main/java/com/phlox/tvwebbrowser/activity/main'
    styles={x.attrib['name']:x for x in read_xml(res/'values/styles.xml').getroot().findall('style')}
    drawable_names={'ds_dialog_bg','ds_settings_key_bg','ds_menu_row_bg','ds_icon_button_bg','ds_menu_bg'}
    view_count=0
    # Resolve actual XML declarations and style inheritance at source time, then mark their role(s).
    for name in STATIC+DYNAMIC:
        file=res/'layout'/f'{name}.xml'
        tree=read_xml(file)
        for e in list(tree.getroot().iter()):
            if not isinstance(e.tag,str) or e.tag in ('include','merge','tag'): continue
            m=item_map(styles,e.attrib.get('style'))
            m.update({('android:'+k[len(A):] if k.startswith(A) else k[len(P):] if k.startswith(P) else k):v for k,v in e.attrib.items()})
            tags=[]
            for prop,keys in [('bg',('android:background',)),('text',('android:textColor',)),('hint',('android:textColorHint',)),('icon',('android:tint','tint')),('progress',('android:progressDrawable',)),('thumb',('android:thumb','thumb')),('track',('track','android:track'))]:
                val=resolve(next((m[k] for k in keys if k in m),None))
                if not val and prop=='text' and (e.tag.rsplit('.',1)[-1] in ('TextView','EditText','Button','CheckBox','SwitchCompat')):
                    val='?attr/tbColorDsInk'
                if not val and prop=='hint' and e.tag.rsplit('.',1)[-1]=='EditText':val='?attr/tbColorDsInkFaint'
                if not val: continue
                if prop=='icon'  and name in FAVICON_LAYOUTS and e.attrib.get(A+'id','').endswith('/ivIcon'): continue
                r=role(val)
                if r:tags.append(f'{prop}={r}')
                elif val.startswith('@drawable/') and prop in ('bg','progress','thumb','track'):
                    drawable=val.split('/')[-1]
                    if drawable.startswith('ds_') or drawable in ('button_bg_selector','list_item_bg_selector'):
                        drawable_names.add(drawable);tags.append(f'{prop}=#{drawable}')
            if tags:
                # Android LayoutInflater's documented keyed tag element; survives normal
                # view.tag writes on recycled holders, and is inert while adaptive is OFF.
                ET.SubElement(e,'tag',{A+'id':'@id/bridge_adaptive_menu_roles',A+'value':'bridge-menu:'+','.join(tags)})
                view_count+=1
        tree.write(file,encoding='utf-8',xml_declaration=True)
    (res/'values/bridge_adaptive_menu_ids.xml').write_text("""<resources>
    <item type="id" name="bridge_adaptive_menu_roles"/>
    <item type="id" name="bridge_adaptive_menu_dynamic"/>
    <item type="id" name="bridge_adaptive_menu_busy"/>
</resources>
""")
    # Compile only theme-bearing shape leaves by their exact positions in the XML.
    # The original Android drawable is cloned/inflated to preserve geometry/padding/state.
    lines=['package com.phlox.tvwebbrowser.activity.main','',
           'import android.content.Context','import android.graphics.drawable.*','import com.phlox.tvwebbrowser.R','',
           'internal object BridgeAdaptiveMenuDrawables {',
           '    fun color(p: BridgeAdaptivePalette, role: String): Int = when (role) {']
    for r in sorted(set(ROLES.values())): lines.append(f'        "{r}" -> p.{r}')
    lines += ['        else -> error("Unknown adaptive menu role: $role")','    }',
              '    fun themed(context: Context, name: String, p: BridgeAdaptivePalette): Drawable? {',
              '        val id = when(name) {']
    factory=[]
    retint=['    fun retint(context: Context, name: String, d: Drawable, p: BridgeAdaptivePalette, previous: BridgeAdaptivePalette?): Boolean = when(name) {']
    visited=set()
    for name in sorted(drawable_names):
        file=res/'drawable'/f'{name}.xml'
        if not file.exists(): raise RuntimeError(f'Missing {name}')
        el=read_xml(file).getroot()
        ops=[]
        def walk(e,path):
            if e.tag=='shape':
                solid=e.find('solid');stroke=e.find('stroke')
                if solid is not None:
                    r=role(solid.attrib.get(A+'color'))
                    if r:ops.append(f'            if (previous?.{r} != p.{r}) ({path} as GradientDrawable).setColor(p.{r})')
                if stroke is not None:
                    r=role(stroke.attrib.get(A+'color'))
                    if r:
                        w=stroke.attrib[A+'width']
                        if w.startswith('@dimen/'): width=f'context.resources.getDimensionPixelSize(R.dimen.{w.split("/")[-1]})'
                        elif re.fullmatch(r'\d+dp',w): width=f'(context.resources.displayMetrics.density * {w[:-2]}f + .5f).toInt()'
                        else: raise RuntimeError(f'Unsupported stroke width {w}')
                        ops.append(f'            if (previous?.{r} != p.{r}) ({path} as GradientDrawable).setStroke({width}, p.{r})')
            elif e.tag in ('selector','layer-list'):
                for idx,item in enumerate(e.findall('item')):
                    if item.attrib.get(A+'drawable'): raise RuntimeError(f'Ref drawable in {name}')
                    child=next((n for n in item if isinstance(n.tag,str)),None)
                    if child is None:continue
                    clause=f'({path} as StateListDrawable).getStateDrawable({idx})' if e.tag=='selector' else f'({path} as LayerDrawable).getDrawable({idx})'
                    walk(child,clause)
            elif e.tag in ('clip','inset','scale'):
                child=next((n for n in e if isinstance(n.tag,str)),None)
                cls={'clip':'ClipDrawable','inset':'InsetDrawable','scale':'ScaleDrawable'}[e.tag]
                if child is not None:walk(child,f'({path} as {cls}).drawable!!')
            else: raise RuntimeError(f'Unsupported drawable {name}:{e.tag}')
        walk(el,'d')
        factory.append(f'            "{name}" -> R.drawable.{name}')
        retint.append(f'        "{name}" -> {{')
        retint.extend(ops);retint.extend(['            true','        }'])
        visited.add(name)
    lines.extend(factory)
    lines+=['            else -> return null','        }',
            '        val d = context.getDrawable(id)?.mutate() ?: return null',
            '        retint(context, name, d, p, null)',
            '        return d','    }']
    lines.extend(retint)
    lines+=['        else -> false','    }','}']
    (src/'BridgeAdaptiveMenuDrawables.kt').write_text('\n'.join(lines)+'\n')
    (src/'BridgeAdaptiveMenus.kt').write_bytes((here/'BridgeAdaptiveMenus.kt').read_bytes())
    (src/'BridgeAdaptiveMenuSlot.kt').write_bytes((here/'BridgeAdaptiveMenuSlot.kt').read_bytes())
    test_dir=root/'app/src/test/java/com/phlox/tvwebbrowser/activity/main'
    test_dir.mkdir(parents=True,exist_ok=True)
    (test_dir/'BridgeAdaptiveMenuSlotTest.kt').write_bytes((here/'BridgeAdaptiveMenuSlotTest.kt').read_bytes())
    # Explicit native visibility transitions, not a global layout observer.
    # Keep the original visibility semantics; reveal only when this view
    # becomes visible. Full-screen roots and anchored overlays also handle
    # show/hide via their own existing assignments.
    def visibility_hooks(text, root=False):
        # Whole simple assignment statements; avoid rewriting conditional
        # assignment expressions or app-owned view state reads.
        def change(m):
            indent, receiver, prop, value=m.groups()
            method='setVisible' if prop=='isVisible' else 'setVisibility'
            return f'{indent}BridgeAdaptiveMenus.{method}({receiver}, {value})'
        text=re.sub(r'(?m)^( +)([A-Za-z_][A-Za-z_0-9]*(?:\.[A-Za-z_][A-Za-z_0-9]*)*)\.(isVisible|visibility) = ([^\n]+)$',change,text)
        if root:
            text=re.sub(r'(?m)^( +)visibility = ([^\n]+)$',r'\1BridgeAdaptiveMenus.setVisibility(this, \2)',text)
        text=text.replace('if (!list) vb.tvEmpty.isVisible = false','if (!list) BridgeAdaptiveMenus.setVisible(vb.tvEmpty, false)')
        if root and 'override fun onWindowVisibilityChanged(' not in text:
            match=re.search(r'(?:LinearLayout|FrameLayout)\(context, attrs(?:, defStyleAttr)?\) \{',text)
            if match:
                text=text[:match.end()]+'\n    override fun onWindowVisibilityChanged(visibility: Int) {\n        super.onWindowVisibilityChanged(visibility)\n        if (visibility == VISIBLE) BridgeAdaptiveMenus.reveal(this)\n    }\n'+text[match.end():]
        # BarLayoutEditor's bare isVisible assignment is inside a row holder.
        return text
    anchored=src/'view/AnchoredOverlayView.kt'
    text=anchored.read_text().replace('import com.phlox.tvwebbrowser.R','import com.phlox.tvwebbrowser.R\nimport com.phlox.tvwebbrowser.activity.main.BridgeAdaptiveMenus',1)
    anchored.write_text(visibility_hooks(text,root=True))
    # Native dynamic layout creation sites: invoke binding once on the new root.
    # Explicit whitelist of menu/panel classes (never player or browser tab).
    files=['SettingsRowsView','SettingsScreenView','PopupMenuView','BookmarksPanelView','DownloadsPanelView','DownloadsScreenView','HistoryScreenView','SiteSettingsView','SitePanelView','TabMenuView','CursorMenuView','TvSendScreenView','BarLayoutEditorView','VideosPanelView','TvFindBarView','AddressSuggestionsView']
    for name in files:
        path=src/'view'/f'{name}.kt'
        text=path.read_text()
        text=text.replace('import com.phlox.tvwebbrowser.R','import com.phlox.tvwebbrowser.R\nimport com.phlox.tvwebbrowser.activity.main.BridgeAdaptiveMenus\nimport com.phlox.tvwebbrowser.activity.main.showBridgeAdaptive',1)
        # ViewBinding roots are exact, including recycled rows. No root-wide layout listener.
        text=re.sub(r'(View(?:PopupMenuRow|BookmarkRow|DownloadRow|DownloadsSection|HistoryRow|PageVideoRow)Binding\.inflate\([^\n]*?\b(?:true|false)\))',r'\1.also { BridgeAdaptiveMenus.bind(it.root) }',text)
        # Simple LayoutInflater dynamic rows; helper binds exact inflated child before attaching.
        text=re.sub(r'\binflater\.inflate\((R\.layout\.(?:view_settings_\w+|view_popup_menu_separator|view_toolbar_separator|view_download_filter|view_bar_layout_\w+)|layout),\s*([^,\n]+),\s*(true|false)\)',r'BridgeAdaptiveMenus.inflate(inflater, \1, \2, \3)',text)
        if name=='AddressSuggestionsView':
            text=text.replace('LayoutInflater.from(context).inflate(rowLayout, this, false)','BridgeAdaptiveMenus.inflate(LayoutInflater.from(context), rowLayout, this, false)')
            text=text.replace('ImageViewCompat.setImageTintList(icon, iconTint)','ImageViewCompat.setImageTintList(icon, iconTint)\n            BridgeAdaptiveMenus.nativeIcon(icon)')
            text=text.replace('ImageViewCompat.setImageTintList(icon, null)','ImageViewCompat.setImageTintList(icon, null)\n                BridgeAdaptiveMenus.actualImage(icon)')
            text=text.replace('title.text = markWords(row.text, row.words, markColor)','title.text = markWords(row.text, row.words, markColor)\n            BridgeAdaptiveMenus.searchHighlight(title)')
            text=text.replace('caption.text = markWords(row.address, row.words, markColor)','caption.text = markWords(row.address, row.words, markColor)\n            BridgeAdaptiveMenus.searchHighlight(title); BridgeAdaptiveMenus.searchHighlight(caption)')
        if name=='CursorMenuView':
            text=text.replace('            .show()','            .showBridgeAdaptive()')
        if name in ('BookmarksPanelView','HistoryScreenView'):
            text=text.replace('ImageViewCompat.setImageTintList(vb.ivIcon, null)','ImageViewCompat.setImageTintList(vb.ivIcon, null)\n                BridgeAdaptiveMenus.actualImage(vb.ivIcon)')
        if name=='SettingsRowsView':
            # Cached settings holders can have been inflated while adaptive was OFF.
            # bind() is a constant-time no-op OFF, and per-activation deduped ON.
            text=text.replace('            holder.bind(row)','            BridgeAdaptiveMenus.bind(holder.view)\n            holder.bind(row)',1)
            text=text.replace('if (row.busy) btnAction.setTextColor(Color.TRANSPARENT) else btnAction.setTextColor(actionTextColors)','if (row.busy) btnAction.setTextColor(Color.TRANSPARENT) else btnAction.setTextColor(actionTextColors)\n            BridgeAdaptiveMenus.fieldBusy(btnAction, row.busy)')
            text=text.replace('if (bindings.isNotEmpty()) tvKey.setBackgroundResource(R.drawable.ds_settings_key_bg) else tvKey.background = null','if (bindings.isNotEmpty()) { tvKey.setBackgroundResource(R.drawable.ds_settings_key_bg); BridgeAdaptiveMenus.bindSurface(tvKey,"#ds_settings_key_bg") } else tvKey.background = null')
        text=visibility_hooks(text,root=name in ('SettingsScreenView','DownloadsScreenView','HistoryScreenView','TvSendScreenView','BarLayoutEditorView','TvFindBarView','CursorMenuView','AddressSuggestionsView'))
        path.write_text(text)
    # Native placeholder assets, but never favicons. Shared phone code safely no-ops because owner is TV.
    for name in ('BookmarkRows','HistoryRows'):
        path=src/'view'/f'{name}.kt'; text=path.read_text()
        text=text.replace('import com.phlox.tvwebbrowser.R','import com.phlox.tvwebbrowser.R\nimport com.phlox.tvwebbrowser.activity.main.BridgeAdaptiveMenus',1)
        text=text.replace('ImageViewCompat.setImageTintList(views.icon, iconTint)','ImageViewCompat.setImageTintList(views.icon, iconTint)\n        BridgeAdaptiveMenus.nativeIcon(views.icon)')
        if name=='HistoryRows':
            text=text.replace('        val selected = screen.isSelected(item)','        val selected = screen.isSelected(item)',1)
            text=text.replace('        val address = HistoryNavigator.addressOf(item, screen.words)','        val address = HistoryNavigator.addressOf(item, screen.words)',1)
            text=text.replace('        views.title.text = mark(title, screen.words)','        views.title.text = mark(title, screen.words)\n        BridgeAdaptiveMenus.searchHighlight(views.title)')
            text=text.replace('        val checkIcon = if (selected)','        BridgeAdaptiveMenus.searchHighlight(views.caption)\n        val checkIcon = if (selected)',1)
        path.write_text(text)
    # AppCompat dialogs used by settings/navigation, explicit builder calls only.
    for path in [src/'AppSettings.kt']+[src/'view'/f'{n}.kt' for n in ('ClearBrowsingDataDialog','ClearDownloadsDialog','DownloadConfirmDialog')]:
        text=path.read_text()
        if path.parent.name=='view': text=text.replace('import com.phlox.tvwebbrowser.R','import com.phlox.tvwebbrowser.R\nimport com.phlox.tvwebbrowser.activity.main.showBridgeAdaptive',1)
        text=text.replace('            .show()','            .showBridgeAdaptive()').replace('builder.show()','builder.showBridgeAdaptive()')
        path.write_text(text)
    # All protected custom TV dialogs (e.g. AdBlock); bridge security behavior unchanged.
    bridge=src/'BridgeFileService.kt';text=bridge.read_text()
    anchor='try { dialog.show(); reconcile(owner) }'
    if anchor not in text:raise RuntimeError('BridgeRuntime dialog anchor missing')
    bridge.write_text(text.replace(anchor,'try { dialog.show(); BridgeAdaptiveMenus.bindDialog(dialog); reconcile(owner) }',1))
    # Exact TV shell surface roots and lifecycle ownership.
    shell=src/'TvShell.kt';text=shell.read_text()
    anchor='    override fun render(state: CurrentTabState) {'
    if anchor not in text:raise RuntimeError('TvShell render anchor missing')
    text=text.replace(anchor, """    private fun applyBridgeMenusPalette(palette: BridgeAdaptivePalette?) {
        BridgeAdaptiveMenus.apply(activity, palette, vb.vTabMenu, vb.vSitePanel,
            vb.vDownloadsScreen, vb.vHistoryScreen, vb.vSettingsScreen, vb.vBarLayoutEditor,
            vb.vSendScreen, vb.vDownloadsPanel, vb.vPopupMenu, vb.vCursorMenu, vb.vBookmarksPanel,
            vb.vVideosPanel, vb.vFindBar, vb.vAddressSuggestions)
    }

"""+anchor,1)
    anchor='            override fun onDestroy(owner: LifecycleOwner) {'
    if anchor not in text:raise RuntimeError('TvShell lifecycle anchor missing')
    text=text.replace(anchor,anchor+'\n                BridgeAdaptiveMenus.detach(activity)',1)
    # These exact chain endings are AppCompat confirmation dialogs in the TV shell;
    # toast calls have their .show() inline and are left untouched.
    # Three identically shaped TV-only confirmation chains have been audited.
    for message in ('message','R.string.send_new_link_confirm'):
        pattern=r'(AlertDialog\.Builder\(activity\)\s*\.setMessage\('+re.escape(message)+r'\).*?\.setNegativeButton\(R\.string\.cancel, null\)\s*)\.show\(\)'
        text=re.sub(pattern,r'\1.showBridgeAdaptive()',text,flags=re.S)
    # Existing generated Home confirmation, no player changes or broad .show replacement.
    marker='AlertDialog.Builder(activity).setTitle(R.string.bridge_preview_save_home)'
    if marker in text:
        start=text.index(marker);end=text.find('                }.show()',start)
        if end>=0:text=text[:end]+text[end:].replace('                }.show()','                }.showBridgeAdaptive()',1)
    shell.write_text(text)
    main=src/'MainActivity.kt';text=main.read_text()
    for name in ('chooseSiteView','showClearDialog','askUserAndOpenInExternalApp'):
        marker='fun '+name+'('
        if marker not in text: continue
        start=text.index(marker);stop=text.find('\n    }',start)
        if stop<0:raise RuntimeError('Could not find dialog function end '+name)
        block=text[start:stop].replace('.show()','.showBridgeAdaptive()')
        # Toasts inside the external-app confirmation remain native toasts.
        block=block.replace('Toast.LENGTH_SHORT).showBridgeAdaptive()','Toast.LENGTH_SHORT).show()')
        text=text[:start]+block+text[stop:]
    main.write_text(text)
    print('Adaptive menu declarations:',view_count,'views;',len(visited),'drawable resource factories')
