# TV Bridge

TV Bridge is an Android TV browser derived from [TV Bro](https://github.com/truefedex/tv-bro) with its own name, application ID, and artwork.

**Unsigned source build; not an installable release until independently signed.** This repository contains a source-only overlay and a generic Cloudflare relay. It has no device-specific factory endpoint, device token, signing key, production deployment configuration, old private workflows, or private build artifacts.

## Build

The Android overlay targets TV Bro v3.2.0 at pinned upstream commit `c432d0453da605a25fc23dc3ba5c41f789b8100c`. The manual unsigned build workflow only runs when the repository is public. The output is deliberately unsigned and must not be installed until signed independently. No private credentials are accepted by the public overlay. A normal signed Android update requires the same package ID and existing signing certificate, and retains locally saved settings.

The bridge can be paired via the existing in-app setup screen using the user's chosen HTTPS relay and their device credential. The source does not include any user's real relay configuration.

## Third-party notices

TV Bro's original copyright and redistribution terms are included in `LICENSES/TV-Bro-LICENSE.md`. The scriptlet build pins uBlock Origin source; its GPL license is included in `LICENSES/uBlock-Origin-LICENSE.txt`. Third-party notices for KMPwright, Change Detection and ColorResourcesLoader are retained under `android/`. The original TV Bridge contributions in this public source snapshot are provided under GNU GPL version 3 or later (see `LICENSE`); material from third parties retains its original copyright, license, and other applicable terms. See [third-party notices and source locations](THIRD_PARTY.md).

### Downloads location

New TV Bridge file receives are published atomically to Android's public **Download**
directory (`/sdcard/Download`) through MediaStore. Existing files and records in
`Download/TV Bridge` remain valid; no files are moved, overwritten, or removed during
the cutover. Recovery checks the exact recorded URI, ownership, size and hash in
either location. Explicit imports inspect only completed app-owned entries in those
two locations; export remains restricted to an explicitly selected completed
download record.

On Android 11 and later, Android's folder picker cannot grant the Downloads root.
The Downloads panel requests **All files access** only through Android's settings.
After the user enables it, the local panel lists completed direct children of
Download and the exact former TV Bridge folder without scanning other folders.
It skips hidden/partial files and directories and merges exact existing history
records. Declining keeps browser-owned history and any existing legacy SAF grant.
No new background service or periodic polling is added.

Direct TV Bridge file receives also publish the existing local transfer progress
contract to Luncher Shield (explicit package-targeted broadcast, actual received
bytes, rate-limited updates, final completion/failure). This does not change
pairing, the server transfer protocol, or the browser's own progress display.
