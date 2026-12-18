# PvP implementation progress — android-ios (branch feature/pvp-world)

## Git state
- Base commit: 98854460cc75b8ae8ebbf35a93fe323550223d6b (origin/main). Worktree: /home/user/android-ios-pvp. Primary /home/user/android-ios untouched (clean).
- Rules: no stage/commit/push/merge/PR/reset. Changes stay uncommitted.
- Companion: /home/user/liquid-games-pvp (feature/pvp-world-games, base d3a6a03).

## Verified Zeus facts (read-only inspection of large/eaglercraft-zeus.html, sha256 9bc7585e...3163, build 5aadecdd5d2b7ccf)
- TeaVM Wasm-GC port of modern Minecraft; client 107 MB raw Wasm, mesh 15 MB, integrated server 42 MB in a Worker.
- Wasm exports only `main` + TeaVM glue: no entity/bot/match hooks. Lua/Wasm mod system (mc.arch.zeus.*) exists in the CLIENT module only.
- Multiplayer uses Wisp transport; worlds in IndexedDB `worlds`/`filesystem` (origin appassets.androidplatform.net).
- Conclusion: server-authoritative bots cannot run inside Zeus singleplayer. Zeus is never modified.

## Architecture
engine/ (deterministic, pure JS) <- bots/ <- games/pvparena (UI) ; training/ and server/ reuse engine. See plan sections 2-12.

## Status
Written, NOT yet compiled or unit-tested: games/pvp/{AtomicFiles,PvpWorldStore,PvpDevicePolicy,PvpModelValidator,PvpStorageReport}.kt and a 6-line `deviceInfo()` bridge in GamesActivity.Host. Android SDK (platform 34, build-tools 34) is installed at /opt/android-sdk-pvp for `gradle testDebugUnitTest`. No manifest or dependency changes. Zeus world conversion: BLOCKED (original worlds live in WebView IndexedDB; copy not demonstrated). Android 9, 1 GB device, physical device: NOT TESTED.

## Zeus source search (user lifted the "do not modify Zeus" rule and asked for a built-in PvP server, new or from a real world)
- Searched online. Found base source: https://github.com/wieawiheawie/Eaglercraft-26.2-source (shallow-cloned read-only to /home/user/wieawiheawie/...). It has target_teavm_wasm_gc (client), _server (singleplayer server worker), _mesh, platform code, 14.9k Java files. It does NOT contain mc.arch.zeus.* (0 files): Zeus's Lua/Wasm mod system, cloud saves and perf layer are not in it.
- Zeus mod API examples (client-side Lua only, MIT): https://github.com/MadanaSnake/eaglercraft-mods
- Build needs: the official Minecraft 26.2 client.jar (not obtainable from this sandbox), Java 25, ~10 GiB build budget, 30-45 min.
- No Zeus source found. Provenance/licensing of third-party forks of decompiled Mojang code is unverified.

## Android injection of the Zeus PvP Arena mod (this worktree)
- `games/pvp/PvpModInjector.kt` + `GamesActivity` hook (17 lines) + `assets/pvp/preinstall.js` + `PvpModInjectorTest` (10 tests). Only game id `eaglercraft-zeus` (large) is injected; script is size-capped and validated (no network/eval/DOM-injection primitives) and fails closed.
- Verified on the JVM: `testDebugUnitTest` 127 tests, 0 failures; `assembleDebug` OK; asset in the APK identical to the source; no manifest/permission/dependency/build-file change.
- NOT TESTED: any Android device or emulator (WebView version, document-start support on Android 9, first launch, 1 GB RAM).
- Earlier `games/pvp/*.kt` storage classes compile now, but have no unit tests yet.
- Gradle needs the Google Maven Central mirror in this sandbox (HTTP 429 from repo.maven.apache.org); done with an init script outside the repo.

## Android emulator + storage tests (update)
- JVM (Gradle `testDebugUnitTest`): 68 new tests (AtomicFiles 16, PvpWorldStore 23, PvpDevicePolicy 9, PvpModelValidator 16, PvpStorageReport 4). They found a real bug in `PvpWorldStore.recover()` (a verified copy was rolled back when `worlds/` was missing); fixed.
- Emulator: Android 9 (API 28) x86_64 google_apis, software emulation only (no KVM; arm64 image refused). Environment tag: Android-emulator, NOT a physical device, NOT 1 GB RAM.
  - PASS: launcher and Games screen run; Zeus card listed; detail sheet and Play open the game page.
  - FINDING: emulator WebView is Chrome 69. Zeus cannot run there (WebAssembly.Compile on main thread, SyntaxError, `__eagPrepareInlineAssets` missing). Zeus on a WebView >= 119: NOT TESTED.
  - PASS (partial): with the `onPageFinished` fallback injection the leveldb log under `app_webview/IndexedDB/https_appassets.androidplatform.net_0...` contains `zeus/mods.json` and `zeus/mods/pvp_arena.zip`. Before this fix nothing was written (onPageStarted ran in the wrong document). That Zeus then loads the mod is NOT TESTED (it cannot boot).
- Still NOT TESTED: physical device, Zeus on modern WebView, 1 GB RAM behaviour.

## v0.5 close-out
`assets/pvp/preinstall.js` regenerated (102,486 B, `--check` identical) with the mannequin-bot mod; 195 JVM tests still pass. Final report: PVP_FINAL_REPORT.md.
