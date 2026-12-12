# Liquid Home: an iOS-style "Liquid Glass" launcher for Android 9

A lightweight home-screen replacement for Android 9 (API 28) phones with small screens (built for a
3.0" 480×854 FWVGA phone with a quad-core CPU and 1–2 GB RAM). It's written in Kotlin with native
Views, `Canvas` and `RecyclerView`. It doesn't use Compose or AppCompat.

| Area | What you get |
|---|---|
| Home | 4×4 (default) or 3×4 grid (taller phones get extra rows automatically), 8sp labels, floating Liquid Glass dock (4 icons), "Search" page pill that turns into page dots while you swipe, spring paging (`SpringAnimation`, `DAMPING_RATIO_NO_BOUNCY` / `STIFFNESS_MEDIUM`) |
| Icons | Every icon is masked to a continuous-curvature squircle with a specular rim. Phone, Messages, Camera, Settings, Gallery, Browser, Clock, Calculator, Play Store, Mail, Calendar (shows the live date), Music, Contacts, Files, Maps, Notes, Weather and more use the bundled `res/drawable-nodpi/ic_ios_*.png` artwork; other apps get the generic tile |
| Edit mode | Long-press an icon or empty space. Icons wobble ±2.2° on staggered sine waves, show "–" badges (Remove from Home / Delete App / App Info), and can be dragged across pages and into the dock. Drop one app on another to make a folder (2×2 or 3×3 preview). "+" opens the widget gallery |
| Widgets | Clock (analog, live second hand), Weather (real data from open-meteo, no API key), Battery ring, Calendar (next event), and an extra-large 4×2 Dashboard |
| Liquid Glass | `LiquidGlassView` samples the wallpaper behind itself (sharp and pre-blurred layers via `BitmapShader`), adds a tint, refraction gradients and a 1px `#4DFFFFFF → #0DFFFFFF` rim. The blur is done once per wallpaper (RenderScript, with a StackBlur fallback), never per frame |
| Status bar & Dynamic Island | Drawn by the launcher: bold tabular clock, cellular bars, Wi-Fi fan, and a capsule battery with the percentage inside (green when charging, yellow in Low Power, red when low). A black Dynamic Island pill sits over the camera hole (nudge and resize it in *Settings → Dynamic Island*) and plays the Face ID animation on unlock. An iOS-style volume HUD appears when you press the volume keys and can be dragged |
| Gestures | Swipe down at top-right: **Control Center**. Swipe down at top-left/centre: **Lock Screen / Notification Center**. Swipe down mid-screen: **Spotlight**. Swipe left past the last page: **App Library**. Swipe up from the home indicator: **Home**. Swipe up and hold: **App Switcher**. Swipe right from the left edge: back |
| Control Center | Round connectivity buttons (Airplane / Cellular / Wi-Fi / Bluetooth), Now Playing, screen mirroring and Focus tiles, tall vertical brightness and volume sliders, flashlight, rotation lock, silent, Do Not Disturb, timer, calculator, camera, QR scanner, settings |
| Lock Screen | Stock iOS 27 layout: small date over a very tall translucent glass clock (~64% of the width wide, ~68% tall) on the default Titanium wallpaper, no widget strip or hint text, notification stack (swipe to dismiss), flashlight and camera circles, Face ID animation that starts when you release the swipe and finishes when Android confirms the unlock |
| Settings app | iOS-style grouped pages with gradient icon tiles: Appearance (Light / Dark / Automatic, custom font), Wallpaper (11 built-in wallpapers drawn in code, incl. 7 iOS 27 silk-fold colourways, plus a gallery picker), Dynamic Island, Liquid Glass translucency slider (Clear Glass to Tinted Frosted, applied live everywhere), Home Screen & App Library (grid size), iOS Lock Screen, Haptics, PIN-protected Digital-Detox app hider, permissions, and live Wi-Fi / Bluetooth / Mobile Data / Display & Brightness / Sounds & Haptics / Battery pages with quick links into Android settings |

## What Android 9 doesn't allow (and what the launcher does instead)

* **Airplane mode and mobile data can't be switched by third-party apps.** Those buttons open the
  matching Android settings screen. Wi-Fi, Bluetooth, flashlight, brightness, volume, silent mode and
  rotation lock do switch directly.
* **The real Android status bar can only be hidden, not removed.** The launcher hides it with
  immersive-sticky mode. A swipe from the very top edge still briefly shows Android's own bars. With
  *Settings → Block Android Pull-Down Shade* on (the default), the launcher closes Android's
  notification shade as soon as it opens (uses `EXPAND_STATUS_BAR`). Inside other apps, Android's own
  bars and navigation come back. Only the launcher's screens are fully iOS-styled.
* **App Switcher**: a launcher can't read other apps' task snapshots on Android 9. Instead, each time
  you open an app the launcher keeps a small picture of *its own* screen at that moment (home page,
  folder, Spotlight...) and shows it on that app's card, with the app's icon and name above it. Until
  an app has been opened once from the launcher, its card shows the icon on a dark tile. The
  thumbnails are sized to the screen (60% scale, at most 720 px on the long side), kept in an
  LRU memory cache plus JPEGs in the app's cache folder, and deleted when a card is swiped away or
  drops out of the 12-app history. Cards size themselves from the window's aspect ratio, so they fit
  a 3" 480×854 phone and a tall modern one alike.
* **Lock Screen**: the iOS lock screen appears when the screen turns off while the launcher is open.
  If you set an Android PIN or pattern, swiping up calls `KeyguardManager.requestDismissKeyguard`, so
  your real PIN is still required and security isn't weakened. The Face ID pill plays when Android
  reports the unlock.
* **Fonts and artwork**: Apple's SF Pro font and Apple's icon artwork are licensed to Apple and can't
  be bundled. The launcher bundles Inter (SIL OFL, the closest free match to SF Pro) in five weights
  (`res/font/inter_*.ttf`) and falls back to Android's Roboto if loading fails. To use SF Pro on your own
  phone, pick your `.ttf` under *Settings → Appearance → Font* (it's copied into the launcher's private
  storage and applied after a restart). The icons are the launcher's own iOS-style artwork.

## More iOS behaviour (latest round)

- **Accessibility** (Settings → Accessibility): Reduce Transparency (opaque materials), Reduce Motion (critically damped springs), Increase Contrast.
- **Focus** (Control Center tile, Settings → Focus): Do Not Disturb / Sleep / Personal / Work with allowed apps and schedules, a Lock Screen pill, and notification filtering in the launcher. Grant *Do Not Disturb access* to also switch Android's own DND.
- **Lock Screen**: long-press to edit the clock (weight tiles, height, Glass | Solid, colour); notifications are grouped per app with "N more from App" stacks and long-press quick actions.
- **StandBy** (Settings → StandBy): while charging and lying on its side, a big digital / analog / numerals clock; Night Mode turns it red in the dark. Works only while the launcher is in the foreground.
- **Live Activities**: music, timer, stopwatch and a charging flash in the Dynamic Island.
- **Home Screen**: Automatic/Light/Dark/Tinted/Clear icon styles, parallax wallpaper, dim and blur, app open/close zoom, Notes / Reminders / Photos / Activity / Stocks / Month Calendar widgets.
- **Spotlight and Siri**: iOS-style keyboard drawn by the launcher (Settings → Sounds → iOS Keyboard, with key clicks), mic button that opens Siri (edge glow, uses Android's speech recognizer; "open <app>" or web search). Text prompts use an iOS alert; Share sheet and "Share App"; Silent Mode HUD and mic/camera privacy dots.

## Latest round: suggestions, badges, notification stacks, emergency, tones and a keypad unlock

- **Siri Suggestions from real app usage** (Settings → Siri & Search): with *Usage Access* granted, Spotlight and the App
  Library rank apps by how recently and at what time of day (and weekday vs weekend) you open them, from Android's own usage
  history of the last 14 days. Without it, the launcher falls back to counting launches from its own Home Screen. Only package
  names and open times are read; nothing leaves the phone.
- **Notification badges** (Settings → Notifications): red number badges (with a pop-in) or small dots on Home Screen icons,
  folders and Spotlight suggestions, off per app or globally. Apps silenced by the active Focus show no badge.
- **Lock Screen notification stacks**: one app's notifications collapse under its newest card with two layers peeking out
  and a "N more notifications" caption. Tap to fan out ("Show Less" and a clear button appear), swipe to clear the group.
  Turn off with *Stack by App*.
- **Search suggestions**: Spotlight adds web completions while you type (DuckDuckGo, switchable under Siri & Search, the only
  thing in the launcher that sends what you type to a server) and your last searches.
- **Emergency SOS and Medical ID** (Settings → Emergency SOS / Medical ID): an Emergency screen that only dials emergency
  numbers, a Medical ID sheet (conditions, allergies, medications, blood type, organ donor, emergency contacts picked from your
  contacts), and the Emergency SOS slider with a siren countdown (hold Volume Up + Down for 2 s on the Home Screen). Android
  does not let an app place a call itself, so these open the dialer with the number filled in. They are not a replacement for
  Android's own emergency call from its lock screen.
- **Ringtones and alert tones** (Settings → Sounds & Haptics): a tone picker with preview. Ringtone and Text Tone list Android's
  tones and set Android's default (needs *Modify System Settings*). Timer has 13 synthesised launcher tones plus Android alarm
  sounds and rings in Silent Mode too.
- **Keypad unlock** (Settings → Passcode): a 4- or 6-digit passcode with the iOS passcode screen (digits with letters, Emergency /
  Cancel ⇄ Delete). A wrong code shakes the dots with a haptic and counts "N Failed Passcode Attempts"; after 5 the pad is
  locked for 1, 5, 15 and then 60 minutes. Setting one slides the confirmation in from the right. If Android also has a PIN or
  pattern, it is still asked after the passcode. This passcode guards the launcher's Lock Screen only, so keep Android's screen lock on
  for real security.

## iOS 27 parity round

- **Icons**: Shortcuts, Tips, Magnifier, Screen Time and Batteries artwork comes from the supplied icon pack. Wallet, Health, Fitness, Translate, Compass, Measure and Watch are drawn in code (the pack has no art for them). Android equivalents (Google Fit, Translate, Measure, Wellbeing, Samsung Health…) are mapped to them. The Clear icon style now has a top-lit sheen, darker lower edge and specular rim.
- **Lock Screen chooser (iOS flow)**: long-press the Lock Screen → a **carousel** of your Lock Screens (swipe, tap the centre card or *Done* to pick it, *+* adds one, the bin deletes one, a *Focus* chip links it to a Focus that switches it in by itself). **Customize** opens edit mode: *Cancel* / *Done* pills, outlines around the date and clock, swipe sideways to change that screen's wallpaper, tap the date to change its format and tap the clock for the **Font & Color** sheet (globe = tall / regular numerals, right icon = glass / solid, scrolling font tiles, colour circles, strength slider). Cancel puts everything back. Widget slots are intentionally left out. Swiping sideways on the normal Lock Screen also moves between screens.
- **Always-On dimming**: the locked Lock Screen wakes with a brightening transition, and after ~9 s idle it dims (notifications and buttons fade, clock stays at half strength, panel brightness drops). Android 9 can't draw on a switched-off display, so this is a dimmed *on* state, not a real AOD. Toggle in Settings or the Screens tab.
- **Emergency + Medical ID**: an *Emergency* label on the locked Lock Screen and on the passcode pad opens the dialer with the local emergency number filled in (it never dials by itself) and shows the Medical ID from *Settings → Medical ID*.
- **Control Center**: controls overflow onto extra pages automatically, edit mode works on every page, apps can be added as tiles from the gallery's *Apps* section (scrolling list), long-press panels for Orientation Lock, Silent Mode (Ring / Vibrate / Silent), Flashlight (auto-off), Camera (photo / selfie / video), Screen Mirroring, and a Wi-Fi networks / Bluetooth devices list from the connectivity panel.
- **Screen Time**: a Control Center tile and *Settings → Screen Time* (today's total, 7-day chart, most-used apps) from Android's usage stats. Needs *Usage access* for Liquid Home.

## Keyboard, notifications, folders, haptics

- **Keyboard** (the launcher's own, in Spotlight and text prompts): iOS 27's **one-tap Paste chip** above the keys while the clipboard holds text (shows the domain for links); word suggestions with the typed word quoted; emoji page with three categories; dictation (mic key → Android's recognizer, asks for the microphone once); auto-capitalisation, double-space → ". "; optional key haptics. Long-press the emoji key to switch to Android's keyboard. Android can't tell which app a clip came from, so the chip says "Paste from Clipboard", not "Paste from Safari". The word list is a small built-in one, not a language model. Settings → Sounds → iOS Keyboard has the switches.
- **Notifications**: *Time Sensitive* (reminders, events, high-importance) and *Critical* (alarms, calls, full-screen alerts) are tagged on the Lock Screen and sorted first. Time Sensitive ones pass a Focus (switch in Settings → Focus), Critical ones always show. **Notification Summary** (Settings → Focus → Notification Summary) holds chosen apps' normal notifications until 2 set times a day and shows one "Notification Summary" row you can tap to peek. Live Activity cards for **Charging** and **Screen Recording** join music and timers.
- **Paged folders**: 3×3 pages with page dots; swipe sideways, long-press to reorder within a page. Dragging a tile across pages isn't supported yet.
- **Haptics**: Taptic-style patterns (select, soft, rigid, success, error) on slider detents, page changes, wrong passcode and unlock. They need a vibrator with amplitude control; otherwise the system tick is used.
- **Not done**: animation timings (they need side-by-side comparison with a real iPhone), new sound effects, a Share-sheet actions row.

Not done yet from the earlier list: resizable widget sizes, paged folders, per-app Screen Time limits, third-party *controls* beyond launching an app.

## Battery on a small LCD phone

On an LCD the backlight is the big cost (dark pixels still use it), then wakeups. What the launcher does about it:

- **Ultra Saver** (Control Center tile / Accessibility): Reduce Transparency + Reduce Motion, plus, if *Modify System Settings* is granted, system brightness capped at 35% and the screen timeout shortened to 15 s. It only lowers values that are higher, and only puts back what is still the value it set (`SaverRule`, unit-tested). Without the permission it only does the first part.
- **Lock Screen dims after 4 s instead of 9 s while on battery** (*Dim sooner on battery*). The dimmed state drops the panel to its minimum backlight. Android 9 gives a launcher no permission-free way to switch the screen fully off, so that is as far as it goes; the system screen timeout (15 s in Ultra Saver) does the rest.
- **No idle wakeups when you are not looking:** the analogue clock, the live-activity cards, the Dynamic Island and the edit-mode wobble stop while the launcher's window is hidden (another app or screen off). The clock ticks once a minute when it has no second hand (seconds off, or Ultra Saver).
- **Weather** is kept for 2 hours, and is not fetched in the background at 20% battery or lower (when not charging), with Data Saver on, or in Ultra Saver; tapping the widget still refreshes (`WeatherPolicy`, unit-tested).
- **Usage stats** (Siri Suggestions, Screen Time) are only read when Spotlight, the App Library or Screen Time is opened, at most every 5 minutes (every 30 in Ultra Saver); never on a timer.
- **Games** drop to about 20 fps in Android's battery saver or Ultra Saver: the games' own loops use `LiquidHost.lowPower()`, and any game that uses `requestAnimationFrame` is capped by a script the Games app injects.

## Games app

The launcher has its own **Games** app (the rocket icon), laid out like the iOS Games app: **Home** (a featured game, then the rest by
category), **Together** (games for 2 to 4 players: on one phone or online) and **Library** (what you downloaded, how much space it uses,
and Remove). Tapping a game opens a detail page with *Play* or *Get*, and *Remove download* once it's installed. Every size is a share of
the screen width, so it looks the same on the 3" phone as on a big one.

- **Web games, not APKs.** Android can't run one APK inside another, so the games are small web pages that play full-screen inside the
  launcher, in a locked-down web view: no access outside the games folders, and no network at all, except online games, which may reach
  only the room server you set under the gear icon. Nothing is installed and no other app starts.
- **Built in or downloaded.** Snake, Tiles and Memory ship in the APK. The others are *packs* (a small zip each) fetched when you tap Get
  and deleted when you tap Remove, so they use no space until you want them. A download must match the size and sha256 in the catalog, is
  unpacked only into the app's own games folder (no `..`, only allowed file types, size limits, atomic replace), and a failed update keeps
  the old copy (see `PackInstallerTest`). Downloads come from `baseUrl` in `games.json` (the games site, https only); if it can't be reached the
  launcher falls back to a copy bundled in `assets/packs`, if there is one. The site is live, so the APK no longer bundles any (sync with
  `--no-bundle-packs`), which is what actually saves the space: a download game takes no room until you tap Get.
- **New games without a new APK.** When the Games app opens (at most every 6 hours, or *Check for new games* in its settings) it reads the published
  `games.json`. That catalog can only add or update downloadable games: built-in games and `baseUrl` always come from the APK, and every entry
  is validated and needs a real size and sha256 (see `GameCatalogTest`).
- **27 games.** Built in: Snake, Tiles, Memory. Downloads (solo): Minesweeper, Sudoku, Lights Out, Slide 15, Breakout, Solitaire, Hangman, Word Guess, Ball Run, and the games below.
- **Import HTML / ZIP.** *Library → Import HTML / ZIP* opens the system file picker (Storage Access Framework, so no storage permission) for a single `.html`
  page or a `.zip` web bundle (index.html at the top, or inside one folder, or a single other .html page) from the phone or the SD card, asks for a title, and
  copies it with a small buffer into `games/local-xxxxxxxx` (on the SD card when *Downloads on SD card* is on). It is listed under *Imported* with its size, a
  **Heavy** badge if flagged, and Play / Remove. Before importing it looks at the size, the first 64 KB of a page or a zip's list of entries (read by seeking, nothing
  unpacked) and warns about: over 20 MB (or over 40 MB unpacked), WebAssembly or a heavy 3D engine (`.wasm`, `AGFzbQ`, Emscripten, Unity, Babylon, three.js, ...), and
  storage (blocked below 2.5x the archive in free space; a warning if it would take over 15% of the phone's free space). Limits: 150 MB unpacked, 5000 files, no `..` or
  absolute paths, no hidden files, no program files (`.apk .so .jar ...`); the real bytes written are counted. Playing a heavy imported game on a phone with 2 GB of RAM or
  less (or low memory), or in battery saver, shows a heads-up with *Don't warn again for this game*. Imported pages run with no internet access, with file access only inside the games folders
  (`LocalGameImporter`, `LocalIndex`, `ImportSource`; unit-tested). They can be big, so *Remove all downloads* leaves them alone.
- **Search.** Home and Together have a search field: every word must match a game's title, subtitle, description, category or players line ("chess", "2 players", "offline"), title matches first (`GameSearch`, unit-tested).
- **Downloads on the SD card.** In Games settings, *Downloads on SD card* moves the downloaded games to the app's own folder on a removable card
  (`getExternalFilesDirs`, so no storage permission is needed) and keeps new downloads there. Take the card out and the games show as not
  downloaded until it is back; the setting is only offered while a card is mounted. The move is copy, check size, swap, then delete (`PackInstaller.moveAll`).
- **Ultra Saver.** A Control Center tile (add it with the edit mode) and an Accessibility switch that turn on Reduce Transparency and Reduce Motion
  together, and put your own choices back when it is switched off. *Turn on automatically* does it by itself when the charge drops to a level you choose (*Turn on at*, 20% to start with, tap to step through 5–50%) and
  releases it at *Turn off at* (25% to start with, always above the on level) or, if *Turn off when charging* is on, as soon as you plug in; it only releases a saver
  that it turned on itself (`SaverRule`, unit-tested). The same options are in the tile's long-press panel. The preview has the tile and the sliders too.
- **Two players on one phone.** 8-Ball Pool, Chess, Checkers, Archery, Ping Pong and Air Hockey; Mini Golf takes 1 to 4 players taking turns.
- **2, 3 and 4 players.** Tic-Tac-Toe, Connect Four, Reversi and Mancala (2), Dots & Boxes and Snakes & Ladders (2 to 4) work on one phone or online;
  Pong (2) and Quick Draw (2 to 4) are one-phone games with the top players' text turned upside down. Online rooms use a small relay (`relay/` in the games repo, running on Render; its address ships as the default in `games.json`, and Games settings can
  override it): create a room, share the 5-letter code, friends join.
- **Light on the battery and processor.** Turn-based games are event-driven (nothing runs while you think); Pong's loop runs only during a
  rally at 30 fps (20 when battery saver is on); animations are short and finite; and the launcher pauses all page timers whenever the Games
  app is in the background. The 3" 480 x 854 screen and small ones down to 320 x 568 are tested for every game.
- **Where they come from.** The games live in [KngGoldeneye/liquid-games](https://github.com/KngGoldeneye/liquid-games) (private for now).
  `tools/sync-to-launcher.sh /path/to/android-ios` there validates and copies them in: built-in games to `app/src/main/assets/games/`,
  pack test copies to `assets/packs/`, and pack sources to `games-extra/` (used by the browser preview only, not in the APK).
- **Preview.** `preview_3inch.html` has the same Games app (tabs, detail page, Get/Remove, playing the real game files). Downloads there are
  simulated and remembered in the browser. Serve the repo over HTTP (`python3 -m http.server`) or use the hosted page.

Not verified: all of the above is compile-checked only; it has not been run on a device. Exact fidelity to a specific iOS release can't be verified from here, and `preview_3inch.html` is not kept in sync with these features.

## Build the APK

Requirements: Android Studio Koala or newer (or the command-line SDK), JDK 17+, and Android SDK
Platform 34 + Build-Tools 34.

```bash
git clone <this repo> && cd android-ios
```

```bash
./gradlew assembleRelease
```

The APK is written to `app/build/outputs/apk/release/app-release.apk`. It's signed with the debug
key so it installs immediately; use your own signing config if you'll distribute it. For a debug
build, run `./gradlew assembleDebug`, which writes `app/build/outputs/apk/debug/app-debug.apk`.

In Android Studio, use **File → Open**, choose the folder, wait for Gradle sync, then run
**Build → Build App Bundle(s) / APK(s) → Build APK(s)**.

## Install on the Android 9 phone

**Over ADB** (enable *Settings → About phone → tap Build number 7×*, then *Developer options → USB debugging*):

```bash
adb install -r app/build/outputs/apk/release/app-release.apk
```

**With a file manager:** copy the APK to the phone, open it, and allow *Install unknown apps* for the
file manager when Android asks.

## Grant permissions (one time)

Open the new **Settings** icon on the home screen and go to **Permissions**:

1. **Notification Access**: needed for Notification Center, icon badges and Now Playing.
2. **Modify System Settings**: needed for system-wide brightness and rotation lock.
3. **Location (Weather)**, **Contacts (Search)** and **Calendars (Widgets)**: tap each one to grant it.

Or grant them over ADB:

```bash
adb shell cmd notification allow_listener com.liquidos.launcher/com.liquidos.launcher.core.LauncherNotificationService
```

```bash
adb shell appops set com.liquidos.launcher WRITE_SETTINGS allow
```

```bash
adb shell pm grant com.liquidos.launcher android.permission.ACCESS_COARSE_LOCATION
```

```bash
adb shell pm grant com.liquidos.launcher android.permission.READ_CONTACTS
```

```bash
adb shell pm grant com.liquidos.launcher android.permission.READ_CALENDAR
```

## Make it the permanent Home app

Press the Home button, choose **Liquid Home**, then **Always**. Or go to *Android Settings → Apps &
notifications → Default apps → Home app → Liquid Home* (the launcher's *Settings → Default Home App*
row opens this screen). Over ADB:

```bash
adb shell cmd package set-home-activity com.liquidos.launcher/.MainActivity
```

To undo, choose another launcher in the same Default apps screen, or uninstall:

```bash
adb uninstall com.liquidos.launcher
```

## Project layout

```
app/src/main/
├─ AndroidManifest.xml               HOME/DEFAULT launcher, Settings app, notification listener
├─ java/com/liquidos/launcher/
│  ├─ MainActivity.kt                immersive host, gesture router, Home/Back interceptor, lock flow
│  ├─ IosSettingsActivity.kt         built-in iOS Settings app (SettingsExtras.kt / SettingsMore.kt: more pages)
│  ├─ LauncherApp.kt
│  ├─ core/                          Prefs, DeviceProfile (proportions from the iOS reference), AppRepository,
│  │                                 IosIconPackManager, GlassEngine, BlurUtil, WallpaperFactory,
│  │                                 Background (shared thread pool), SwitcherSnapshots (App Switcher
│  │                                 thumbnails), SystemStateMonitor, WeatherRepository, LauncherNotificationService,
│  │                                 UsageSuggestions, SearchSuggest, PinStore, MedicalId, Tones
│  ├─ ui/                            LiquidGlassView, StatusBarView, HomePagerView/Adapter, IconGridLayout,
│  │                                 IconView, HomeScreenController (jiggle + drag + folders),
│  │                                 GestureRootLayout, Island, VolumeHudView, Glyphs, Control/Lock views,
│  │                                 PinPadView (iOS passcode pad), EmergencyViews, Badges, widgets/
│  └─ overlay/                       ControlCenterOverlay, LockScreenOverlay, SpotlightOverlay,
│                                    AppLibraryOverlay, FolderOverlay, AppSwitcherOverlay, ActionSheetOverlay,
│                                    EmergencyOverlay
└─ res/                              ic_ios_* PNG icons, Inter fonts, layouts, theme (Theme.NoTitleBar.Fullscreen)
```

## Performance notes

* No Compose, no AppCompat, no Material. The only libraries are core-ktx, recyclerview,
  dynamicanimation and Glide (used only to decode gallery wallpapers, with a LOW memory category).
* Home-screen metrics are proportions of the screen width, so the layout matches the reference
  whether the phone reports hdpi or xhdpi.
* There's one wallpaper bitmap and one ¼-scale blurred copy. Each glass panel is a single shader
  draw, and icons are pre-masked once and cached at icon size.
* Overlays are created only when first opened. System receivers are registered once per process.
* All background work (icon masking, wallpaper blur, weather, calendar, contact search, wallpaper
  thumbnails, App Switcher JPEGs) shares one pool of at most 2 threads (3 on 5+ core devices) in
  `core/Background.kt`. Threads are daemon threads, are created on demand and exit after 20 s idle, so
  an idle launcher holds none. Work that must stay in order uses `Background.serial()`, a queue
  that borrows pool threads instead of owning one.
* The App Switcher thumbnails are bounded by an LRU budget of 1/32 of the Java heap (3–12 MB).

## Browser preview

`preview_3inch.html` is a rough 480×854 mock-up that runs in any browser. The Android app is the source of truth and
the page is **not** kept feature-for-feature in sync. It now has the Smart Stack and Batteries widgets, the Lock Screen
depth effect, the wallpaper tint and drag-to-reorder in Control Center, and all of the app's controls (Stopwatch, Alarm,
Screen Recording and the rest). Things that differ on purpose: the browser can't see other apps, so music plays audio
files you pick (Control Center only), and the Home pages are fixed rather than editable. See the comment at the top of
the file for the current list.
