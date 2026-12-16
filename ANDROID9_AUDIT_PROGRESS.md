# Android 9 compatibility audit — progress log

Worktree `/home/user/worktrees/android-ios`, branch `audit/android9-compat`, base `9885446`.
Everything here is **uncommitted and unstaged** by design. Liquid Games (`d3a6a03`) is read-only.

## Baseline (before any change)
- Primary repos clean: android-ios `9885446`, liquid-games `d3a6a03`. Worktree path and branch were free.
- Android SDK was not installed; installed to `/opt/android-sdk` (outside every repo): platform 34, build-tools 34.0.0, platform-tools (pulled in by Gradle).
- Baseline `gradle testDebugUnitTest assembleDebug lintDebug`: **117 tests, 0 failures/errors/skipped**; APK 16,605,684 bytes, SHA-256 `3647ee4f99fc721632b933d51d7a937252641cc0980ced8ff4b118e06c208be1`; lint **8 errors, 258 warnings**.
- Two earlier attempts failed with `429 Too Many Requests` from Maven Central (transient, environment), third passed.
- `python3 tools/check.py` (liquid-games): `OK: 28 games (25 downloadable)`.

## Discrepancies between the task text and the baseline (not blockers; recorded for the reviewer)
1. **No Gradle catalog discovery/validation exists at `9885446`.** `app/build.gradle.kts` never mentions the catalog; the app bundles `app/src/main/assets/games/games.json`, which differs from the sibling `../liquid-games/games/games.json` (sibling is newer, has `eaglercraft-zeus`). The guard is therefore new work, not a restoration.
2. **No `onRenderProcessGone` handling exists** in `GamesActivity`, and `closeGame` has no single owner/once-only destroy.
3. **No `2 x size + 16 MiB` free-space check exists** in `LargeGameInstaller`/`GameStore` (only `GameStore.freeBytes()`, which returns 0 on failure). The margin is introduced as specified.
4. No Robolectric dependency; tests use injected seams instead (see below).

## Phase A — catalog guard (done)
- `gradle/catalog-guard.gradle.kts` (new), applied from `app/build.gradle.kts`; task `verifyGameCatalog` hooked to `preBuild`.
- Source: `-PliquidGamesCatalog=<path>` (only picks the file; still validated; no sibling fallback; refused for Release tasks) else `../liquid-games/games/games.json`. No skip switch; `-x verifyGameCatalog` is rejected by a task-graph hook; task is never up-to-date.
- Rules mirror `check.py` static checks + GameCatalog.kt limits; plus structural JSON check (Groovy's parser accepts truncated `{` and trailing commas).
- Worktree has no sibling `liquid-games`, so builds here pass `-PliquidGamesCatalog=/home/user/liquid-games/games/games.json`.
- `CatalogGuardTest` (TestKit, scratch projects): 24 tests, all pass. Test-only dep `gradleTestKit()` added.
- Interpretation note: "sibling precedence" = with no override, the sibling is the only file consulted; an explicit override replaces it (never falls back).
- Known drift (warn-only): bundled `assets/games/games.json` differs from the sibling (pre-existing).

## Phase B — renderer lifecycle (done)
- New `games/RendererGuard.kt` (+ `WebHandle` interface): the single owner of a WebView's shutdown. `destroy()` runs once, only from `finishClose()` (after the fade) or `hostDestroyed()`. After renderer death the only call the WebView receives is `destroy()`.
- `GamesActivity`: `onRenderProcessGone` (API 26+) returns true, closes the game once, shows a notice; all `loadUrl/evaluateJavascript/onPause/onResume` go through the guard; fade end-action is idempotent; `onDestroy` force-destroys games still fading. Immersive/orientation/Back/cutout code untouched. No timers or delays added.
- `RendererGuardTest`: 12 tests (fade completion, death during fade, activity destruction during fade, repeated close, repeated callbacks, no ops on dead renderer, exactly-once across all trigger orderings).
- NOT covered by tests: the Activity wiring itself (no Robolectric; adding it needs large android-all downloads). Reviewed by reading only; needs a device run.

## Phase C — large-game storage recovery (done)
- New `games/LargeGameStorage.kt` (injectable `LargeGameFs`, `StorageProbe`, classification, recovery engine) + rewritten `LargeGameInstaller.kt`. Public API unchanged (`install` gained two defaulted params; `recover`, `checkSpace`, `requiredFreeBytes` added; `remove` now also clears staging/backup).
- Checksum record `index.html.sha256` (`sha256=..\nsize=..\n`) is written (atomic tmp+rename) inside staging before the folder rename, so it travels with the data. States: ABSENT/EMPTY/BROKEN/VERIFIED/UNVERIFIED (+UNKNOWN = refuse).
- Recovery deletes only provably worthless data (BROKEN/EMPTY) or leftovers superseded by a copy that is verified AND equals the catalog's file; unverified/ambiguous data and folders of unknown files are preserved; unreadable storage => refuse, no mutation. Idempotent.
- Free space: `2*size + 16 MiB`; unknown/failed measurement refuses (before download and again before staging).
- Startup recovery only for games with leftovers (never re-hashes a healthy install). `isInstalled` stays hash-free; a copy whose length contradicts its own record counts as not installed.
- `LargeGameInstallerTest`: 36 tests incl. crash-at-every-step sweeps (replacement, first install, legacy replacement).

## Phase D — Android 9
- minSdk 28, targetSdk 28, compileSdk 34, Java/Kotlin 17: unchanged. Manifest: no diff. Dependencies: only test-only `gradleTestKit()` added.
- Lint (NewApi etc.) reports no new finding; `onRenderProcessGone` is API 26. No API 29+ calls added. File ops are java.io only.
- NOT TESTED: any physical Android 9 device or emulator, real WebView renderer kill, real StatFs/ENOSPC behaviour, SD-card storage.

## Phase E — results
- Command: `gradle --no-daemon -q clean testDebugUnitTest assembleDebug lintDebug --continue -PliquidGamesCatalog=/home/user/liquid-games/games/games.json`
- 189 tests (117 baseline + 24 + 12 + 36), 0 failed, 0 errors, 0 skipped. Build OK.
- Lint: 266 issues, 8 errors / 258 warnings, identical per-id to baseline (one new `UsableSpace` warning was suppressed with justification).
- APK: 16,782,911 bytes, SHA-256 `6088fbed8e886f8cc7208d92a61070492f31f7e499dbc21e8ecae7abaa45ea11` (baseline 16,605,684 / `3647ee4f...`).
- `python3 tools/check.py` (liquid-games): `OK: 28 games (25 downloadable)`. Zeus file SHA-256 still `9bc7585e...3163`, matches catalog.
- Real project without the override fails at `verifyGameCatalog` (no sibling in a worktree); `-x verifyGameCatalog` is rejected.
- Gotcha fixed: repo `.gitignore` has `build/`, which would have hidden a test in a `build` package; test lives in `gradleguard`.
