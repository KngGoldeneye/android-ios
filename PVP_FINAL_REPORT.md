# Liquid Home PvP World: final report (uncommitted working-tree state)

Status words: PASS / PARTIAL / BLOCKED / NOT TESTED. Env tags: JVM, Node, DESKTOP-Chromium (headless, real Zeus build), Android-emulator (Android 9, software). Nothing was tested on a physical device.

## 1. Summary
Two products: (a) standalone landscape PvP game with deterministic engine, AI bots, training, multiplayer server (liquid-games `games/pvparena`, `engine/`, `bots/`, `models/`, `training/`, `server/`); (b) a "PvP Arena" Lua mod for the real Eaglercraft 26.2 Zeus (`zeus-mod/`), preinstalled by the Android launcher. Android Kotlin: safe storage, device policy, model validation, mod injection.
## 2. Repos / branches
liquid-games-pvp (`feature/pvp-world-games`, base d3a6a03) and android-ios-pvp (`feature/pvp-world`, base 9885446). Earlier work was pushed once to `claude/sleepy-lamport-i6g43a` at the user's instruction (liquid-games db9532e, android-ios 0463003). Later work is uncommitted. Primary checkouts untouched.
## 3. Feature matrix
| Feature | Status | Evidence |
|---|---|---|
| Deterministic engine, modes, replay | PASS (Node) | engine 20/20 |
| Bot AI + 4 difficulty levels | PASS (Node, desktop numbers) | bots 18/18, monotone win rates |
| Training + model export | PASS (Node) | models 8/8; model only shipped if it beat baseline |
| Model import validation | PASS (JVM + Node) | PvpModelValidatorTest 16, models 8 |
| Standalone game UI, landscape | PASS (Chromium) | tools/test/pvparena.test.js, check.py 29 games |
| Multiplayer server (authoritative) | PASS (Node, local) | server 9/9; no public/physical test |
| Zeus mod preinstall (clean first boot, reboot, no clobber) | PASS (DESKTOP) | FINDINGS.md |
| Zeus lobby, 5 game types, 10 arenas, levels, kits | PASS (DESKTOP) | FINDINGS.md, lua-test.py ALL OK |
| Player-like bots (mannequin) + server brain | PASS (DESKTOP, Dojo+team); PARTIAL overall | v0.5 section; no pathfinding, other arenas not re-run |
| Real world path (copy-first, original untouched) | PASS (DESKTOP) | marker block untouched; no-cheats abort |
| Friend multiplayer via LAN relay | PARTIAL | mod-less guest joined by code, server-side buttons, two bot-driven clients; two HUMANS NOT TESTED |
| Mods running during LAN | BLOCKED | Zeus pauses mods in LAN; not changeable without patching Zeus |
| Storage on device (chunks) | PASS (measured) | ~2.4-3 MB first arena, ~0.6 MB each further; cleanup does not free chunks |
| Safe world storage (copy-first, atomic, recovery, ENOSPC) | PASS (JVM) | 23 + 16 tests |
| Device policy (low-RAM tiers) | PASS logic (JVM 9) ; behaviour on 1 GB device NOT TESTED |
| Android mod injection | PARTIAL | injector tests 10; emulator: records written to WebView IndexedDB; Zeus loading the mod on Android NOT TESTED |
| Zeus on Android 9 | BLOCKED on stock WebView 69 | needs WebView >= 119; modern WebView NOT TESTED |
| Launcher/Games UI on Android 9 | PASS (emulator only) | screenshots |
| Physical device, 1 GB RAM, thermal | NOT TESTED | |
| Human playtest (parkour, LAN match) | NOT TESTED | autopilot/bot-driven only |
## 4. Test totals
JVM 195/195 (127 pre-existing + 68 new); Node engine 20, bots 18, models 8, server 9; Chromium pvparena suite pass; Lua harness 60+ checks ALL OK; real-Zeus scripted runs listed in zeus-mod/FINDINGS.md.
## 5. Honest limits
Zeus mods are client-only: bots are command-block driven (not server-AI), no pathfinding (mazes can trap bots); Lua match logic pauses in LAN; Zeus needs WebView >= 119; emulator was software x86_64 (not physical, not 1 GB).
## 6. Security / validation
No manifest, permission or dependency changes (diff vs base empty). Injection fails closed (size cap, shape, forbidden primitives, Zeus-only). Model import is data-only JSON with caps. Paths are canonical-checked; recovery never promotes a corrupt copy.
## 7. Git
No force operations, no merges/PRs. One push at the user's instruction (see 2). Zeus HTML never modified.
## 7b. Android limits (v0.7.1)
Default 2 bots, max 4, low-end mode on by default, styles Sword / Axe / Pot / Mixed only. Mace and elytra-mace do not work; crystal and cart are hidden for cost. Device cost NOT TESTED.
## 8. What remains (needs the user)
Physical Android 9 run (WebView version check first); two-human LAN match; human parkour/feel tuning; launcher check that shows "update WebView" when < 119; optional independent audit.
