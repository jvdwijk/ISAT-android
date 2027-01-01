# Architecture

How ISAT-android is put together, for anyone who wants to read or change the code.
For what the app does and how to install it, see the [README](../README.md).

## The big picture

```
 Top screen (display 0)                     Bottom screen (second display)
┌──────────────────────────────┐           ┌──────────────────────────────┐
│ GameActivity                 │           │ CompanionPresentation        │
│  └ GameWebView               │  state    │  (Jetpack Compose)           │
│     ├ player's ISAT www/     │ ────────▶ │  BATTLE / MAP / PARTY /      │
│     ├ mods/<name>/www/ (opt) │           │  POCKET / DIALOGUE / QUIET   │
│     ├ nwcompat (NW.js shim)  │ ◀──────── │                              │
│     └ asat-parts/ (patches)  │  actions  │                              │
└──────────────────────────────┘           └──────────────────────────────┘
        ▲ ThorPad (controller)
```

In Stars and Time is an RPG Maker MV game made for NW.js (Chromium plus Node). Android has
no NW.js, so:

1. The app runs the player's own `www/` folder in an Android WebView.
2. [nwcompat](https://github.com/fifomori/nwcompat) (MIT, a plain copy in `vendor/nwcompat`)
   stands in for Node's `fs`, `path` and the rest that the game expects.
3. Our own patches, in `App/app/src/main/assets/asat-parts/`, change the game: speed, scaling,
   touch, side bars, extra options. They also read the game's state and send it to the app.
4. The bottom screen is a native Android `Presentation`, drawn with Compose. It never draws
   inside the game. It only shows what the page sent.

The rule between the two halves: **the page sends raw game state, the app decides what to
show.** Spoiler rules, layouts and wording live in Kotlin, not in the patch file. The
companion only shows what the save has already shown the player: no map names, no
variable or switch names, no foes the party hasn't met.

## Loading the game

`GameWebView.kt` serves everything from a made-up host, `http://game/<path>`:

- Our own files come from the APK assets first: `index.html`, nwcompat's `bundle.js`,
  the files in `asat-parts/`, and `asat-mods.js`.
- With a mod on, a path is looked up in `mods/<name>/www/<path>` first, then in the game.
- Everything else comes from the player's game folder. Writes (saves, config) always go to
  the game folder.

`assets/index.html` is our copy of the game's page with two additions: nwcompat's scripts and
our patch parts load before the game's scripts, and `asat-mods.js` loads between the game's
`plugins.js` and `main.js`. That last one adds the plugins of the mods that are on, which a
mod's own `main.js` would normally do (that file needs an NW.js call nwcompat doesn't have).

Each patch registers with nwcompat's patch API:

```js
nwcompat.patches.push({ stage: "onload", target: "common", name: "asat-touch", patch() { … } });
```

nwcompat runs the patches once the target script has loaded. A patch usually wraps a game
method: it keeps the original and calls it.

### Two games

`Game.kt` lists the games the app plays: In Stars and Time and its prologue, START AGAIN. Both are
RPG Maker MV, so they share the WebView, the patches and the companion. `Game` holds what differs:
Steam app id, folder, backups, and whether Steam has achievements and cloud saves. A game folder is
recognised by the title in its `index.html`. The page reads `asat.game` (`"isat"` or `"prologue"`).
nwcompat only knows In Stars and Time by name, so a patch for the prologue uses the target
`common` inside `if (asat.game === "prologue")`.

The game's files aren't encrypted, so there is no key step. No game files ship with the app:
portraits, icons, fonts and window art for the bottom screen are read at runtime from the
player's folder (`GameAssets.kt`).

## The bridges

The page sees three JavaScript interfaces (`addJavascriptInterface` in `GameWebView.kt`):

| Name in JS | Kotlin | What for |
|---|---|---|
| `nwcompat` | `NwCompatBridge.kt` | The native half of nwcompat: file reads and writes in the game folder, with the mod overlay. Ported from fifomori/android (MIT). |
| `asatNative` | `AsatBridge.kt` | Ours. The page pushes game state (`push`, `pushMap`, `pushBacklog`, `pushPockets`), achievements, rumble and quit. The page reads the controller state here (`padState`). |
| `asatMods` | `ModLayer` in `Mods.kt` | Which mods are on, for `asat-mods.js`. |

`AsatBridge.kt` turns the pushed JSON into data classes held in `StateFlow`s. Compose watches
them, so the bottom screen updates by itself. Actions go the other way: a button on the
bottom screen runs a small script in the page, such as `asat.useItem(id, actor)`.

## The patch files

`assets/asat-parts/` holds 18 files, `01-input.js` to `18-60fps.js` (~2.3k lines, 25 patches in
all), same pattern as Omori Dual Space's `omorids/`. `index.html` loads them in their number
order, which is also the order the patches run in. The section numbers in comments (1e, 3b2, …)
are the same as before the split. Shared helpers hang off one global object, `asat` (`asat.option(...)`, `asat.canChangeGear()`,
`asat.pockets()`, …), so sections can use each other's answers.

| Area | Patches | What they do |
|---|---|---|
| Input | `asat-thor-pad`, `asat-rumble`, `asat-activity` | Copy the Thor's buttons into nwcompat's virtual gamepad every time the game polls. Rumble goes back to Android. Idle detection for Dim When Idle. |
| Core | `asat-speed`, `asat-60fps`, `asat-keep-frame`, `asat-pause-audio`, `asat-quit`, `asat-config-loaded` | Fast forward on R2, a 60 fps draw cap on the Thor's 120 Hz screen, the last frame kept while loading, music paused on sleep, quitting back to the launcher. |
| Screen | `asat-scale`, `asat-sidebars`, `asat-wide-windows`, `asat-view-log` | Fit the picture to the top screen, the STARS or BLUR side bars and clock, and the fixes the 16:9 mod needs. |
| Options | `asat-options` | Our settings, as a **Companion** category inside the game's own OPTIONS menu, stored in the game's config. |
| Touch | `asat-touch`, `asat-touch-menu`, `asat-touch-options`, `asat-touch-files`, `asat-tap-foes` | The Touch setting: menus, the title, the save list, answers, options, gear, and tapping a foe to target it. |
| Battle | `asat-battle-lists` | Battle state and commands from the bottom screen. |
| Story | `asat-backlog`, `asat-auto-text`, `asat-story` | Dialogue history, Auto Text, and spotting story scenes so the bottom screen can go quiet. |
| State | `asat-state`, `asat-achievements` | The state push itself (map, party, pockets, battle), and the Achievements screen on the title. |

## The Android side

All Kotlin is in `App/app/src/main/java/com/aynstars/companion/`.

| File | Role |
|---|---|
| `MainActivity.kt`, `Launcher.kt`, `Ui.kt` | The launcher: PLAY, setup, the STEAM & SAVES and MODS pages, and the update button. |
| `Game.kt` | The two games and what differs between them. |
| `GameSetup.kt` | Find the game folder, or copy it out of GameNative with root. |
| `GameDownload.kt`, `DownloadService.kt`, `GameDownloadUi.kt` | Download, check and update the game from Steam (JavaSteam's depot downloader, its own login id) into the game's own folder (one `GameDownload` per game, one download at a time). A foreground service keeps it going with the screen off. `asat-install.json` in that folder records the checked manifest; an anonymous session reads Steam's newest one for the update check. |
| `AsatApp.kt` | Caps Kotlin's IO threads at 8 before anything else runs: the downloader's unpack buffers are 8 MB per thread. |
| `GameActivity.kt` | The game on the top screen. Owns the bottom screen while it runs. |
| `GameWebView.kt`, `NwCompatBridge.kt`, `AsatBridge.kt` | The WebView and its bridges. |
| `ThorPad.kt` | Controller state in standard-gamepad order. SELECT opens the backlog (on one screen: the panel), R2 toggles fast forward. |
| `CompanionPresentation.kt` | The bottom screen. Picks a screen from what the player is doing. |
| `OneScreen.kt` | The same companion on a device with one screen: a panel over the game while walking, beside the picture in battle. `asat.oneScreen` tells the game's side: 0 = there is a second screen, 1 = room beside a battle, 2 = too narrow for that. The Side Panel option turns it off (`asat.ownLists`: the game then draws its own battle lists). |
| `BattleScreen.kt`, `MapPanel.kt`, `PartyPanel.kt`, `PocketPanel.kt`, `DialogueScreen.kt`, `ScrollHints.kt` | The screens and panels. |
| `GameAssets.kt` | Read portraits, icons and window art from the player's game folder. |
| `Mods.kt`, `ModInstall.kt` | The mods folder: which mods exist and are on, adding a zip or folder, removing one. |
| `SteamAccount.kt` | Steam QR sign-in. The login token is encrypted with an Android Keystore key. |
| `SteamPresence.kt`, `SaveCloud.kt` | "In-Game: In Stars and Time" with play time, and Steam Cloud saves. |
| `AchievementList.kt`, `AchievementCard.kt` | The achievement list, from Steam or nwcompat, and the card a new one shows on the bottom screen. |
| `SaveBackup.kt` | Back up saves on the device (by itself at PLAY, or by hand), and restore a chosen one. |
| `Updater.kt` | Check GitHub Releases for a newer version. Install only an APK signed with the same key. |
| `ViewLog.kt` | A small diary of picture-size changes, for debugging the scaling. |

Each Steam feature uses its own login id, so they never kick each other (or another Steam
client on the device) off.

## Building and releasing

- `vendor/nwcompat/dist/bundle.js` is prebuilt. `tools/build-nwcompat.sh` rebuilds it, only
  needed if nwcompat changes.
- `cd App && ./gradlew assembleDebug` builds the app. Signing reads `App/keystore.properties`,
  which is git-ignored. Without it the build is signed with Android's debug key and can't
  update a release install.
- `tools/release.sh` makes a GitHub release `v<versionName>` with the APK and `recompa.json`.
  The release notes come from that version's section in [CHANGELOG.md](../CHANGELOG.md).

## Testing

**Automated:** `node --test test/*.test.js` (Node 20+, no packages), also run by GitHub
Actions on every push that touches `App/app/src/main/assets/` or `test/`. `test/harness.js`
runs the patch parts (in `index.html`'s order) or `asat-mods.js` in a Node `vm` context with a minimal browser stand-in; the
game itself isn't loaded, so each test stubs the few RPG Maker objects a helper reads
(`$gameMap`, `BattleManager`, …). Covered: the patch list and its order, the script order in
`index.html`, the greenworks shim, options, fast forward and key repeat, rumble, auto text timing, text cleaning,
the fog-of-war map and markers, the battle timeline, command rows and taps, the dialogue backlog and how it records what the message window draws, long-talk
look-ahead, story scenes, the POCKET lists and using an item from them, the PARTY card and changing gear, the 250 ms state push to the app, the mod loader, and touch (taps, swipes and back in menus, battle targets, OPTIONS, the save list and the pause menu; `test/touchworld.js` is the stand-in for RPG Maker's windows and TouchInput). Tests use made-up data only, never the game's
(no spoilers).

**Kotlin:** `./gradlew testDebugUnitTest` in `App/` (JUnit 4, local JVM, no device). `AsatBridgeTest` feeds `AsatBridge` the JSON shapes the page sends and checks the app state (defaults, clamps, broken JSON ignored); `LogicTest` covers `Updater.newer`, the Steam depot choice (`GameDownload.depotsFrom` / `pickDepot`), mod zip paths and names, the hand-written protobuf in `SaveCloud`, `GameSetup.isGameDir`, and that the two games share no folder; `OfflineSwitchTest` checks that nothing opens a Steam session with the offline switch on. Not in CI yet: the build needs the Android SDK and the nwcompat bundle.

The speed, scale, sidebars, keep-frame and 60fps patches, and everything that needs the WebView, Steam or the screens, are still checked by hand:

**On the device:**

- Debug builds turn on WebView debugging, so the page can be inspected and driven over
  Chrome DevTools (`adb forward` to the WebView's socket). A save can be loaded in memory
  only, so a test never writes to the player's saves.
- The JavaScript console goes to logcat with the tag `ASAT-js`.
- Debug builds can run without Steam: `adb shell am start -n com.aynstars.companion/.MainActivity
  --ez steamOffline true`. It lasts as long as the process and is never stored; the tag
  `ASAT-steam` shows "offline test: on" and what it blocked.
- Release builds have debugging off, so checks there go by screenshot.
