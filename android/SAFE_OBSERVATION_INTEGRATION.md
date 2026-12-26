# v53 observation source-only overlay

After existing BridgeActions/BridgeDocument source generation, import `bridge_safe_observation.py` in apply_patch.py.
- Wrap the read of BridgeActions.inc.kt with `safe_observation.actions(...)` when inserting into MainActivity.
- Wrap BridgePageTools.inc.kt with `safe_observation.page_tools(...)` when inserting into TvShell.
- Apply `bs = safe_observation.shell_interface(bs)` after existing bridgeReaderReady insertion.
- Wrap BOTH reads of BridgeDocument.js (Gecko generic content.js and Chromium asset) with `safe_observation.document(...)`.
- Add BridgeSafeObservation.kt to native source copy names; add BridgeSafeObservationTest.kt to native test copy list.
- No worker schema edit here. Actions: browser.screenshot(expected_url), page.dom_read(expected_url,scope,max_chars).
- Fail closed normal HTTP(S), private/auth locations, unsaved/unowned generated or local documents, inaccessible engine, visible native/search/DOM modal, potentially private forms/media/shadow content. Screenshot may show normal chrome and tabs, uses only own activity window PixelCopy 960x540 <=256KiB JPEG; no point-click handle. DOM is a sanitized structural snippet (not raw HTML), never uses outerHTML, attributes or URLs in output. No system screenshot or background service.
- A screenshot of the exact saved, owned generated Home is allowed with the native alias/revision and foreground guards, no DOM inspection or script injection; other generated documents are refused. CSS metadata samples at most eight visible structural nodes with safe typed colors, geometry, top margin/padding, row gap, display/position/font; script metadata only bounded aggregate counts. No arbitrary third-party HTML/CSS/JS source export. Tests source only prepared; no execution/build/deployment.
