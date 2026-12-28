# V75 detected-video handoff candidate (source only)

The reported failing entrypoint was VideosPanel, not the handoff path addressed by V74. Both use the same native Media3 player, SurfaceView and captured PageVideo headers. The mobile and desktop Android modes use Android browser identity; ordinary desktop uses desktop identity. Exact failing URL/manifest is not yet proven.

Changes are scoped to Mobile and Desktop (Android), detected video entries with positive video evidence or belonging to the active real-video frame. Standalone audio, ordinary Desktop and Tablet retain original handling. The actual VideosPanel callback now runs DetectedVideoPlayback, passes explicit required-video intent to PlayerScreenView, and logs sanitized entrypoint/track state (no URLs, cookies or tokens).

The master resolver uses only raw captures from one exact frame: a unique already-captured HLS master explicitly listing the chosen rendition and positively declaring a video variant. Before playback, only a positively audio-only rendition can be replaced. After Media3 proves video cannot be played, allow one exact related-master retry at original position with the master's own headers and site filter. No guesses by filenames/folders, no arbitrary mixing of audio/video streams. The existing bounded manifest reader may inspect up to eight related captures; its existing per-page limit remains. A first frame disarms retry and fallback.

If no complete usable related master is known, resume original page playback for the active film, or return to the detected list with a clear message instead of a black player. This does not claim native playback when the page never exposed a usable source.

Tests cover actual detected entrypoint wiring and policy, mode isolation, explicit audio, raw frame relationship, mixed and audio-only child, exact master headers, ambiguous/cross-frame rejection and bounded retry. VersionCode150. No CI/build executed yet. Hardware acceptance must use the same detected-film row in all four modes and confirm sanitized origin=detected, selected/available video tracks and first frame/retry/fallback.
