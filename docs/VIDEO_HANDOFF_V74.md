# Video handoff V74 (source-only candidate)

Reported and reproduced on Shield in V73: the internal Media3 player initialized AAC only in Mobile and Desktop (Android); ordinary Desktop could initialize H.264 + AAC. The selected URL/manifest was not exposed in logs. Do not assume a specific site or extension.

Scope: selectable Mobile and Desktop (Android) only, in Gecko and Android WebView. Tablet and Desktop selection remain as V73. Explicit Videos-panel playback remains unchanged, including audio-intended choices. No change to User-Agent, cookies, Referer, TLS, fullscreen surface or codec selection defaults.

- Parse positive HLS master role evidence (TYPE=AUDIO, CODECS and RESOLUTION); preserve unknown types, mixed streams, existing V73 grouping. Skip positively audio-only MSE choices only for video handoffs in affected modes.
- Native player checks real Media3 READY and selected/supported video tracks. A stable audio-only/unsupported-video state or pre-first-frame error returns to the existing site player once, at the original handoff position; no guessing unrelated sources or merging audio/video. First-frame success disarms the guard. Existing auto fallback remains.
- Bounded grace: 1200 ms of stable READY evidence. Buffering or paused playback clears grace. Explicit opens, other modes, and PiP adoption do not arm the guard.
- Not a guarantee of native playback where the page does not expose a complete playable video manifest. In that case the fallback preserves viewing rather than a black player. Track metadata must determine any future retry; no arbitrary same-folder URL construction.

Regression tests cover mode isolation, mixed manifests, audio-only masters, unknown fMP4, late successful video, unsupported or unselected video, explicit audio, repeated fallback, and pause/close. Existing parser fixture now verifies role metadata alongside original absolute URI set.

Source reviewed against V73's pinned upstream commit c432d0453da605a25fc23dc3ba5c41f789b8100c. No build/test execution. Actual Shield acceptance: repeat same film on all four modes; ensure Mobile and Desktop Android either display native video when available or safely return to website, and ordinary Desktop/Tablet remain unchanged. Check manual explicit audio selection and active playback after first video frame.
