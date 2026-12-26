# Third-party code and corresponding source

TV Bridge uses TV Bro source code, not the original app name or icon. This repository contains the TV Bridge overlay and the build and test instructions. Source for the exact dependencies compiled into the APK is available from:

* TV Bro — [pinned source](https://github.com/truefedex/tv-bro/tree/c432d0453da605a25fc23dc3ba5c41f789b8100c), Fedir Tsapana; [original license](LICENSES/TV-Bro-LICENSE.md).
* uBlock Origin — [pinned original source](https://github.com/gorhill/uBlock/tree/0bfe527faaf1a204d893c1431ee18e915055c173), Raymond Hill and contributors; [GPLv3](LICENSES/uBlock-Origin-LICENSE.txt). The build extracts 19 scriptlets and their helpers with `rust/adblock-jni/tools/assemble-scriptlets.mjs`.
* Brave adblock-rust — [crate source version 0.13.7](https://crates.io/crates/adblock/0.13.7), [MPL 2.0](LICENSES/Brave-adblock-rust-MPL-2.0.txt); native filtering engine.
* KMPwright, Change Detection, ColorResourcesLoader — original license and attribution files are preserved under `android/`.

The build generates the existing About / third-party notices and includes the applicable license texts. The public workflow uses the exact TV Bridge commit and upstream revisions recorded in its artifact; follow [the build workflow](.github/workflows/build-unsigned.yml) to reproduce it. The unsigned APK has no device-specific token, relay endpoint or signing key. Third-party material retains its original rights and notices. No claim is made to third-party copyright or trademarks.
