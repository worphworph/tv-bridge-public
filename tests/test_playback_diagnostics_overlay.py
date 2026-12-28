import ast
import pathlib
import unittest

class PlaybackDiagnosticsOverlayTest(unittest.TestCase):
    def test_diagnostics_use_detected_entry_and_native_player_without_url_logging(self):
        root=pathlib.Path(__file__).resolve().parents[1]/'android'
        overlay=(root/'playback_diagnostics_overlay.py').read_text()
        parsed=ast.parse(overlay)
        apply=next(n for n in parsed.body if isinstance(n,ast.FunctionDef) and n.name=='apply')
        changes=next(n for n in apply.body if isinstance(n,ast.Assign) and
                     any(isinstance(t,ast.Name) and t.id=='changes' for t in n.targets))
        entries=ast.literal_eval(changes.value)
        row=next(e for e in entries if e[0].endswith('TvShell.kt') and 'origin=detected' in e[1])
        self.assertIn('PlaybackTrace.detected(mode',row[2])
        self.assertIn('diagnosticTrace = trace',row[2])
        self.assertNotIn('videoHandoffGuardEnabled',row[2])
        native=next(e for e in entries if e[0].endswith('NativePlayer.kt') and 'player.addListener(listener)' in e[1])
        self.assertIn('player.addAnalyticsListener',native[2])
        trace=(root/'BridgePlaybackTrace.kt').read_text()
        self.assertIn('onVideoDecoderInitialized',trace)
        self.assertIn('onRenderedFirstFrame',trace)
        self.assertIn('renderedOutputBufferCount',trace)
        self.assertIn('responseCode',trace)
        self.assertIn('onPositionDiscontinuity',trace)
        self.assertNotIn('loadEventInfo.uri',trace)
        self.assertNotIn('error.message',trace)
        self.assertNotIn('video.url',trace)
        self.assertNotIn('requested.url',trace)
        self.assertNotIn('chosen.url',trace)
        self.assertNotIn('mediaItem.localConfiguration',trace)
        self.assertIn('MAX_EVENTS = 64',trace)
        self.assertIn('MAX_CRITICAL_EVENTS = 32',trace)
        self.assertIn('TV_BRIDGE_PLAYBACK_DIAGNOSTICS", "0"',overlay)

if __name__=='__main__':
    unittest.main()
