"""Synthetic source fixture: add only exact unmodified anchors used by the selection overlay."""
from pathlib import Path
import importlib.util
def _load():
    p=Path(__file__).resolve().parents[1]/"android"/"bridge_selection.py"
    spec=importlib.util.spec_from_file_location("selection_fixture_overlay",p)
    m=importlib.util.module_from_spec(spec);spec.loader.exec_module(m);return m
def augment(root: Path):
    m=_load()
    files=[
        (m.cursor,"app/common/src/main/java/com/phlox/tvwebbrowser/widgets/cursor/CursorDrawerDelegate.kt"),
        (m.renderer,"app/common/src/main/java/com/phlox/tvwebbrowser/widgets/cursor/CursorRenderer.kt"),
        (m.webview,"app/src/main/java/com/phlox/tvwebbrowser/webengine/webview/WebViewWebEngine.kt"),
        (m.gecko,"app/gecko/src/main/java/com/phlox/tvwebbrowser/webengine/gecko/GeckoWebEngine.kt"),
        (m.ui_host,"app/src/main/java/com/phlox/tvwebbrowser/activity/main/TabUiHost.kt"),
        (m.callbacks,"app/common/src/main/java/com/phlox/tvwebbrowser/webengine/WebEngineCallbacks.kt"),
        (m.activity,"app/src/main/java/com/phlox/tvwebbrowser/activity/main/MainActivity.kt"),
        (m.browser_shell,"app/src/main/java/com/phlox/tvwebbrowser/activity/main/BrowserShell.kt")
    ]
    original=m.once
    for fn,path in files:
        p=root/path;p.parent.mkdir(parents=True,exist_ok=True)
        source=p.read_text() if p.exists() else ""
        additions=[]
        def ensure(s,a,b):
            if a not in s:
                additions.append(a)
                s+="\n"+a
            return original(s,a,b)
        m.once=ensure
        fn(source)
        for a in additions:
            if a not in source:source+="\n"+a
        p.write_text(source)
    m.once=original
    for locale in ('values','values-pl'):
        p=root/'app/src/main/res'/locale/'strings.xml'
        p.parent.mkdir(parents=True,exist_ok=True)
        text=p.read_text() if p.exists() else "<resources>\n</resources>"
        if "</resources>" not in text:text+="\n</resources>"
        p.write_text(text)
def verify(root: Path):
    common=root/"app/common/src/main/java/com/phlox/tvwebbrowser/widgets/cursor"
    cursor=(common/"CursorDrawerDelegate.kt").read_text()
    renderer=(common/"CursorRenderer.kt").read_text()
    assert "if (bridgeSelectionArmed || bridgeSelectionDrag)" in cursor
    assert "renderer.drawSelection(canvas, cursorPosition)" in cursor
    assert "finalizeSelection && bridgeSelectionCopyEnabled" in cursor
    assert "bridgeSelectionDrag && !pressPending && moved >= touchSlop" in cursor
    assert cursor.count("exitGrabMode(finalizeSelection = true)") == 1
    assert "if (bridgeSelectionArmed) { cancelActiveGestures(); return }" in cursor
    assert "if (shouldCopy) callback?.onSelectionFinished" in cursor
    assert "onSelectionLongPress" not in cursor
    assert "bridgeSelectionFinalized" not in cursor
    assert "fun drawSelection" in renderer
    shell=(root/"app/src/main/java/com/phlox/tvwebbrowser/activity/main/TvShell.kt").read_text()
    assert 'selection_at_local' in shell and 'clipboard.setPrimaryClip' in shell
    assert 'kotlinx.coroutines.delay(150L)' in shell
    assert 'bridgeFallbackSelectionContext' not in shell and 'Zaznaczony tekst' not in shell
    assert 'R.string.copied_to_clipboard' in shell
    assert 'tab.bridgeAdaptiveDocumentEpoch == documentEpoch' in shell
    host=(root/"app/src/main/java/com/phlox/tvwebbrowser/activity/main/TabUiHost.kt").read_text()
    assert 'screen.onSelectionFinished(tab,cursorDrawer,x,y)' in host
    assert 'tab.bridgeAdaptiveDocumentEpoch == epoch' in host
    assert 'bridgeDeliverSelectionContext' not in host
    for locale in ('values','values-pl'):
        xml=(root/'app/src/main/res'/locale/'strings.xml').read_text()
        assert 'bridge_selection_copy_hint' in xml and 'bridge_selection_no_text' in xml
