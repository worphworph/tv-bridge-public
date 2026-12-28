"""Ensure the actual detected-list action is patched, not only the page transfer path."""
import ast
import pathlib
import unittest

class DetectedHandoffOverlayTest(unittest.TestCase):
    def test_actual_list_callback_uses_plan_and_guard(self):
        path = pathlib.Path(__file__).resolve().parents[1] / 'android' / 'detected_video_handoff_overlay.py'
        parsed = ast.parse(path.read_text())
        apply = next(n for n in parsed.body if isinstance(n, ast.FunctionDef) and n.name == 'apply')
        changes = next(n for n in apply.body if isinstance(n, ast.Assign) and
                       any(isinstance(t, ast.Name) and t.id == 'changes' for t in n.targets))
        entries = ast.literal_eval(changes.value)
        row = next(e for e in entries if e[0].endswith('TvShell.kt') and
                   'val playing = isPageMedia(video)' in e[1])
        self.assertIn('DetectedVideoPlayback.plan',row[2])
        self.assertIn('detectedVideo = plan.requireVideo',row[2])
        self.assertIn('relatedMaster(selected, audioOnly = true)'.replace('relatedMaster','relatedVideoMaster'),row[2])
        retry = next(e for e in entries if e[0].endswith('PlayerScreenView.kt') and 'No safe related video source' in e[1])
        self.assertIn('retryRelatedMaster = false',retry[2])
        self.assertIn('callback.relatedVideoMaster',retry[2])
        self.assertIn('callback.onDetectedVideoUnavailable()',retry[2])
        self.assertIn('VideoPresentationWatch.Event.DIAGNOSTIC',retry[2])
        self.assertIn('VideoPresentationWatch.Event.FALLBACK',retry[2])
        self.assertIn('playbackAdvancing=true',retry[2])

if __name__ == '__main__':
    unittest.main()
