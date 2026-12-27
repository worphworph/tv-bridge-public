"""Neutral source regression: lifecycle reset wiring and unchanged motion physics."""
from pathlib import Path
import unittest
import sys
from pathlib import Path
sys.path.insert(0,str(Path(__file__).resolve().parents[1]/'android'/'v59'))
import cursor_lifecycle as patch

class CursorLifecycleTests(unittest.TestCase):
    def test_home_global_focus_listener_is_defined_and_owned(self):
        source=(Path(__file__).resolve().parents[1]/'android/v59/home_focus.py').read_text()
        self.assertEqual(source.count('private val bridgeHomePageFocus = ViewTreeObserver.OnGlobalFocusChangeListener'),1)
        self.assertEqual(source.count('addOnGlobalFocusChangeListener(bridgeHomePageFocus)'),1)
        self.assertEqual(source.count('removeOnGlobalFocusChangeListener(bridgeHomePageFocus)'),1)
        self.assertIn('controller.currentTab.value === tab && view.hasFocus() && bridgeHomeCursorGate.waiting()',source)

    def test_home_logical_highlight_reenters_after_focus_loss_and_menu_transition(self):
        source=(Path(__file__).resolve().parents[1]/'android/v59/home_focus.py').read_text()
        self.assertIn('fun resetHomeLogicalHoverStream()',source)
        self.assertIn('hoveredChild = null',source)
        self.assertIn('if (!hasWindowFocus && homeLogicalOwnerActive) resetHomeLogicalHoverStream()',source)
        self.assertIn('layout.resetHomeLogicalHoverStream()',source)
        self.assertIn('paintHomeLogicalFocus(targetId)',source)
        self.assertIn('paintHomeLogicalFocus(0)',source)
        self.assertIn('session.engine.showHomeLogicalFocus(target.id)',source)
        self.assertIn('clearHomeLogicalFocus(preserveForChrome=true)',source)
        self.assertIn('homeChromeReturnTarget=homeGeometryTargetId',source)
        self.assertIn('homeGeometryTargetId=homeChromeReturnTarget',source)
        self.assertNotIn('session.engine.showHomeLogicalFocus(homeTargetRect(target))',source)
        js=(Path(__file__).resolve().parents[1]/'android/v59/home_focus.js').read_text()
        self.assertIn("s.painted.removeAttribute('data-tvbridge-home-selected')",js)
        self.assertIn("var visual=node===query&&pill?pill:node;",js)
        self.assertIn("visual.setAttribute('data-tvbridge-home-selected','');s.painted=visual;",js)

    def test_ime_restore_keeps_queued_direction_over_layout_reprobe(self):
        source=(Path(__file__).resolve().parents[1]/'android/v59/home_focus.py').read_text()
        self.assertIn('requestHomeLogicalFocus(session,if(restoring!=null)11 else 0)',source)
        self.assertIn('val recovered=homeImeRestoreOwner===session',source)
        self.assertIn('val queued=if(recovered)homeImeQueuedDirection',source)
        self.assertIn('if(homeImeRestoreOwner===session){\n                        homeGeometryTargetId=0\n                        bridgeHomeCursorGate.rearmActiveHome()',source)
        self.assertIn('val restoreProbe = action == 0 || action == 11',source)
        js=(Path(__file__).resolve().parents[1]/'android/v59/home_focus.js').read_text()
        self.assertIn('document.activeElement===edited.query',js)
        self.assertIn('edited.query.blur()',js)

    def test_cover_resets_only_entering_hidden_and_preserves_motion(self):
        src='''    fun cancelActiveGestures() {
        cursorDirection.set(0f, 0f)
        cursorSpeed = 0f
    }
    var hidden = false
        set(value) {
            if (field == value) return
            field = value
            surface.postInvalidate()
        }
    fun setDirection(x: Float, y: Float) {
        cursorSpeed = 44f
    }
'''
        out=patch.delegate(src)
        self.assertIn('resetNavigationInput?.invoke()\n        cancelActiveGestures()',out)
        self.assertIn('if (field == value) return\n            if (value) resetInputOnLifecycle()',out)
        self.assertEqual(src[src.index('    fun setDirection'):],out[out.index('    fun setDirection'):])
    def test_both_owned_adapters_reset_on_loss_and_detach_not_gain(self):
        src='''        cursorDrawerDelegate.init()
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
'''
        for adapter in ('inputEventsAdapter','dpadNavigationEventsAdapter'):
            out=patch.owning_view(src,adapter)
            self.assertIn(f'resetNavigationInput = {{ {adapter}.resetState() }}',out)
            self.assertIn('if (!hasWindowFocus && ::cursorDrawerDelegate.isInitialized)',out)
            self.assertIn('if (::cursorDrawerDelegate.isInitialized)\n            cursorDrawerDelegate.resetInputOnLifecycle()\n        super.onDetachedFromWindow()',out)
            self.assertEqual(2,out.count('cursorDrawerDelegate.resetInputOnLifecycle()'))

if __name__=='__main__':unittest.main()
