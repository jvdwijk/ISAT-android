# ISAT-android

[![Tests](https://github.com/jvdwijk/ISAT-android/actions/workflows/tests.yml/badge.svg)](https://github.com/jvdwijk/ISAT-android/actions/workflows/tests.yml)

Play **In Stars and Time** and its prologue, **START AGAIN START AGAIN START AGAIN: a prologue**,
on an Android handheld, with a companion on the second screen, or beside the game on a handheld with
one screen. One app plays both, and you can have one of the games or both.

Built for the dual-screen **AYN Thor**, and also tested on the single-screen **AYN Portal 2**.

The game runs inside the app on the top screen. The bottom screen (or the side panel) adds what the game doesn't
show you: battles by touch, a map, your party, your pockets and the dialogue so far.

| Battle | Exploring |
|:-:|:-:|
| ![A battle: the fight on the top screen, the turn order and Attack / Craft / Guard / Pockets on the bottom screen](docs/screenshots/battle.png) | ![Exploring: a room on the top screen with the 16:9 mod, the room's map with a save point on the bottom screen](docs/screenshots/map.png) |
| **Party** | **Pocket** |
| ![The party on the bottom screen, one portrait card per member with HP and level](docs/screenshots/party.png) | ![POCKET on the bottom screen: the game's item categories, an item's description and a button per party member to use it](docs/screenshots/pocket.png) |

<sub>In Stars and Time. Top screen above, bottom screen below, as on the AYN Thor. Shown with the 16:9 Widescreen mod on.</sub>

## What you get

### Top screen: the game itself
- Runs in the app itself. No PC, no streaming, no Wine.
- Touch: tap menus, the title, the save list, answers, options and gear. Tap a foe to
  target it.
- Fast forward on R2 (×1.5 to ×4), auto text, rumble, a clock & battery in the side bar.
- Side bars with a drifting night sky or a blurred copy of the picture. A 60 fps cap keeps the Thor cool and quiet.
- Optional mods, such as the 16:9 widescreen mod. Your game folder is never changed, so with
  a mod off you play the original game.
- All extras can be switched on or off in the game's own OPTIONS menu, under **Companion**.

### Bottom screen: the companion
- **Battles:** turn order, and commands, skills and items by touch.
- **Map** with fog of war per room, save points and people to talk to. Pinch to zoom, drag
  to look around.
- **Party:** stats and gear, with a preview before you equip.
- **Pocket:** everything you carry, in the game's own categories. Use items on a party
  member with one tap.
- **Dialogue:** the conversation so far during story scenes, and the full backlog on SELECT.
- A quiet, starry screen on the title and during scenes that need your eyes on top.

### One screen
On a handheld with one screen the companion shares it with the game:
- **Walking:** SELECT, or the handle at the right edge, opens it as a panel over the game. It steps
  aside for dialogue, scenes and menus.
- **Battle:** it sits beside the picture. On a screen too narrow for that, the game keeps its own
  battle menus and SELECT opens the panel.
- **Only the game:** OPTIONS → Companion → Side Panel OFF hides all of it, for example to play with
  the 16:9 Widescreen mod on the whole screen.

It only ever shows what your save has already seen, so it won't spoil anything.

### Two games
- Pick the game at the top of the start screen: tap it, swipe, or press L2 / R2. The app opens on
  the one you picked last.
- The companion works in both: battles, map, party, pocket and dialogue.
- Each game has its own folder, saves, backups and mods, so they never mix.
- The prologue explains its controls with the controller's buttons instead of keyboard keys.
- The prologue has no achievements or cloud saves on Steam, so its saves stay on the device. They
  are backed up when you press PLAY.
- Its link to the store page on the title is left out.

### Steam
- Sign in by scanning a QR code with the Steam app on your phone; your password never
  touches this app. Signing in is optional.
- Achievements (In Stars and Time) are sent to your own Steam account, with an Achievements screen on the title.
- Steam Cloud saves (In Stars and Time), shared with the game on your PC. If your saves changed in
  both places, the app asks which to keep and backs up the others first.
- Steam shows you as playing the game you started.
- Save backups on the device: made by themselves when you press PLAY and your saves changed (the
  newest 10 are kept), or by hand. Pick any of them to restore.

## Requirements
- An Android handheld with Android 11 or newer. Tested on the AYN Thor (two screens) and the AYN
  Portal 2 (one screen); other devices are untested.
- Your own copy of In Stars and Time, the prologue, or both on Steam. The app comes without the
  games: it downloads the copy you own, or plays one you copy over yourself.
- Root is optional. It's only needed to copy the game out of GameNative.

## Install
1. Download `ISAT-android-v….apk` from the latest
   [release](https://github.com/jvdwijk/ISAT-android/releases/latest) on the Thor.
2. Open it and allow your browser or file manager to install apps when Android asks.

Later versions show up on the start screen as **UPDATE TO V…**; one tap installs them.

On first start, give the app **All files access**, then bring the game:
- **From Steam (easiest):** sign in by scanning a QR code with the Steam app on your phone, then
  press **DOWNLOAD FROM STEAM**. The game goes to `Internal storage/InStarsAndTime`, every file
  is checked, and later game updates show up on the start screen.
- **From a PC:** copy the game's `www` folder (in the Steam folder `In Stars And Time`) to
  `Internal storage/InStarsAndTime/www`. The app finds it by itself.
- **From GameNative (root):** if you installed the game in GameNative, tap LOOK IN GAMENATIVE
  on the setup screen and the app can copy it across for you. Root is only asked for then.

For the prologue, pick it at the top first and do the same. Only the folders differ:

| Game | Folder on the device | Folder in Steam |
|---|---|---|
| In Stars and Time | `Internal storage/InStarsAndTime` | `In Stars And Time` |
| The prologue | `Internal storage/StartAgain` | `START AGAIN START AGAIN START AGAIN A PROLOGUE` |

Then press **PLAY**.

## Controls

| Button | What it does |
|---|---|
| A | Confirm, talk, advance text |
| B | Cancel |
| START | Open and close the menu |
| R2 | Fast forward on / off (set the speed in OPTIONS → Companion) |
| SELECT | Dialogue backlog on the bottom screen. With one screen: open or close the side panel |
| D-pad and the other buttons | As in the game itself with a controller |
| Touch, top screen | Menus, the title, saves, answers, foes (OPTIONS → Companion → Touch) |
| Touch, bottom screen | The companion: battle commands, tabs, gear, items |

## Mods
Mods are optional. Each one lives in its own folder next to the game, so your game folder is
never changed: switch a mod off and you play the original game again.

### Recommended: 16:9 Widescreen
[In Stars and Time - 16x9 Widescreen](https://www.nexusmods.com/instarsandtime/mods/19) by
Sobek061 makes the game fill the Thor's top screen. Maps show more of the world to the left
and right, with art the author extended by hand. Menus and battles stay 4:3, framed in the
middle. Saves work with the mod on or off. Tested with mod version 1.0.2 on game version
1.0.6.3.

Set it up:
1. Download the mod's zip from its Nexus page (a free Nexus account is needed), on the Thor
   or on a PC. From a PC, copy the zip to the Thor.
2. Open ISAT-android and tap **MODS**.
3. Tap **+ ADD ZIP** and pick the zip. It shows up in the list as **16:9 Widescreen**, OFF.
4. Select it and tap **TURN ON**.
5. Press **PLAY**.

With the mod on, the side bars and their clock are left out, because the picture now fills
almost the whole screen.

Please download the mod from its own page: the author asks that it isn't uploaded anywhere
else. This app never ships or changes a mod's files.

### Other mods
Use **+ ADD ZIP** or **+ ADD FOLDER** on the MODS page, or put the mod's files at
`Internal storage/InStarsAndTime/mods/<name>/www/…` yourself (for the prologue:
`Internal storage/StartAgain/mods/<name>/www/…`). Mods the app doesn't know are
marked "may not work". Changes apply the next time you press PLAY.

## Building from source
You need JDK 17 and the Android SDK.

```sh
git clone https://github.com/jvdwijk/ISAT-android.git
cd ISAT-android/App
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Your own build is signed with your own debug key, so the in-app updater won't install the
official releases over it. Uninstall first to switch.

Tests for the page scripts (`asat-parts/`, `asat-mods.js`) need Node 20 or newer and nothing else:
`node --test test/*.test.js` from the repo root. The Kotlin unit tests: `./gradlew testDebugUnitTest` in `App/`.

## Troubleshooting
- **The app doesn't find the game.** The folder must contain `index.html` and
  `data/System.json`. Put it at `Internal storage/InStarsAndTime/www`, or
  `Internal storage/StartAgain/www` for the prologue.
- **No update shows.** The start screen checks when you open it, at most once a minute, and
  needs internet. Every version is on the
  [Releases](https://github.com/jvdwijk/ISAT-android/releases) page; what changed is in
  [CHANGELOG.md](CHANGELOG.md).
- **Android asks about "Install unknown apps".** Switch it on for ISAT-android, go back and
  tap UPDATE again.
- **"signed with a different key"** Your copy was built somewhere else. Uninstall
  ISAT-android and install the latest release. The games and your saves in
  `Internal storage/InStarsAndTime` and `Internal storage/StartAgain` stay;
  you only sign in to Steam again.
- **Where are my saves?** In `Internal storage/InStarsAndTime/www/save`. Backups go to
  `Internal storage/InStarsAndTime/save-backups`. The prologue has the same folders in
  `Internal storage/StartAgain`.

## How it works
The full tour for developers is in [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md). In short:

- A Kotlin / Jetpack Compose app. The games (RPG Maker MV on NW.js) run in a WebView
  on the top screen; [nwcompat](https://github.com/fifomori/nwcompat) stands in for NW.js.
- `App/app/src/main/assets/asat-parts/` patches the game and sends its state to the app.
- The companion is an Android `Presentation` on the second display.
- Portraits, icons and fonts are read at runtime from your own game folder. They are never
  shipped in the APK or stored in this repo.

## Privacy
ISAT-android has no server of its own. It doesn't collect analytics, track you or show ads.
It only talks to Steam and GitHub, and only for the things below.

**Steam sign-in.** You sign in by scanning a QR code with the Steam app on your phone, so
your password never goes through this app. Steam gives the app a login token, which is
stored encrypted with a key that stays inside your device (Android Keystore). SIGN OUT
deletes it, together with the saved achievement list of that account.

**What goes online:**
- **Steam:** your achievements, your Steam Cloud saves (only if cloud saves are on), and
  "In-Game" with the name of the game you started and your play time. Your Steam
  friends can see that status. Turn
  it off with SHOW AS PLAYING.
- **Steam's image server:** the achievement icons.
- **Steam's download servers:** the games' files, only when you download, check or update the
  game. Checking whether Steam has a newer version uses an anonymous connection: no account,
  nothing about you.
- **GitHub:** checking whether a newer release exists. Nothing about you is sent.

**What stays on your device:** your game files, mods, save backups and settings.

**Permissions, and why:**
- **All files access:** your game folder, saves and mods are in shared storage.
- **Install apps:** for the in-app updater. Android asks you to confirm every update.
- **Notifications, foreground service, keep awake:** the game download's progress notification
  with its Pause button, and keeping the download going with the screen off.
- **Vibrate:** rumble.
- **Internet:** Steam and GitHub.

## Use of AI
This app is built with [Claude Code](https://claude.com/claude-code), Anthropic's AI coding
assistant. Claude wrote most of the code. I decide what gets built and how it should look,
and I test every change on the AYN Thor while playing. Each commit that Claude worked on
says so with a `Co-Authored-By: Claude` line.

No AI-generated images are used. The games' art on screen is read from your own
copies.

## Credits
- [nwcompat](https://github.com/fifomori/nwcompat) by cafeed28 (MIT), runs the game in a WebView.
- [JavaSteam](https://github.com/Longi94/JavaSteam) (MIT), Steam sign-in, achievements and cloud saves.
- [ZXing](https://github.com/zxing/zxing) (Apache 2.0), QR codes.
- Spongy Castle (MIT) and Protocol Buffers (BSD), used by the Steam connection.

## License
The code in this repository is under the [MIT License](LICENSE). That covers this app only,
not the games.

In Stars and Time, its prologue and everything in them are © insertdisc5. ISAT-android is a player's side
project and has no connection to insertdisc5 or its publisher.
