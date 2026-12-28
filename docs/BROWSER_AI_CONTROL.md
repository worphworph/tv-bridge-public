# Browser AI Control (optional, disabled by default)

## Architecture and workflow

The browser owns UI state, native operations and readback. The relay transports one
typed, bounded request and a receipt, with existing pairing and file-transfer
behavior unchanged. No separate process, polling loop, screen stream, or new
browser engine. Do not duplicate commands that already exist. The local
Browser AI Control setting controls the additional capabilities. Protocol 18
is advertised only when the new browser explicitly opts in; protocol 17/16 and
older clients keep their existing vocabulary. Keep the production Cloudflare
deployment unchanged while developing this source.

For every feature: inventory the real UI/model handler, reuse that handler,
preflight the whole group against current state, apply only the explicitly
requested operations, return per-operation results and final state, stop on
stale state or uncertain execution. Never replay uncertain operations.
Test the domain logic and server receipt validation before any combined APK
build. No individual APK compilation or signing per group.

## Navigation map and audit

| Task group | Existing operations / native surface | Work required |
|---|---|---|
| Page and DOM | page.state, page.locate, page.form, page.workflow, page.read, page.controls, page.inspect, page.dom_read, page.click/select/check/fill | Shared document transport for owned local HTML is implemented in source; verify on Shield. Source: page.copy verifies explicitly given visible text, optional Range selection and local clipboard. Mixed workflow can prefill a guarded form (up to 8 fields) and perform up to 3 subsequent verified clicks, in one request; same document identity required. Verify on Shield. |
| Page and tabs | page.open/back/forward/home/reload/stop/scroll/zoom, tabs.open/select/close/list, background open and open_state | Reuse existing operations. Source: tabs.batch closes, pins/unpins exact tab IDs or reorders a complete tab list (up to 25), existing pinned ordering preserved. |
| Menus and general settings | SettingsNavigator/SettingsScreenView/TvShell, native.ui read/apply/open | Source implementation: all ordinary settings categories are discoverable; explicit choice/toggle/slider changes in one request, named menu destinations (main/lower/site/settings/filters/adblock/bookmarks/downloads/history/site_data). Special-purpose fields/actions remain local-only until individually implemented. |
| Current site | browser.site_settings, browser.request_site_permission, browser.request_temporary_permission, page.site_view; SiteSettingsView | Read extended with view/player/data availability. Source: native.ui site_apply groups AdBlock, popup level, view, player and selected cookie/storage/cache clearing under expected site revision. One local confirmation for permission reductions or clearing site data; one reload after applying grouped changes. Verify on Shield. |
| AdBlock | native.filters, adblock.status/metrics/configure/lists.change/test/measure | Keep existing list-generation guards; use group operation rather than menu traversal. |
| Bookmarks | bookmarks.list/add/folder/update/delete/open | Existing query and folder tree access, create/rename/move/open, exact-item deletion. Source: list up to 50 with bounded output and continuation; exact-item bulk move/delete up to 25, preflight and per-ID readback. Folder deletion only when empty. Exact sibling reorder accepts the full ordered folder (up to 25 items), folders first; verifies final order via the existing repository. Larger folders require separately scoped moves. |
| History | history.list/delete | Source: title/URL and date range search, up to 25 bounded results with continuation, exact history ID to new tab. Do not claim playback history if browser only stores page visit. |
| Downloads | downloads.list/show/open/delete/import_received, downloads.recovery | Reuse current file/record and recovery guards. Audit batched selection and grouped list reads. |
| Video | video.panel (status/open/close/site auto; detected entries), media.status/play/pause/seek/exit_fullscreen | Source: existing media status/play/pause/seek/exit route to the active TV Bro player when enabled; media.configure speed/loop, media.pip, media.download, video.panel play by exact detected video ID. TV Bro reports available quality, audio and subtitle choices with a track revision; media.configure accepts grouped choices with that revision. Site players retain their existing media controls. No forced URL discovery or download of protected/live content. |
| Appearance | appearance.read/patch, SettingsNavigator | Reuse typed roles and existing confirmation. |
| Saved sessions, snippets, TTS | sessions.*, snippets.*, tts.* | Existing actions; audit need for grouping. |
| Private browsing/profile/security | Browser profile routing and local-only settings | No remote reading of incognito data or bypass of protected dialogs. Keep local user controls independent. |

## New settings contract (source, not yet deployed)

- `native.ui {mode:"read",group:"ALL"}`: inventory ordinary settings groups,
  rows and values/options for supported controls. `local_only` rows do not expose
  private field values.
- `native.ui {mode:"apply",changes:[{group:"APPEARANCE",key:"KEEP_SCREEN_ON",expected:"false",value:"true"}]}`:
  1–8 distinct explicit changes; verify every prior value before execution,
  check current value again per step, return actual readback. For choice rows
  use the selected index from the read response, not guesses.
- `native.ui {mode:"open",target:"settings",group:"SITES"}`: request one named
  menu. Site and site_data targets also require exact expected_url; the latter
  opens the current local clearing dialog, not a destructive action.

The operational tool map in TV Bridge Cloudflare should be updated only after
the complete acceptance suite and deployed schema agree. Never invent a
capability from this planning document: rows marked work required are not yet
implemented. No production deployment or APK build as part of this audit.

- `native.ui {mode:"site_apply",expected_url:"https://example.org/",expected_revision:"<site_revision>",site_view:"TABLET",player:"BUILT_IN"}`: use revision from browser.site_settings. Optional adblock_enabled, popup_level (0–3), clear_cookies/storage/cache. One explicit batch; read browser.site_settings after completion.

## Compact command map for the optional tool extension

Use the current protocol/capabilities once per session; when version 18 is
available and the user has enabled Browser AI Control, choose the relevant
operation directly. Do not add an extra discovery round trip for each button.

* Browser preferences: native.ui read → apply or open; current site:
  browser.site_settings → native.ui site_apply.
* Tabs: tabs.list → tabs.batch (close, pin, unpin, reorder); tabs.open_state
  for new navigation followed by state.
* Page task: page.state/controls/locate → page.form or page.workflow;
  page.read for visible text, page.copy for an exact fragment; screenshots
  only for actual visual inspection.
* Library: bookmarks.list → bookmarks.batch (move, delete, reorder) or
  bookmarks.folder; history.list with query/date bounds → history.open.
* Video: video.panel status → play by video_id; media.status →
  media.configure for track choices/speed/loop, or play/pause/seek/pip/download.
  Report unavailable controls for the actual player rather than guessing.
* Filters: native.filters and existing AdBlock operations.
* Downloads and saved sessions: use existing downloads.* and sessions.*.
  Reconcile delivery by command ID; never rerun an uncertain action.

This is a source-level map. The production relay and ChatGPT tool schema
remain unchanged until explicitly deployed; Android type checking and
on-device acceptance are still required before calling V66 verified.


## V66 — Shield acceptance, 27 Dec 2026

Verified:
- Signed V66 (versionCode 141) delivered via existing Termux GitHub downloader; 119,625,004 bytes, checksum verified by script; user installed. About build number and filter-list layout accepted by user.
- Production relay 0.18, protocol 18 after Browser AI Control enabled; existing pairing retained.
- native.ui read ALL: 55 settings across seven categories, 1.04 s; interface TV → Auto applied, local execution 8 ms; user confirmed.
- Example.org page read and site settings in one call (1.06 s), copy first visible paragraph (156 chars, selected true, 1.23 s), bookmark added (0.98 s).
- IANA new tab, zoom in/out requested and page reload verified; exact numeric zoom not returned.
- Local interactive test page: form input, select, checkbox, submit resulted in “Test Mariusza | Szybki | Włączony”; details opened and second option selected. Grouped form succeeded but workflow's click observation was false despite visible output; separate read confirmed effect.
- Wykop: top highlighted “Hity” links are horizontally arranged and not main-feed articles. DOM viewport order alone is insufficient. Read full document and use headings/section structure, not raw first three links. Native click did not reliably navigate; direct verified href navigation was used.

Open source-only follow-ups (no APK build until approved):
1. Home: search input lacks visible focus outline; engine chooser itself behaves properly. Preserve existing Home style, logical focus and actual input functionality. Test focus transfer between tiles/search/menu, after minimize and refresh.
2. Native interface state: explicitly report browser chrome visible/hidden, currently open menu/panel, and fullscreen page vs fullscreen media. Add direct show/hide and close settings/dismiss ordinary menus; retain current focus/menu state and protected flows.
3. DOM workflow: fix summary accessible label; verify visible static text/output as distinct from actionable labels, then use one grouped operation to open menu → find newly revealed option → click → verify. Do not replay unverified actions. Fix false positives/negatives in click observation and stale snapshots. Improve reading page structure (sections, order, geometry) for requests like third article in main feed, not third link in carousel.
4. Zoom: include actual before/after zoom percentage and current value in state, while retaining normal site-specific storage.
5. Termux download progress: deferred by user. Later, optional local progress events from existing pull.py to existing TV Bridge progress UI, at most once/second, no polling or new server/process. Keep download, checksum and generic repository behavior unchanged. Do not modify Termux now.

Source-only changes go to public browser main; Cloudflare relay extension remains in private main with existing opt-in. Tests must verify actual device behavior, not merely source or command acknowledgment.


## Follow-up source changes (not compiled or deployed)
- Details summary accessible names and exact newly visible output/status observation support existing grouped page.workflow. Regression tests passed.
- Explicit logical outline for selected Home search input even when author hover rules exist; chooser styling unchanged. Hardware retest required.
- Local Termux indicator receiver only while activity resumed; progress events are display-only, existing download and incoming transfer priorities retained. Action org.tvbridge.browser.TERMUX_DOWNLOAD_PROGRESS, fields id/name/written/total/state; states progress/finished/failed, total 0 denotes unknown size. Script has not been changed. After APK and sender verified, add optional sender events without modifying downloader and verify both known/unknown totals, progress and completion.
- Native UI source: protocol 19 opt-in extension for state and close (settings/main); reports chrome visibility, transitions, panels, page/media view. Address read/copy/set/replace operates on native editor with exact expected draft, no implicit navigation. Sensitive addresses redacted from read response; copy stays in local system clipboard. New modes are not advertised to protocol 18 browsers.
- Zoom: report real existing engine callback value when available; site settings expose stored host zoom separately from visual/pinch zoom.
- Desired later: grouped multipage forms, required-field/validation feedback, semantic page sections, reuse the existing local vault for named API keys and origin-specific passwords. User wants a one-time vault population for Stremio integrations (TMDB, MDBList, Trakt, Real-Debrid); no secret literals in public source, no account credential collection yet. Keep lightweight and do not store passwords in clipboard history.
- Tests: 206 JavaScript and 18 Python/source tests passed; Android rebuild and real-device UI acceptance still pending. No compilation or production update authorized for these follow-ups.

### Spatial and semantic layout snapshot (next build)

`page.state`, `page.inspect` and `page.controls` now return `layout`: bounded visible semantic groups, headings, list items, forms, parent IDs, and measured viewport CSS-pixel rectangles. Controls retain existing snapshot IDs and add `rect`, `region_id`, `dom_order`, and required/invalid flags when applicable. No domain-specific rules or background scanning. Generic directly headed containers are recognized too. DOM order is not visual order; use rectangles and group hierarchy together. The map is bounded, reports `limited`, and cannot claim to describe inaccessible frames or the entire offscreen document. The regression fixture distinguishes horizontal cards from a vertical feed and relates fields to their form. Android/Shield verification remains pending; no build or relay deployment requested.

### Local vault form workflow (next build, protocol 19)

On explicit `page.state {vault:"yes"}`, protected field labels and only metadata for matching current HTTPS-origin entries are returned. No passwords, API keys, or usernames are returned by this read. `vault.request_api_key` accepts up to eight exact field / entry / revision references; a single protected private handoff fills the group without submitting it. `vault.request_login` adds explicit `mode:register` for a new-password field and optional confirmation field. A local vault entry can opt in once to AI filling for its bound website, default off; the permission is checked again when accessing the secret. With opt-in login returns a local verified-fill observation. Non-opted-in entries still require one local confirmation; API keys retain isolated private handoff. Chromium now uses the existing isolated world for the protected native actions with the same mode guards as Gecko, with no new engine, background worker, plaintext relay route or extra WebView. Device validation with synthetic credentials, including private mode and registration, is required after the next Android build. Credentials for a third-party configuration origin must be explicitly bound to that origin when the user populates the vault. No real entries have been added. Source tests: 211 JavaScript, new protected-flow tests and existing native source checks pass; no APK or Cloudflare deployment yet.

### Visible native browser chrome (next build)

Native UI commands no longer inherit the page-read gate that rejects covered pages. Ordinary settings and toolbar can remain visible for native read/apply/address operations; protected dialogs, profile checks and active fullscreen media still apply. Explicit address edits close overlapping ordinary panels/drawer, preserve visible address bar and do not launch navigation. Interface state identifies the tab drawer separately; explicit close-main handles it. The underlying web page may be covered by its thumbnail while chrome is displayed, so page clicks use the existing page-ready path. Source regression verified; Android build and Shield test pending.

### Protocol 20: smart region fit (Chromium only)

An explicit standalone `page.zoom_fit` with `expected_url` and optional
`target: auto | form | main` performs one fit of the currently visible semantic
region. Auto prefers a clear form; ambiguous forms/main regions, fixed or
independently scrolling containers, unsupported engines and missing visual
viewport reject rather than guessing. The fit unions actual text Range boxes
(including adjacent heading, labels), visible controls and replaced content,
not full-width block rectangles. Initial/follow-up geometry uses the live
`visualViewport`, current document bounds and a short-lived same-node token.
The device pinches/scrolls the existing Chromium WebView, then reports the
observed visual zoom, viewport, region, center/scale limitations and whether
the full region fits. It does not modify HTML/CSS, submit/fill, reload, change
stored site zoom, or create another renderer. Manual `page.zoom` remains
unchanged; its generated-page visual zoom observation now falls back to the
actual viewport ratio because the isolated page has no TVBroZoom bridge.
The protocol 20 capability is negotiated only by devices with the new
`smart_zoom` flag. Android/Shield verification remains pending.

Protocol 21 adds an exact semantic zoom selection without arbitrary CSS selectors,
coordinates or clicks. To interpret a described region (for example, the table
on the right), first read `page.state`. Compare the returned layout node
`kind`, `label`, `rect` and parent hierarchy; only select a unique match.
Send standalone `page.zoom_fit` with `target:"region"`, the same
`document_handle` and `snapshot_id`, and the selected layout node's `id`
as `region_id`. For a returned actionable DOM element use `target:"element"`
and `element_id` instead. If more than one node could match, ask for clarification.
A replaced, moved, hidden, obscured, disconnected or expired selection is rejected.
Do not substitute another element or replay an uncertain zoom. As in protocol 20,
this is Chromium-only, and only verified full visibility is a completed effect.
Clients pinned to protocol 20 retain auto/form/main.

### Protocol 21: grouped native browser context and address navigation

Protocol 21 negotiation requires both `semantic_zoom:true` and
`native_ui_workflow:true` in addition to the protocol 20 flags. Protocol 20
retains its previous UI modes and edit-only address operations.

- `native.ui {mode:"context",open_main:true|false}`: observe the native browser
  interface and redacted address in one settled receipt. Opening is explicit.
  If settling cannot be confirmed, the receipt is `context_requested`, not a
  verified snapshot.
- `native.ui {mode:"address",operation:"go",expected_address:"..."}`: commits the
  exact expected address using native Go.
- `native.ui {mode:"address_workflow",operation:"set"|"replace",expected_address:"...",text:"..."}`:
  edit and commit Go in one native action. Replace additionally requires start
  and end offsets; the existing 2048-character limits apply. Use a fresh
  non-redacted address observation as the expected address.

Navigation receipts contain only character count, interface state and observation
flags, not the destination URL. A completed effect requires verified navigation,
matching target and preserved interface. Pending navigation, redirects, changed
browser/tab or unconfirmed interface are reported without asserting success.
Never automatically replay any requested or uncertain operation.


### Protocol 22: one described semantic smart zoom

Use standalone `page.zoom_fit` with `target:"described"`,
`document_handle` from current `page.state` and either an exact
`query` (2–300 characters) or `role` and `position`. Optional
role/position narrow an exact query. The fixed native role vocabulary covers
image/figure, heading/paragraph/section/article/main, header/footer, table,
aside/nav, form/group/control/block. It searches the current document once
within bounds, rejects ambiguous or exhausted searches, and preserves actual
DOM identity. Exact labels allow offscreen targets; left/right/top/bottom
refer to the current visible screen. Images resolve alt or associated unique
caption, not their link/caption box. Fixed/sticky panels are eligible only
when fully visible and unambiguously measurable; no document-centering
scroll for an anchored target, and native pinch is conservatively limited.
The existing maximum relative 3.5× becomes a clamp, not a rejection.
Only verified full fit reports completed; scale limits remain explicit.
No arbitrary selectors, page CSS changes, reload, clicks or extra renderer.
Protocol 22 requires `described_zoom:true` plus protocol 21 flags.


### Fourth optional site view (protocol 22)

`page.site_view {mode:"desktop_android"}` or
`native.ui {mode:"site_apply",…,site_view:"DESKTOP_ANDROID"}` selects
**Desktop (Android)**, an optional wide layout using the engine's genuine native
Android identity when User-Agent is Auto. Mobile, Tablet, Desktop and their
stored numeric values remain unchanged; explicit global User-Agent choices
remain separate. A site can still choose an Android-responsive layout.
Protocol 21 and older clients cannot request the fourth mode.


### Single-call native scenarios (protocol 22)

- `native.ui {mode:"address_workflow",operation:"set",expected_url:"<exact current page>",text:"<new URL>",open_main:true}`:
  verifies the actual current page, opens/settles chrome if requested, resolves
  the target, commits on the same logical tab and observes the result.
  A locally active draft is not overwritten by the URL guard. The exact
  `expected_address` variant remains available, with optional `open_main`;
  it preserves its existing user navigation preference. No extra context call.
- `page.zoom_fit {target:"described",expected_url:"<exact current page>",role:"image",query:"<caption>"}`:
  binds the first native probe to the actual document, then verifies the same
  object and document after zoom; no prior snapshot needed. A document_handle
  remains an alternative. Region/element numeric IDs still require their
  returned snapshot and handle.
- Existing `tabs.open_state`, `page.open_state`, `page.locate` with
  return_state and `page.workflow` already group the relevant ready/verify
  observation. Use those rather than separate open/read or click/read calls.


Described zoom recognizes exact normalized labels first, then unique informative
contiguous whole-token phrases (case, diacritics and punctuation normalized).
It does not guess synonyms or broad ambiguous words. A completed full bounded
scan is required before selection. Ambiguity returns at most five sanitized
candidate labels, semantic roles, document CSS-pixel rectangles and visibility
plus the top-ranked matching count, and performs no zoom. The chosen node and its
matched full normalized label are verified again during native zoom.
