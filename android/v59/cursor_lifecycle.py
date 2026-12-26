"""Reset held navigation input at explicit lifecycle boundaries; preserve cursor physics."""
from pathlib import Path
def once(s,a,b):
    if s.count(a)!=1:raise ValueError(f"cursor lifecycle anchor {a[:100]!r} count={s.count(a)}")
    return s.replace(a,b,1)

def delegate(s):
    s=once(s,'    fun cancelActiveGestures() {','''    /** The owning view also owns the adapter's held keys/hats/sticks. */
    var resetNavigationInput: (() -> Unit)? = null

    /** Input may never receive its key-up after this surface loses ownership. */
    fun resetInputOnLifecycle() {
        resetNavigationInput?.invoke()
        cancelActiveGestures()
    }

    fun cancelActiveGestures() {''')
    return once(s,'''    var hidden = false
        set(value) {
            if (field == value) return
            field = value
            surface.postInvalidate()
        }''','''    var hidden = false
        set(value) {
            if (field == value) return
            if (value) resetInputOnLifecycle()
            field = value
            surface.postInvalidate()
        }''')

def owning_view(s,adapter):
    s=once(s,'        cursorDrawerDelegate.init()','''        cursorDrawerDelegate.resetNavigationInput = { '''+adapter+'''.resetState() }
        cursorDrawerDelegate.init()''')
    return once(s,'    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {','''    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        if (!hasWindowFocus && ::cursorDrawerDelegate.isInitialized)
            cursorDrawerDelegate.resetInputOnLifecycle()
        super.onWindowFocusChanged(hasWindowFocus)
    }

    override fun onDetachedFromWindow() {
        if (::cursorDrawerDelegate.isInitialized)
            cursorDrawerDelegate.resetInputOnLifecycle()
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {''')

def apply(root,here=None):
    root=Path(root)
    common=root/'app/common/src/main/java/com/phlox/tvwebbrowser/widgets/cursor'
    gecko=root/'app/gecko/src/main/java/com/phlox/tvwebbrowser/webengine/gecko'
    for path,fn in ((common/'CursorDrawerDelegate.kt',delegate),
                    (common/'CursorLayout.kt',lambda s:owning_view(s,'inputEventsAdapter')),
                    (gecko/'GeckoViewWithVirtualCursor.kt',lambda s:owning_view(s,'dpadNavigationEventsAdapter'))):
        path.write_text(fn(path.read_text()))
