# Ayn Stars And Time — plan and working notes

A dual-screen companion for **In Stars and Time** (ISAT, insertdisc5, 2023) on the AYN Thor.
Same family as BOICA, DS-Graveyard, Mistria-DS, TUNIC-DS and especially **Omori Dual Space**
(`../Omori-DS`), whose architecture this app copies: our own Kotlin app runs the player's
ISAT `www/` in a WebView on the top screen (nwcompat shims NW.js), and the companion is a
Compose `Presentation` on the bottom screen.

- **Name:** "Ayn Stars And Time" (folder name). Package `com.aynstars.companion`, code names
  `asat` (JS object `asat`, native bridge `asatNative`, patch file `assets/asat.js`).
- **Status (2026-12-23): 0.1.34, versionCode 63.** (0.1.32–0.1.34: POCKET tab, port step 6, see "6. POCKET tab"; tested by Claude. 0.1.31: signed with ISAT's own release key, reinstalled on the Thor, see "5. In-app updater". 0.1.30: in-app updater from GitHub releases, port step 5. 0.1.29: fix, a tap on the gear stats panel crashed the game in 0.1.28. 0.1.28: TOUCH in OPTIONS, gear and Achievements, port step 2c; tested by Claude. 0.1.27: TOUCH on the title, save list and choices, port step 2b; tested by Claude. 0.1.26: TOUCH setting, port step 2a, see "2a" below; tested by Claude. 0.1.25: "▲/▼ more" scroll hints (port step 4). 0.1.24: page zoom off (port step 1). Both installed, not yet seen on screen (OMORI was open on the Thor). 0.1.23: tap a foe on the top screen to target it, see "0.1.23 — tap foes"; the 0.1.22 hit and victory cards removed. 0.1.21: the mod's list button names the action, TURN OFF / TURN ON (124dp); the ON/OFF tag and status line show the state; MODS cards are equal width so the full name fits. Checked on screen by Claude. 0.1.20: MODS page tidied: + ADD ZIP / + ADD FOLDER and the hint moved into the MODS FOUND card under the list; REMOVE at the bottom of the right card, under the ON/OFF line; known mods show their real name ("16:9 Widescreen", Mods.Known.title); a green ON / grey OFF tag after each name so the state reads while its button is focused. Checked on screen by Claude: fits, d-pad down from the list reaches + ADD ZIP, right goes + ADD FOLDER then REMOVE. 0.1.19: STEAM & SAVES page fits the screen without scrolling (rows share the height, top row 1.3x, buttons at the bottom of each card); SEND ACHIEVEMENTS greyed out when everything is on Steam, focus then starts on SYNC NOW; shorter lines ("Steam is up to date.", "Achievements on Steam: X of Y", "On · Steam shows you in-game", "5 saves"); game-folder line dropped. 0.1.18: no hint on the bottom screen while the settings pages are open (it wrapped off-centre); other bottom hints centred. 0.1.17: MODS page has + ADD ZIP / + ADD FOLDER (Android picker; copies the part from the www folder on into mods/<name>/www via a hidden .adding- folder, 1 GB limit, rejects .. paths, works with Windows-made zips with backslashes; new mods start OFF) and REMOVE (press twice; deletes only that mod folder). ON/OFF per mod keeps the files. Code in ModInstall.kt. Tested by Claude: add zip, remove, add folder all work. 0.1.16: settings split into two pages, STEAM & SAVES (2x2 cards: account, cloud saves, show as playing, backups) and MODS (list with ON/OFF + info card); switch by tapping the tab, swiping, or L2/R2; launcher has two buttons, STEAM & SAVES and MODS. Tested by Claude: tabs, R2, swipe all work. 0.1.15: save/load and other framed menus drew only their last window with the widescreen mod, fixed, see "Mods". 0.1.14: zoom bug found and fixed, see "Zoomed-in picture". 0.1.13: optional mods, see "Mods"; the Nexus 16:9 widescreen mod in mods/16x9-Widescreen, left ON after Claude's test. 0.1.12: view diary for the zoom bug, see "Zoomed-in picture". 0.1.11: Steam over WebSocket only, see "Steam TCP logons refused". 0.1.10: Start opens the menu too, sent as the game's own button 9 "escape" instead of B. 0.1.8/0.1.9: in-game status + play time on Steam, see "In-game on Steam"; "Going to Steam" line gone from the achievement card. 0.1.7: new achievements show only the 2nd-screen card, no popup on top. 0.1.6: achievement unlocks fixed, see "Achievement unlocks never fired". 0.1.5: cheaper STARS side bars, see "Performance and the 60 fps cap". 0.1.4: launcher name is now "ISAT-android" (player's pick; the folder, package and in-app texts keep the old name); git repo started by the player, root .gitignore added. 0.1.3: 60 fps draw cap, about 30% less power; see "Performance and the 60 fps cap". 0.1.2: answers without quotes or "YOU CHOSE" label; Siffrin's box text right-aligned. 0.1.1: an answer right after Siffrin's lines goes into his box, one portrait (player: it showed twice). 0.1.0: Siffrin's lines on the right (name + portrait), his portrait beside chosen answers, Side Bars default STARS; see "0.1.0". 0.0.28: title Quit closes the app, sleep pauses the music, bust-only portraits, answers after hidden choices; see "0.0.28 fixes". 0.0.24–0.0.27: battle screen rework, see "Battle layout = the game's". 0.0.23: face-sheet portraits in the dialogue view are cropped to the one face the game showed, see "Face sheets". 0.0.22: dialogue boxes show a speaker's newest line on top, like the box order; chosen answers drop ALOE_ConditionalChoices' `<<condition>>` tags. 0.0.20/0.0.21: see their sections below.) (0.0.16: bottom-screen stars drift and twinkle on quiet screens; 0.0.17: Side Bars BLACK became STARS, the same sky in the bars, dimmed with game fades; 0.0.18–0.0.19: new launcher, see "Launcher redesign".) Features 1–5 + comfort items (0.0.2–0.0.3),
  opening-scene fix (0.0.4), Omori Dual Space ports (0.0.5) + test fixes (0.0.6): tested by
  Claude on the device. 0.0.7/0.0.8 (achievements, rumble, side bars, dim when idle):
  device-tested by Claude on the title screen (section 3). 0.0.9/0.0.10: Steam Cloud saves, upload
  verified with the player. 0.0.11/0.0.12: feedback round (map drag, dialogue restyle, battle screen, clock flash). Patch bump + versionCode +1 on every deploy.
- **No git yet** (player, 2026-12-06): git comes once there is an MVP.
  `vendor/nwcompat` is a plain copy of Omori-DS's submodule (MIT), not a submodule.

---

## 1. Research (2026-12-06)

### The install on the Thor
- Installed through **GameNative** (Wine), not DroidDeck:
  `/data/data/app.gamenative/Steam/steamapps/common/In Stars And Time` (547 MB, owner
  u0_a130). `www/` is ~215 MB (img 76 MB, audio 112 MB). Root needed to read it.
- **No saves anywhere on the device** (`find … -iname *.rpgsave`: none; `www/save` empty).
  The game hasn't been played on the Thor yet, or its saves are elsewhere (Steam Cloud?
  Wine prefix?). Ask the player.
- Version: page title `IN STARS AND TIME v1.0.6.3`.

### Engine
- **RPG Maker MV, core 1.6.2**, NW.js. Screen **816×624** (MV default, 4:3-ish 1.31:1;
  on the 1920×1080 top screen that is 1412×1080 with ~254 px sidebars).
- **Nothing is encrypted**: `data/*.json`, `img/**/*.png`, `audio/**/*.ogg` are plain.
  System.json has no `encryptionKey`. So: no key step, no `.rpgmvp` decryption (OMORI needed both).
- **Stock fixed-step loop** (`SceneManager.updateMain` with `_accumulator`), unlike OMORI 1.0.8,
  so the 120 Hz "runs at 2×" problem shouldn't happen. Our fast-forward scales the step instead.
  SRD_SuperToolsEngine wraps updateMain (check it still chains).
- 151 plugins, 122 on: Yanfly (Core, BattleEngineCore + **X_BattleSysATB** + VisualATBGauge,
  SaveCore 12 slots, OptionsCore, **X_MessageBacklog**), SRD HUDMaker / SuperTools /
  TranslationEngine (languages: data/Translations.json), VictorEngine damage popups,
  Olivia MetaControls, JKL_PersistentData (`persistent.rpgsave`), OrangeGreenworks (Steam),
  several insertdisc5_* tweaks, master2015hp_InStarTimeSnippet (menu extras, button prompts).
- Fonts: `fonts/VCR_OSD_MONO_1.001.ttf`, `fonts/BestTen-CRT.ttf` (usable at runtime on the 2nd screen).
- Video: `movies/Intro.webm` (+ .ivf/.ogg variants).

### nwcompat already knows ISAT
- Detected from the page title ("in stars and time" → target `instarsandtime`).
- One game patch: `patches/instarsandtime/loader.js` (VE_BasicModule reads `script.src`).
- 43 achievements in `node/achievements.js`. fifomori's note: "initial support, not fully
  tested, something will break". **Unverified on our shell — spike S1.**

### Game systems (from data/, 2026-12-06)
**Mechanics only.** The player hasn't played ISAT: story-related data (variable/switch
names, map names, enemy/skill/item names) stays out of this file and out of chat. Look it up
in the scratchpad data when code needs it, and describe it here by mechanic, not by name.
- **Party:** the five companions on the store page.
- **Battle:** ATB (YEP X_BattleSysATB, speed = agi, rubber-banding), sideview. Elements
  **Rock / Paper / Scissors** (+ Physical); every enemy has a damage rate per element. The
  enemy sprites show their type with a hand sign. Battle commands: attack, guard, items,
  skills. Turn count from `$gameTroop.turnCount()`.
- **Equipment:** three slot types (weapon, equipment, a third bonus slot).
- **Options already in-game:** battle background scroll, screen shakes, shaky text, text
  speed, its own dialogue fast-forward, message backlog.
- **Story state** (anything about the time loop beyond the store-page premise): exists in the
  data, deliberately not documented. Never show it raw.

---

## 2. Player's rules carried over from Omori Dual Space (don't relitigate)

- **It adds, it never duplicates.** ISAT already has a message backlog (YEP) — don't rebuild it.
- **The player hasn't played ISAT (2026-12-06).** No spoilers anywhere: not on screen, not
  in chat, not in this file. Talk in mechanics; never quote story data (variable/switch, map,
  enemy, skill, item names) unless the player has already seen it in game.
- **Spoiler-safe by construction**: the app only shows what the save has *shown*: owned
  items, met enemies, what the player did. Never variable/switch names, never editor map names.
- **Quiet is a valid state.** Cutscenes → a calm screen, not a busy one.
- **Game assets** may be read at runtime from the player's own game folder, never shipped in the APK.
- **Everything toggleable** through our entries in the game's own OPTIONS (YEP OptionsCore).
- **Tests use saves loaded in memory, never saved.** Never install over a running game without
  checking `topResumedActivity` and the player's OK.
- Commits (once git exists): `feat:` / `fix:` / `chore:` + short description.

---

## 3. Roadmap

### S1 — Spike: does ISAT run in our shell? (first evening)
| # | Check | Pass when |
|---|---|---|
| 1 | Boots from a copied `www/` (no key) | Title screen, music plays |
| 2 | Thor controller | A/B/D-pad/menu work; nothing opens Android's Back |
| 3 | Saves | New game → save → quit → continue works; file in `www/save` |
| 4 | Intro video | `movies/Intro.webm` plays (or is skipped cleanly) |
| 5 | Steam shim | OrangeGreenworks doesn't crash without Steam |
| 6 | Speed | 60 updates/s at 1× on the 120 Hz screen; R2 fast-forward works |
| 7 | Battle | A fight from start to end (ATB timing, damage popups) |

**Results (2026-12-06, 0.0.1, by Claude over adb/CDP; nothing saved):**
1. **Pass.** Splash logos → title. Two fixes were needed (both in asat.js):
   - 1b: YEP_CoreEngine snaps the scale to 0.5/1/1.5/2/3; the WebView viewport is 833×469 CSS
     px (DPR 2.3), so it picked 0.5 (940×720 picture). Now MV's plain stretch: 0.75 = 1412×1080.
   - 1c: nwcompat's greenworks shim lacks `getSteamId` etc.; OrangeGreenworks threw on load and
     skipped the rest of itself (the splash logos didn't play). Missing calls filled with
     offline answers.
2. **Partly.** A (keyevent BUTTON_A) works through ThorPad → VirtualGamepad. Real-pad test by the player still open.
3. **Open** — needs the player (a real save).
4. **Open** — the opening cutscene after New Game is map pictures, not the .webm; video not seen yet.
5. **Pass** after fix 1c ("Steam User: Thor" in the log, no errors).
6. **Pass.** 60 updates/s at 1× on the 120 Hz screen, 120 at 2× (R2), back to 60.
7. **Partly.** Test battle (troop 6, three enemies) runs: ATB gauges, HP, acting member all
   export correctly. Not fought to the end.

**Finding for M2:** the enemies' hands show their type (rock / paper / scissors hand signs on
the sprite), so the game shows weaknesses from the start: a matchup screen isn't a spoiler.

**Open issue:** the Thor's own dual-screen assistant panel (`com.odin.dualscreen.assistant`)
sat over the bottom screen during the test and kept focus (Back didn't close it), so the
companion couldn't be seen. Our Presentation window was there underneath (dumpsys). Ask the
player to close it and check the companion.

### M1 — Base app (this version, built 2026-12-06)
- Setup screen: finds the game in shared storage, or copies it out of GameNative (root,
  `su --mount-master`) to `/storage/emulated/0/InStarsAndTime/www`.
- Game screen (top): WebView + nwcompat + Thor pad + quit handling + keep-frame + fixed-step
  speed (R2, ×2) — the generic half of omorids.js, ported.
- Companion (bottom): one live **STATUS** screen fed by `asat.js` every 250 ms:
  scene, map display name, party (level, HP), gold; in battle the visible enemies with
  their HP bar and ATB gauge. Plain values only — proves the pipe end to end.
  Note: this STATUS screen copies HP/ATB the game already shows (breaks "adds, never
  duplicates"); it's a pipe test, replaced by M2.

### 0.0.2 / 0.0.3 — features 1–5 + comfort items (built 2026-12-06, player's pick)
The STATUS screen is gone. The bottom screen now switches by itself between three modes:
- **BATTLE:** turn timeline (next 8 turns from the ATB speeds, enemies in red, active member
  highlighted); one matchup card per foe (damage taken per hand sign, shown with the game's
  own icons 115–117; per member the ATK rate and a better skill if one exists); touch
  commands (command → skill/item list with descriptions → target, BACK).
- **EXPLORE:** MAP tab (fog of war, seen tiles stored in `$gameSystem._asatSeen`, so they
  persist in the save) and PARTY tab (stats, gear slots, tap a slot → options → preview →
  EQUIP, only where the game itself allows a gear change).
- **QUIET:** title screen, and story scenes the game plays by itself (after 1.2 s; back
  0.8 s after the scene ends). Also shown while a battle is still loading.
- **Comfort:** clock + battery in the left black bar of the top screen; save backup /
  restore on the setup screen (`/storage/emulated/0/InStarsAndTime/save-backups/`, restore
  refused while the game is open, keeps a `before-restore_` safety copy).

**Device test by Claude (2026-12-06, throwaway new game in memory, never saved):** map +
fog, party, gear options + EQUIP, battle cards, timeline, touch command → skills → BACK →
Attack → target → attack runs, quiet screen during a scene, backup + restore: all work.
Fixed during the test: emoji hand signs → game icons; battle data missing when no map was
loaded; setup screen needed scrolling to reach PLAY.
Not tested: the real controller with the companion open, a real save over a long session.
**0.0.4 (2026-12-07): player report "the opening conversation of a new game isn't seen as a
cutscene".** Not reproducible live (player was in another game). The data shows the opening
is a plain autorun event on the start map, reached via the game's own New Game command
(`Insertdisc5_FontChange.js`, also reserves a common event). Two suspects fixed:
the trigger is now taken when the event starts (`_asatTrigger`, patched into
`Game_Interpreter.setup`), because a page change mid-scene changes the event's live trigger;
each state part is tried separately, so one failing part can't freeze an old state; title,
pre-title splash map (HIME_PreTitleEvents) and game over now count as "not playing"
(before, the splash map left mapId > 0, so the title showed EXPLORE). If it still fails,
logcat `ASAT-js` has "asat message, not a scene: map M:E startTrigger … nowTrigger …"
(ids only) and "asat state part failed: …".

OPTIONS entries: built in 0.0.5 (below).

### M2 — Battle screen (first real feature) — built in 0.0.2, see above
- **Matchups:** per enemy its Rock/Paper/Scissors type (the sprite's hand sign shows it,
  seen 2026-12-06). Per party member: which of their attacks/skills hit which element.
- **ATB timeline:** who acts next (gauges are already on screen in-game: the add is the
  order + "your turn in ~N s", not a copy of the bars).
- Touch commands like Omori Dual Space's (Attack / Guard / Pockets / Craft, targets) — only if
  it beats pressing buttons. Ask the player.

### 0.1.23 — tap foes (player's pick, 2026-12-20)
- **What:** while the game asks for a foe, one tap on its sprite on the TOP screen = select + OK (asat.js 2c "asat-tap-foes"). Taps on empty space, portraits or in other menus do nothing. Friends are not tappable on top; they are in the bottom screen's list.
- **How:** the game's `TouchInput` is dead in our WebView (x, y stay 0), so a `pointerdown` listener keeps the tap for the next `Scene_Battle.update`. Hit box = the sprite's world position and size + 12 px; overlapping foes: nearest middle.
- **Tested by Claude on the Thor** (real taps, in-memory battle with 3 foes, 16:9 mod ON): right, middle and left foe each hit on one tap. Not tested with the mod OFF (4:3).
- **Removed:** 0.1.22's hit card and victory card, code and all.
- Test gotcha: troops can open with a scripted talk; clear `$gameTroop._interpreter` and `$gameMessage` first.

### M3 — Journal (parked until the player decides)
- Only ever built from what the player did in this save (watched live, never read from the
  data). Shape and content to be agreed with the player; see the 2026-12-06 feature list.

### M4 — Travel — built in 0.0.2, see above
- Map with fog of war (port Omori Dual Space's MapPanel: `isPassable`, seen tiles in the save).
- Party / gear / pockets from the 2nd screen (as in Omori Dual Space PARTY).

### 0.0.5 — ports from Omori Dual Space (player's pick, 2026-12-07)
Built 2026-12-07, tested on the device 2026-12-09 (results below; names in this list are the
0.0.5 ones, see the test notes for 0.0.6's renames).
- **Dual Screen category in the game's OPTIONS** (asat.js 1e), inserted before Controls in
  YEP_OptionsCore's `Yanfly.Param.OptionsCategories` with code-string entries like the
  game's own; values in `config.rpgsave` (`asatScenes`, `asatAutoText`, `asatFastSpeed`,
  `asatHints`, `asatMarkers`, `asatClock`). Our values are re-read from the config right
  after registering, in case the game read it before the patch ran.
- **Dialogue backlog** (3d): Select (pad button 8, unused by ISAT's GamepadConfig) toggles it on
  the 2nd screen; newest first, divider per conversation. Text is captured as the message
  window draws it (`processNormalCharacter`), so ISAT's custom codes (macros, shaking words,
  pauses) need no parsing; speaker from YEP's `Window_NameBox.refresh`. Battle-log messages
  skipped. Memory only, cleared on load / new game. No faces yet (ISAT's faces are custom bust
  images, not the 4×2 face grid).
- **During Scenes** option MAP / STAR / DIALOGUE (default DIALOGUE): in a scene the 2nd screen
  shows the current conversation's lines read so far (never the line that's on top right now).
- **Auto text** (3e): OFF / SLOW / NORMAL / FAST, Omori Dual Space's isTriggered hook; the wait
  follows characters drawn since the last stop, timed on the game clock (so it speeds up
  with fast forward; Graphics.frameCount would run at 120/s on the Thor).
- **R2 speeds** ×1.5 / ×2 / ×3 / ×4 (option, default ×2); tap the badge to step through.
  Not forced to ×1 anywhere yet: no timing-based minigame found by plugin name; check in play.
- **Map:** markers for save points (pages that call a common event with Open Save, 352; ISAT
  has one, used by 17 event pages) and people to talk to (action-button page with a sprite and
  a message). Kind only, never event names. Pinch zoom (×1–×4, follows the player),
  double-tap to fit, tap a marker for "Save point" / "Someone to talk to". Auto-reveal the
  whole map at 95 % of walkable tiles seen. ISAT has no shops (no 302 anywhere).

**Device test 2026-12-09 (0.0.5 → 0.0.6, throwaway new game, never saved; options reset to
defaults afterwards):**
- Title: star screen (0.0.4's "not playing" fix confirmed). New game: the opening counts as a
  scene from its first frame (event 7, start trigger 3) and stays one to its end, so 0.0.4's
  fix for the player's report is confirmed.
- OPTIONS: category registered before Controls; stepping a value + leaving saves it in
  config.rpgsave. Fixed in 0.0.6: "Dual Screen" cut off in the 240 px column → renamed
  **Thor** with speech-bubble icon 7 (83 was Controls' icon); "Better-Skill Hints" → "Skill
  Hints", "Clock & Battery" → "Clock" (overlapped the values); help texts got `<wordwrap>`.
- Auto text NORMAL carried the whole opening with no button press.
- Backlog / scene dialogue: fixed in 0.0.6: every word twice (YEP word wrap measures each
  word through processNormalCharacter with its own text state → record only
  `this._textState`). Speakers: ISAT never uses the name box together with a portrait
  (counted over all data: 11,267 portrait messages, 0 with a name box), so lines now carry
  the **bust portrait** (img/faces, 396×376, drawn at 52 dp) and the name only when the game
  showed one. Select opens / closes the backlog.
- Map: auto-reveal fired on the start room; on the next map markers showed (1 save ring, 4
  talk dots), tapping the ring showed "Save point".
- R2 = ×2, badge tap → ×3; Clock OFF hides the clock; Skill Hints OFF hides the skill lines.
- Not testable over adb: pinch zoom / double-tap (no multi-touch).

### 0.0.7 — achievements, rumble, side bars, dim when idle (player's pick, 2026-12-09)
Built 2026-12-09. **Device test by Claude the same day (0.0.7 → 0.0.8, title screen only, no
game started, nothing saved):** Steam QR appears (JavaSteam runs on the Thor; cancelled before
approval). Title shows "Achievements" before Options, fits the window. Screen opens: offline,
all 43 as "?" (0.0.7 had 42: one nwcompat key starts with a digit and is quoted, fixed in
0.0.8), X reveals the selected one and X hides it again (checked over CDP, not on screen, so
no names were seen). Blurred side bars work. The 9 Thor options fit; help texts were cut off
by the 2-line help box (also 0.0.6's During Scenes), all shortened to ≤ 79 characters in 0.0.8.
Unlock card shows on the 2nd screen (fake card via CDP). Rumble call reaches the vibrator
(dumpsys; "scale 0.00" is shown for every app on the Thor, not a muted setting); strength
untested by hand. Fixed in 0.0.8: OPTIONS opened from the title showed the splash map's MAP
tab on the 2nd screen (old bug; now `asat.started`, set by New Game / a loaded save, cleared
on the title); setup screen's plain texts were black on black (white default content colour);
header text clear of the window skin's L/R corner badges. Not tested: a real unlock, Steam
sync, rumble in battle, signed-in list with icons.
- **Steam achievements** (player: "like Omori, in the game; unlocked in colour, locked greyed
  a bit, hidden ones need a button press to show name / description"):
  - Title screen → **Achievements** (before Options; asat.js 4a, `Scene_AsatAchievements`):
    count, 8-column icon grid, info box with the selected one large. Locked = Steam's grey
    icon, or ours (grayscale + darker) when there is none. Hidden + locked = "?" box,
    "Hidden achievement"; **X** (RPG Maker `shift`, pad button 2) shows that one's name and
    description, X again hides it. Unlocked first, then locked.
  - List (AchievementList.kt): Steam's schema after a Steam sign-in (setup screen step 4, QR,
    `SteamAccount.kt` ported from Omori Dual Space: app 1677310, own login id "ASAT",
    token AES-GCM in the Keystore). Without sign-in: nwcompat's list (copied into the APK as
    `asat/nwcompat-achievements.js`), which has text for all 43 but no hidden flags and only
    11 real icons, so every locked one counts as hidden there.
  - Unlocks: wrapped `greenworks.activateAchievement` (asat.js 1c). Already on the Steam account
    → recorded quietly. New → nwcompat's popup with Steam's name/icon, a card on the 2nd screen
    (`AchievementCard`, 6 s), a rumble, and `SteamAccount.sync` right away when signed in
    (a sync asked for mid-sync runs after it). The setup screen also sends anything missing.
    Status texts never list ids (they can spoil), only counts.
- **Rumble** (option OFF / LIGHT / STRONG, default LIGHT; asat.js 3f): party member hit
  (stronger with more HP lost), knocked out, screen shakes (the hit's own shake skipped),
  new achievement. `VIBRATE` permission, Thor's default vibrator, USAGE_GAME.
- **Side Bars** (option BLUR / BLACK, default BLUR; asat.js 1g): 48×27 copy of each 4th frame,
  CSS blur behind the game canvas, fades with the screen / scene fade.
- **Dim When Idle** (option OFF / 1 MIN / 5 MIN, default 5 MIN): 2nd screen to 85 % black
  after no button (asat.js 1h activity) or touch; not in battle or the backlog; a touch wakes
  it without reaching the button; a new context or an unlock card wakes it.
- To check on the device: title command position (TitleCommandPosition offsets + one more
  row), the screen's layout in ISAT's font, icon loading, X reveal, option names fitting,
  blur behind the canvas, rumble strength.

### 0.0.11 — player feedback round (2026-12-10)
Player's first real play session; the player's saves are past the tutorial (5 files on Steam Cloud).
- **Map:** drag to look around when zoomed or on a big map (pan kept within the map's size,
  double-tap resets zoom + drag); tapped marker gets a ring, label bigger and plainer. Tapping
  markers already existed (0.0.5); not checked on a map this round (no map in the test game).
- **Dialogue screen** restyled like Omori Dual Space's backlog: framed boxes, name tag box,
  lines in a row from one speaker share one box (newest box on top, white frame; older grey).
  Narration/thoughts: faint frame. Header DIALOGUE + CLOSE (SELECT).
- **Portrait names:** bust lines never have a name box, and the bust plugin draws no name.
  Bust file code (1 letter) = the speaker's initial; each code fits one actor name (checked over
  Actors.json, counts only). asat.bustSpeaker names only current party members, so nobody is
  named before the game does. 2-letter codes stay unnamed.
- **Leaked "0":** the "clear" macro's \bustClear[0,0] left a digit in the recorded text;
  asat.commitMessage drops leftover digits/commas/] glued to the first character.
- **Battle closes the backlog** (LaunchedEffect on inBattle); Select still opens it in battle.
- **Battle screen:** turn order shows one round then ↻ (was repeating); buttons 18 sp, 58 dp
  min height, BACK 54 dp; foe card says WEAK / RESISTS with icons only for rates ≠ 1, or "No weak
  spot: all signs normal"; party lines only when someone's attack isn't normal or a skill does
  better ("Your attacks: all normal damage" otherwise), one per line (names were cut off).
- Checked by Claude on the device in a throwaway in-memory battle (troop 22 via CDP, never saved).
- **0.0.12 (same day), queue fail "clock shows at start with Clock OFF":** opts are sent only
  once ConfigManager.applyData ran (fallback: any scene past Scene_Boot); Kotlin's Opts default
  clock = false and the clock view starts GONE. Checked: 6 startup frames, no clock; title has
  configLoaded true, Clock 0.

### 0.0.13 — player feedback round 2 (2026-12-12)
- **Chosen answer:** Game_Message.onChoice hook (outside battle) records the question, then
  `{choice:true}` with the picked label; DialogueScreen shows it as a right-aligned "YOU CHOSE" box.
- **Long talks open the dialogue view** (Omori's 3l rule): lines shown in this run + Show Text
  lines ahead (same/lower indent, called common events, stop at 115) ≥ 3 → `state.story`.
- **Flicker:** LazyColumn key is the group's first line id (was the last, which changed on
  every new line from the same speaker).
- **Map double-tap:** tap detector keyed on map id only (markers changed every tick and reset it).
- **Profile opened the backlog:** common events reserved from a menu scene mark their
  interpreter `_asatMenu`; storyScene/longTalk ignore it. Verified by Claude: save loaded in
  memory, Profile open → common event 142, story false, bottom stays MAP.
- **Bonnie (non-battle member) in Party:** `extra` flag; list says "and tagging along!", detail
  "Doesn't fight: no level or stats to watch", gear kept. Verified by Claude on the device.
- Not yet checked: choice box, long-talk switch, flicker, double-tap (pinch can't be done over adb).

### 0.0.14–0.0.15 — Party tab like the game's menu (player's pick, 2026-12-12)
- **Portraits:** the menu's own art (`img/menus/faces/<folder>/Actor_<id>.png`, ~640×594,
  transparent line art). `asat.menuArt(id)` asks MOG_SceneMenu's `loadMenusFaces3` for the
  path by briefly catching `ImageManager.loadBitmap`, so the folder always follows the game's
  own choice (cached per actor + game variable 2). Kotlin `MenuArt` loads it from the game folder,
  file name matched case-insensitively.
- **Cards:** one tall card per fighter (art on white, black band with name, HP bar, HP, LV);
  the non-fighting extra as a small "and NAME! / tagging along" card (art zoomed 2.4×, it's a
  small figure on a big canvas). Tap → page: "◂ ALL", big portrait, ◂ ▸ to flip, stats/gear right.
- Checked by Claude on the device (save loaded in memory from the title screen, never saved).
- **Test gotcha:** loading a save while the game is still on Scene_PretitleMap crashes the map
  refresh (events don't match). Always wait for Scene_Title first.

### 0.0.18–0.0.19 — Launcher redesign (player's pick, 2026-12-12)
- `Launcher.kt`: ready screen in the game's look (drifting stars, VCR font), big PLAY already
  selected (controller A / Enter / D-pad centre), one save-status line, SAVES & STEAM page
  (saves + game folder left, Steam account + cloud saves right; B goes back). First run or a
  missing piece: only the step still to do ("STEP 1 OF 2").
- PLAY waits while a cloud sync runs ("SYNCING…", press again = play now), so the game never
  starts mid-download.
- Bottom screen during the launcher: `LauncherPresentation` (stars + "Press Ⓐ to play").
- **Gotcha:** Compose `clickable()` is only focusable outside touch mode, so a fresh screen had
  no focus and A did nothing. `IsatButton` uses `focusable()` + its own tap/confirm-key handling.
- GameAssets.font is no longer `lazy` (a read before the game folder was known cached null).
- Checked by Claude on the device: D-pad down + A opens SAVES & STEAM, B returns with PLAY
  selected, A starts the game. PLAY-waits-for-sync not seen live (sync finished before testing).

### 0.0.20 — name box icons in the dialogue screen (player, 2026-12-12)
- Some speakers have a small icon in the game's name box instead of a bust portrait. Seen live
  over CDP: the name box text is `\c[6]\i[<n>]  NAME  ` (standard RPG Maker icon code, IconSet
  32×32, 16 per row). Before this, `asat.clean` stripped the code, so only the name reached the app.
- asat.js 3d: `Window_NameBox.refresh` also records the `\i[n]` index (`asat.msg.icon`); the
  backlog line carries `icon` (only when the name box gave the speaker). `Line.icon` in
  AsatBridge; DialogueScreen's name tag is a Row with `GameIcon(icon, 20.dp)` before the name.
- To check on the device: icon size/position in the tag, a speaker with and one without an icon.

### 0.0.21 — retry on a busy Steam server (2026-12-13)
- SAVES & STEAM showed "Steam refused the sign-in: ServiceUnavailable" (2026-12-13). Steam was up
  (CM list answered, store/community 200, no outage reports): one busy login server. The login
  itself was fine (expired/revoked logins get other codes and sign out).
- SteamAccount: logon answers ServiceUnavailable / TryAnotherCM / Busy / Timeout mark the server
  BAD (`client.servers.tryMark(currentEndpoint, config.protocolTypes, BAD)`, checked in the
  javasteam-1.5.0 jar) and reconnect, which takes the next server. At most 2 retries (1.5 s, 3 s)
  before the error shows. A QR-approved login is reused on the retry. Same patch in Omori Dual
  Space 0.5.53.

### Next: ports from Omori Dual Space 0.6.x (player's pick, 2026-12-23)
Order: 1 → 4 → 2a → 2b → 2c; each step its own deploy + a Verify Queue check. Then the updater (5).
Not ported: shop mode (no Shop Processing command anywhere in the game's maps, common events or
troops, checked 2026-12-23), night scene and edge fill (OMORI-only).
**6. POCKET tab — BUILT 0.1.32–0.1.34 (2026-12-23; player: "POCKET tab without shops", ISAT has none).** A
third bottom-screen tab after MAP and PARTY: what the game's Pockets menu holds, always in view.
- **Facts (game data, counted without names):** Pockets = YEP_X_ItemCategories, order "Items,
  Category:Equipment, Category:Memories, HiddenItemA" (HiddenItemA named Souvenirs), sort by
  ALOE_ItemSkillSortPriority (`<Sort Priority: X>`, 130 entries). 100 items: 56 usable in the
  menu (occasion 0), 4 battle-only, 16 never; 25 of the menu-usable ones run a common event
  when used. 49 items have no icon. Gear: 21 weapons + 15 armors tagged Equipment, 52 armors +
  4 items tagged Memories. The game's own Pockets is a list (icon, name, count), not a grid.
- **A. asat.pockets() (asat.js):** no own copy of the rules: the categories from the game's
  Window_ItemCategory.makeCommandList and each list from Window_ItemList's includes + sort,
  run on a small stand-in object (no window drawn), so labels, order and contents are the
  game's. Per row: kind, id, name, count, icon, description, usable (see B). Rebuilt only
  when the bag changes ($gameParty._items / _weapons / _armors), sent in the state only then.
- **B. asat.useItem(id, actorId):** as Omori's useSnack and the game's Scene_ItemBase: only
  on the map while the player is free; user = the movable member with the best
  pharmacology; user.canUse (occasion, YEP_X_ItemRequirements); target = one member or the
  whole party by the item's scope; testApply first (buzz when nothing would change); then
  useItem + apply + the use sound. Items that run a common event stay in the game's own
  menu (see question 1).
- **C. PocketPanel.kt:** category tabs with the game's labels; a 2-column list in the
  battle-list window style (icon or blank, name, ×count) with "▼ more"; tap a row = its name
  and description in a strip below, plus USE buttons (one per member, or ALL). Battle-only
  items say "Battle only"; gear rows say who wears it (changing gear stays in PARTY).
- **D. Test on the Thor:** save 1 in memory; compare every category, label and order with the
  game's Pockets on the top screen; use a heal on a hurt member and check HP and count; a
  full-HP target buzzes; saves unchanged by checksum.
- **Size:** ~1 evening (A ~1 h, B ~45 min, C ~1.5 h, D ~45 min).
- **Player's picks (2026-12-23):** items that start a game event: only from the game's menu
  (POCKET says "Use it from the game's Pockets"); all categories shown, gear view only.
- **Found while testing:** the game's Pockets also lists the gear the party wears (YEP_ItemCore
  listEquippedItems puts it in front, ALOE's sort mixes it in); 0.1.33 runs that step too and
  marks those rows "worn" ("Worn by <name>" below). Descriptions use the game's own text
  codes (\v[n] for "an ally", <br>); 0.1.32's plain strip left "of 's HP.<br>", 0.1.34 runs
  Window_Base.convertEscapeCharacters on a stand-in instead.
- **Tested by Claude on the Thor (0.1.34, save 1 in memory):** all 4 categories (labels,
  items, counts, order) equal to the game's Scene_Item windows, read side by side; 44
  descriptions without leftover codes; a heal on a member at half HP: +321 HP, count 3 → 2;
  the same on full HP: buzz, nothing used, "That wouldn't do anything right now" (wording
  0.1.34); an event item says to use it from the game's Pockets; worn gear marked; "▼ more"
  on the longer list. Save files unchanged by checksum. Not tested: a whole-party item, a
  KO'd member, the mod OFF.

**1. Page zoom off — BUILT 0.1.24 (2026-12-23), same as Omori: viewport min/max scale 1, touch-action none, WebView zoom off. Not device-checked yet.** Omori 0.6.52: a pinch / two-finger touch zoomed the page
~1.15× because the WebView never had zoom off. Ours neither (only `user-scalable=no` in
index.html). Possible second cause of the "zoomed-in picture" (0.1.14 fixed the PIXI overlay one).
- GameWebView: `setSupportZoom(false)`, `builtInZoomControls = false`, `displayZoomControls = false`.
- assets/index.html: viewport `width=device-width, initial-scale=1, minimum-scale=1, maximum-scale=1,
  user-scalable=no`; CSS `touch-action: none` on html/body/canvas.
- Check: view diary (ViewLog) shows zoom 1.000 after taps; the player tries a pinch (adb can't).

**4. "▼ more" scroll hints — BUILT 0.1.25 (2026-12-23): ScrollHints.kt on the battle list (fades into the window), backlog, PARTY detail and MODS list (black box). Not device-checked yet.** Port Omori's `ScrollHints.kt` (MoreEdges: a tappable faded
strip at the top/bottom edge that scrolls ~75% of the visible list). Use on every bottom-screen
list that can overflow: battle skills/items grid, gear options in PARTY, the dialogue backlog,
the MODS list. Check each on the device with a long list.

**2. TOUCH setting (~2–3 evenings, in three steps).** OPTIONS → Thor → TOUCH OFF / ON, default ON.
- **2a. Base — BUILT 0.1.26 (2026-12-23).** Cause found: nwcompat's virtual gamepad
  (vendor/nwcompat/patches/common/gamepad.js) wraps every TouchInput handler in
  `this._touchInputEnabled && !Draggable.inEditMode`, switch off; same as OMORI. Patch
  "asat-touch" drives it from OPTIONS → Thor → Touch (OFF / ON, default ON) and adds Omori's
  rules (no tap-to-walk, no two-finger cancel, quick tap advances text, tap outside = back, tap
  on another shown panel = A, YEP target windows take no taps). "Shown" also needs alpha > 0, so
  our hidden battle skill / item lists ignore taps. "asat-touch-menu": MOG_SceneMenu's own icon
  tapping used the sprites' local x / y, 152 px off with the 16:9 mod; now through
  worldTransform, and a tap that hits nothing = back.
  **Tested by Claude on the Thor (16:9 mod ON, save 1 loaded in memory, saves unchanged by
  checksum):** map tap doesn't walk; a message closes on one tap; pause menu: empty tap = back,
  Pockets icon opens Pockets; Pockets: tab tap = cursor, again = into the list, item tap = cursor,
  black side = back step by step to the menu; battle: taps on the hidden skill list do nothing,
  a foe tap picks once. Not tested: mod OFF, choices, title, save screen, equip, options (2b/2c).
  Test gotcha: CDP evaluations share one scope, so top-level `const` names clash between calls;
  wrap test code in an IIFE.
- **2a (original plan).** First find out why the game's TouchInput stays dead (0.1.23 test: x, y
  stay 0 after a tap, while our own `pointerdown` listener works). RPG Maker's touch handlers are
  there; DisableMouse only blocks `mousedown`. Check over CDP whether `touchstart` reaches the
  page, and `Graphics.isInsideCanvas` with our scale. Then Omori's rules: no tap-to-walk; no
  two-finger cancel; a quick tap advances text; hidden windows ignore taps (our battle skill and
  item windows are alpha 0 on top, so taps there must not pick a move); battle targets keep the
  0.1.23 code (no double pick); a tap outside the active menu = back (not in battle, not on
  choices).
- **2b. Title, saves, choices — BUILT 0.1.27 (2026-12-23).** None of the plugins (TitleCommandPosition,
  MOG_TitleLayers, YEP_SaveCore, MultiLineChoices, HIME_LargeChoices, ALOE_ConditionalChoices) has
  its own tap code, so 2a's RPG Maker tapping covers title and choices as is. The save list needed
  a patch ("asat-touch-files", from Omori 0.6.57): a swipe moved the cursor and could even open
  LOAD / SAVE / DELETE; now a drag scrolls by whole rows and a tap counts only on release without
  a drag (new file = cursor, same file = OK); beside the list = back.
  **Tested by Claude on the Thor (16:9 mod ON, saves unchanged by checksum):** title: tap = cursor,
  again = OK (Continue → load screen), empty tap does nothing (the title has no back); save list:
  tap = cursor, swipes scroll both ways without picking, tap again = LOAD / SAVE / DELETE row,
  black side = back to the list, then to the title; a test choice of three (own text, save 1 in
  memory): map and question taps do nothing, answer tap = cursor, again = answered. Drawn rows
  line up with the hit boxes. Not tested: mod OFF; the Delete button (left alone on purpose).
- **2b (original plan).** Title commands (TitleCommandPosition, MOG_TitleLayers,
  ARP exit): tap = cursor there, tap again = OK. Save / load (YEP_SaveCore): swipe the list, tap
  a file, tap again = OK. Choices (MultiLineChoices, HIME_LargeChoices, ALOE_ConditionalChoices):
  check the drawn rows line up with the hit boxes (Omori's file prompt was 28 px off).
- **2c. Gear, options, Achievements — BUILT 0.1.28, fixed 0.1.29 (2026-12-23).** Pause menu, party
  picker and Pockets already worked from 2a. New: "asat-touch-options" (Omori 0.6.59 / 0.6.61):
  a tap in an OPTIONS row's value column sets it (left half = left, right half = right); volume
  bars take the touched value and follow a drag in 5 % steps; a tap on the name only points.
  Gear: YEP_EquipCore's "tap the stats panel" check used the panel's own x / y (152 px off with
  the mod); now through its place on screen. 0.1.28 called isTouchedInsideFrame on the stats
  panel, a plain Window_Base without it: the first tap there crashed the game (seen by the
  player on the top screen). 0.1.29 hit-tests through worldTransform instead. Achievements: a
  second tap on a hidden, locked one shows its name (like X), a third hides it.
  **Tested by Claude on the Thor (16:9 mod ON):** OPTIONS from the title with the player's real
  settings, all put back: BGM bar tap 25 % = 25, drag = 85, tap 50 % = 50; Command Remember
  right = on, left = off; Auto Text right / left; name tap only selects. Achievements: tap =
  cursor, again = shown, again = hidden (the first tap right after opening the screen was
  dropped, likely during its fade-in). Gear on 0.1.29 (save 1 in memory, nothing equipped or
  saved): tap Equip = slots, tap a slot = cursor, again = item list, stats panel tap = back one
  step (ISAT has one stats page, nothing to flip), black side = back step by step to the map.
  Save files unchanged by checksum; config.rpgsave re-written when OPTIONS closed, values the same.
  Not tested: mod OFF; equipping by tap (left alone so nothing changed).
- Test every step with the 16:9 mod ON and OFF: the mod frames menus at 152,3, so hit boxes must
  go through the windows' own canvasToLocal, never fixed numbers.

**5. In-app updater — BUILT 0.1.30 (2026-12-23; player made the repo public).** Port of Omori
Dual Space's Updater.kt.
- **Key:** `H:\Projecten\AYN Thor\keys\isat-android.jks` (outside every repo), alias
  isat-android, RSA 4096, "CN=ISAT-android, O=jvdwijk", valid to 2126, cert SHA-256
  F3:54:9F:88:…:5D:86. Password (random) in `App/keystore.properties` (git-ignored). Every
  build, debug included, is signed with it. Losing the .jks or the properties file = installed
  copies can never update again: back both up. 0.1.30 briefly used a copy of the PC's debug
  key (no reinstall needed); the player picked an own key instead (public password, shared
  with every other debug build on this PC), before the first release.
- **Thor moved to the new key on 2026-12-23 (0.1.31):** app data (files, shared_prefs,
  app_webview, app_textures) tarred with root, uninstall, install, untar, chown to the new uid
  (10208), and `chcon -R` to the data folder's own label (restorecon left the files without the
  app's MLS categories c208,c256,…, which the app can't read). All-files access back with
  `appops set com.aynstars.companion MANAGE_EXTERNAL_STORAGE allow`. Saves, mods and save
  backups (shared storage) unchanged by checksum. The Steam sign-in is lost (its token is
  encrypted with an Android Keystore key that went with the uninstall): QR sign-in again. The
  Magisk grant is only needed for "Copy from GameNative", so it can wait for its prompt.
  Player confirmed 2026-12-23: Steam signed in again, ISAT works; the data backups deleted.
- **Updater.kt:** launcher checks `releases/latest` of jvdwijk/ISAT-android whenever it comes
  to the front, at most once a minute; quiet when offline or without a release. Under the
  version line an "UPDATE TO V… · N MB ›" button (d-pad up from PLAY), then "Install unknown
  apps" switch if needed → download to cache → check package, newer versionCode, same signer →
  PackageInstaller session; its answers come back to MainActivity (ACTION_STATUS).
- **Releases:** `tools/release.sh` builds the signed release APK `ISAT-android-v<ver>.apk` and
  runs `gh release create v<ver>` with the `## [<ver>]` section of CHANGELOG.md as notes;
  refuses with uncommitted or unpushed work. CHANGELOG.md started at 0.1.30.
- **Test without a release (debug builds):** `am start -n com.aynstars.companion/.MainActivity
  --es fakeUpdate 9.9.9` shows the button (its UPDATE fails on purpose).
- **Status:** 0.1.31 installed with the new key (apksigner checked). Not yet seen on screen
  (OMORI was open). **Releases:** v0.1.31 (first, 2026-12-23, github.com/jvdwijk/ISAT-android/
  releases/tag/v0.1.31, ISAT-android-v0.1.31.apk 38 MB, signer F3:54:…:5D:86 checked); v0.1.34 (POCKET tab,
  2026-12-23, releases/tag/v0.1.34, ISAT-android-v0.1.34.apk 38 MB, signer F3:54:…:5D:86 checked). The Thor
  already runs 0.1.31, so the update line first shows with the next release.

### Later / nice to have (player, 2026-12-07: written down, not now)
- ~~**Battery cost of the in-game Steam connection**~~ Measured 2026-12-18: no cost. Title screen, 3 rounds × 60 s each, on vs off alternating: system power on 4621/4744/4737 mW (avg ~4700), off 4773/4771/4699 (avg ~4750); CPU 21–26% both; Wi-Fi packets 393–494 vs 365–504. The difference is inside the noise.
- **Foe journal tab:** every foe met in this save with its hand-sign weaknesses, to plan
  before a fight. Only foes the save has seen.
- ~~**Battle extras** (hit card, victory card)~~: built 0.1.22, removed 0.1.23 (player, 2026-12-20: not sure they like it).
- ~~Save transfer with GameNative's install~~: replaced by Steam Cloud saves (0.0.9, below).

### 0.0.9 — Steam Cloud saves (player's pick, 2026-12-09)
Built 2026-12-09, installed; **not yet run against Steam** (the player hasn't signed in yet).
- **Facts:** ISAT has Steam Cloud (store categories). Its rules, read from Steam's app info
  ("ufs", anonymous PICS query with node `steam-user` in the scratchpad): root `gameinstall`,
  path `www/save`, pattern `*`, max 50 files, 10 MB. So cloud names are
  `%GameInstall%www/save/<file>`: the same folder this app plays from. GameNative never ran ISAT
  (no remotecache.vdf, no saves in its copy).
- **JavaSteam:** 1.5.0 has no Cloud service; 1.8.0 does but needs Kotlin 2.2 (we're on 1.9).
  Running a downloaded protoc was refused by the permission check, so `SaveCloud.kt` encodes the
  six Cloud calls by hand (CodedOutputStream/CodedInputStream, field numbers from 1.8.0's
  steammessages_cloud.steamclient.proto) inside JavaSteam's empty `NoResponse` message; its
  unknown fields pass through (round trip checked in jshell). Calls: GetAppFileChangelist,
  ClientFileDownload, BeginAppUploadBatch, ClientBeginFileUpload (+ HTTP PUT blocks),
  ClientCommitFileUpload, CompleteAppUploadBatchBlocking. Upload/download flow follows
  GameNative's SteamAutoCloud.kt.
- **Rules:** per file, against its SHA-1 at the last sync (prefs `cloudManifest`): changed on
  one side → that side wins; both / never synced → newest timestamp wins. Copy to
  `save-backups/before-cloud_<date>` before any download. Never deletes, either side.
  `nwcompat.json` is ours and not synced. No download while the game is open.
- **When:** setup screen open (both ways, with the achievement sync, also right after QR
  sign-in); leaving the game (GameActivity.onPause: upload only, and only when a save changed —
  no Steam session otherwise). Setup screen: Sync saves now, Turn cloud saves off/on.
- **Verified 2026-12-09 (0.0.9/0.0.10):** the player signed in; first sync sent 2 files
  (config + filePersistent, no slots yet). After reinstalling, the next sync read Steam's list back:
  "Save folder matches Steam Cloud (2 files there)", so upload + list both work. 0.0.10:
  the notes say "files", not "saves" (the folder also holds settings).
- **Still to verify:** a PC or GameNative Steam sees them; a save made there comes back in here
  (the download path is untested).

### To discuss with the player: why widescreen is harder for ISAT than for OMORI
Player asked (2026-12-07) to talk this through later. Points to bring:
- OMORI is 640×480; 960×540 is exactly 2× the 1080p screen, so wide = sharp pixels and the
  same height. ISAT is 816×624: a 16:9 picture at that height is ~1109×624, and 1080/624 =
  1.73×, not a whole number, so pixels are uneven either way (or the picture shrinks).
- Wide needs every scene laid out again: Omori Dual Space did battles, title, save screen and
  big maps one by one (PLAN 1h, a large part of omorids.js). ISAT's battle uses SRD HUD Maker /
  OrangeHud / VisualNovelBusts / many YEP battle plugins with fixed 816-wide positions.
- Maps narrower than the wider view show black or the next room (spoiler risk: rooms you
  haven't entered). Omori Dual Space only went wide on maps with one big room.
- Pictures used for scenes are drawn for 816×624 and would need letterboxing.
- Possible small version: wide only in battles, like Omori's start. Ask the player first.
- Share the shell with Omori-DS (the idea file proposed one app for both; the player chose a
  separate app on 2026-12-06).

**Discussed 2026-12-09 — TABLED until the player has played a bit.** Player's lean: option 1,
wide on big exploring maps only (battles, scenes, rooms stay 4:3 with blurred bars).
Facts from www/data (counts only): 217 maps; 157 ≤ 17 tiles wide (fit today's view), 16 at
18–23, 44 ≥ 24 (a 16:9 view at 624 high is ~23.1 tiles of 48 px). 194 maps are parallax
pictures, so packed rooms can't be found from tile data: the 42 wide parallax maps need a
picture scan for dark gaps, then the player's play. Sharpness is not an argument: today is
already 1.73× (uneven); only 960×540 would be exactly 2× (about 2 tile rows less). Spoiler
risk from neighbouring rooms is rare (small packed maps are excluded anyway): a testing job.
Estimate given: 2–3 evenings to a first version, then fixes from play.
- **Nexus "16x9 Widescreen" mod, checked 2026-12-18** (player's download, v1.0.2, manual install;
  read only, never run). Contents: 7 plugins, a plugin list (`Lev_Wide16x9.json`), a replacement
  `main.js`, ~150 wider images (a few overwrite original pictures/battlers). No network, file-write
  or eval calls; only `main.js` reads local files (to find the plugin list). No readme or license.
  How it works: the whole game runs at **1120×630** with 48 px tiles kept (maps show ~6 more
  columns, same height). Maps are wide everywhere, with render-only decorative tiles past the edges
  of maps the author reviewed (answers the black / neighbour-room worry). Menus and battles stay
  816×624, centred with black side frames. Pictures follow a per-picture policy (369 entries:
  extend, mask, flat colour or redrawn wide art); wide title screens; dialogue box kept on screen.
  Event "wake" distance is kept at the old view size, so events behave as before. Saves work both
  ways (camera re-centred once on load).
  **Fit with this app:** its `main.js` needs `nw.App.startPath`, which nwcompat doesn't shim. So
  skip it and do the same in an asat.js patch: if `js/plugins/Lev_Wide16x9.json` exists, append
  its plugins to `$plugins` and set YEP Screen Width/Height to 1120×630. asat-scale already uses
  the same fit math (1120×630 → ~1851×1041 on the 1080p screen, ~1.71× like today). The player
  keeps it in its own mods folder (see "Mods" below), not over the game's `www`. Versus our option 1: wider in more
  places, battles/menus stay 4:3 (the player's lean anyway). Estimate: ~1 evening + play-testing.

### Mods (built 0.1.13–0.1.15, 2026-12-18; designed player: "use the mod loader; mods optional; maybe more mods later")
- **Where:** `/storage/emulated/0/InStarsAndTime/mods/<name>/www/…`, one folder per mod, unzipped
  as downloaded. The game's own `www` is never changed, so OFF really is the original game.
- **Overlay (Kotlin):** GameWebView's `shouldInterceptRequest` and NwCompatBridge's `fsReadFile`/
  `fsStat` already resolve every game file. With a mod ON, `path` is looked up in
  `mods/<name>/www/path` first, then the game. Writes (saves, config) always go to the game folder.
  Never overlaid: `js/main.js` and `js/plugins.js` (the mod's `main.js` needs `nw.App.startPath`,
  which nwcompat lacks; our loader does its job instead).
- **Loader (`asat-mods.js`, asset, between `plugins.js` and `main.js` in index.html):** asks
  `asatNative` for the ON mods, then does what the mod's `main.js` does: every plugin-list JSON in
  the mod's `js/plugins/` (e.g. `Lev_Wide16x9.json`) is appended to `$plugins` (skip names already
  there); a known-mod profile sets extras (widescreen: YEP Screen 1120×630). Mods without a list
  (image swaps only) work through the overlay alone.
- **Wide mode in our app** (when the widescreen profile is ON): side bars (1g) and the side-bar
  clock off (bars are only ~34 px); fast-forward badge moves onto the picture edge; our
  Achievements scene framed at 816 wide in the middle like the mod's menus. Companion screen: no
  change. Saves, cloud sync and achievements: no change.
- **Launcher:** a MODS section under SHOW AS PLAYING: one row per folder found (name, "known" or
  "unknown, may not work", ON/OFF), applies at the next PLAY; a line on where to put mods.
- **Tested by Claude on the Thor (0.1.15, 2026-12-18):** loader adds the mod's 7 plugins; title,
  map (a 17-tile room centred, mod's background art across the full width) fill 1920×1080;
  Achievements screen and save/load framed 4:3; loading a save works; mod OFF = 4:3 with side bars
  and clock as before. No save file changed by the test.
- **Fix 0.1.15 (asat.js 1b1 "asat-wide-windows"):** the mod moves menu window layers to 152,3 at
  816×624; nwcompat's window layer (MZ backport) takes its filter area from the layer, and with a
  layer smaller than the picture each window's scissor clear wiped the earlier windows (save screen
  showed only its bottom window over the title art). With the mod ON the filter area is now the
  whole picture. Not needed without the mod (the layer is the whole picture there).
- **Mod author's terms** (Nexus page read via Chrome 2026-12-18; author Sobek061, uploaded
  2026-12-13): no re-upload anywhere; modifying their files, using their assets, AI-modifying their
  files, and forks/parallel versions all need the author's permission. Our plan fits: the player
  downloads it, the app loads the files unchanged and never ships them; we only skip their
  `main.js` (same job done by our loader, their file untouched). Page notes: tested on the Windows
  English game 1.0.6.3.1; made with AI help (code and extended art, disclosed); Nexus virus scan
  says "some suspicious files" (our read found no network/write/eval code); the shared `main.js`
  also loads the same author's Camera Zoom, 8 Direction Movement and Deltarune Style Dialogue mods,
  which are candidates for later mod options.

---

## 4. How to work

### Build and deploy
```
cd App
./gradlew.bat assembleDebug -q
adb install -r app/build/outputs/apk/debug/app-debug.apk
```
`asat.js` is an app asset: reinstall + relaunch picks it up. nwcompat's bundle is prebuilt in
`vendor/nwcompat/dist/bundle.js`; rebuild with `tools/build-nwcompat.sh` only if nwcompat changes.

### Device
- Same as Omori Dual Space: displays top `4630946441858561667`, bottom `4630946482288158084`.
- Root: always `su --mount-master` (Magisk's per-app namespace hides other apps' /data/data).
  Never let a Magisk prompt time out in a test (saved as deny forever).
- Start: `am start -n com.aynstars.companion/.MainActivity`.
- CDP: debug builds allow WebView debugging: `adb forward tcp:9333
  localabstract:webview_devtools_remote_<pid>`. JS console → logcat tag `ASAT-js`.

### Research data
Pulled `www/data` + `www/js` live in the scratchpad only (never in a repo). Map/variable
names there are spoilers: don't paste them into the UI.

---

### Face sheets (0.0.23)
- Not every face is a `[BUST]` file: `img/faces/xxx_battle_1..3.png` are standard MV sheets, 576×1008 = 4×7 cells of 144 px, two rows (8 cells) per character. The app drew the whole sheet (player, 2026-12-13).
- asat.js `faceRef()` sends `name#faceIndex` for non-bust faces; `GameAssets.face` crops cell `(i%4, i/4)` × 144. The dialogue view starts a new box per character (`sheet#index/8`). Lines recorded before 0.0.23 show cell 0.

### Battle layout = the game's (0.0.24)
- Player, 2026-12-13: the bottom list was 1 column while the game's skill list is 2 (`Window_BattleSkill.maxCols() = 2`, commands 4), so Down picked a different move than expected. Options page: https://claude.ai/artifact/Q3MESvjh1UsQhh42MBz3yi, player picked A (mirror) + keep the description.
- Removed: foe matchup cards (WEAK/RESISTS, ×rates, better-skill hints), `asat.matchup`/`rateOf`/`damageSkills`, the Skill Hints option. The game wants you to learn a foe's type from its look.
- Bottom: timeline, command row 4 across (kept, dimmed, while in a list), skills/items in the window's own `cols` (empty rows keep their cell), description panel, BACK.
- Top: `Window_BattleSkill` / `Window_BattleItem` drawn at alpha 0 (patch "asat-battle-lists"), always for now. Help window stays. Targets: still picked on the top screen (player's choice).
- Device test by Claude (0.0.24, in-memory battle from the title, nothing saved): bottom grid 2 columns, Down went from cell 0 to cell 2 like the game; top skill window alpha 0, help bar visible. The game itself hides the portrait row while a list is open (the list normally covers it), so that area is empty now. Test gotcha: a save loaded from the title keeps the map's screen tint (was [-255,-255,-255]) → black battle; `$gameScreen.startTint([0,0,0,0],1)`.
- 0.0.25: descriptions went through `asat.clean` raw, dropping `\v[n]` words ("Makes all  FASTER") and keeping `<br>`. Now the window's own `convertEscapeCharacters` first, `<br>` → space.
- 0.0.26–0.0.27 (player: "mimic the top screen more", "the description box hides the skills"): description box dropped (top bar has it). `GameWindow` frame (thick + thin line, ✦ corners) around the command row, the list and BACK; `Cursor` = white outline with ✦ corners instead of filled tiles. Command names go through `convertEscapeCharacters` (ISAT's are `\#\i[164]\#\v[317]`), the `\i` icon is sent along (Attack's hand). 0.0.27: smaller padding/text so "Attack" and long skill names fit. Device-tested: Odile's 5 skills fit, Down ×2 from cell 0 lands on cell 4.

### 0.0.28 fixes (player feedback 2026-12-14)
- **Title Quit kept the app running:** ARP_TitleCommandExit calls `require('nw.gui').Window.get().close()` when `Utils.isNwjs()` (true under nwcompat), and nwcompat's `close()` is empty. Patched (instance + prototype) to `asatNative.quit()`.
- **Music on in sleep:** GameActivity already sends nw "minimize"/"restore" (onPause/onResume); OMORI's code listens, ISAT's doesn't. "asat-pause-audio" suspends/resumes `WebAudio._context`.
- **Siffrin's portrait missing:** some lines have no faceName; the game puts the bust up itself (`_messageWindow._messageBodyBustSprite._bustName`, Irina_VisualNovelBusts). commitMessage takes the shown bust when the face is empty.
- **Answer missing from the backlog:** ALOE_ConditionalChoices calls `onChoice(n)` with n = index in the FULL list (`$gameTemp._originalChoices`); `this._choices` holds only the visible ones, so `_choices[n]` was undefined whenever a hidden choice came first. Now reads the full list, like the game's own recorder (master2015hp `onChoice`).

### 0.1.0 (2026-12-14)
- Backlog lines carry `self` (`asat.isSelf`: speaker = actor 1's name, Siffrin): the app puts those groups on the right, portrait right, name tag right-aligned. Everyone else stays left.
- Chosen answers carry the bust shown during the choice (`asat.shownBust()`, shared with commitMessage); ChoiceBox draws it right of the answer, green frame.
- Defaults: player confirmed current Thor settings, but only Side Bars changes (STARS, def 1); R2 Speed stays x2 (player: "R2 stays x2").
- Device check by Claude: synthetic in-memory backlog lines rendered right-side Siffrin + choice portrait; `isSelf('Siffrin')` true, Mirabelle false. Backlog cleared, back to title, nothing saved.

### Performance and the 60 fps cap (0.1.3, 2026-12-14)
- Measured with a scratchpad script (/data/local/tmp/measure.sh): CPU busy from /proc/stat, kgsl gpu_busy_percentage, system power = USB in minus battery current×voltage (charging, so an estimate), SurfaceFlinger timestats fps. 45 s per screen.
- Before (0.1.2): title 29% CPU / 16% GPU / 6.3 W / 108 fps; map 27% / 15% / 6.1 W / 92 fps. Idle home: 6% / 3% / 3.2 W.
- DroidDeck (Steam + Proton, PC version 1.0.6.3), same map: 54% CPU / 16% GPU / 7.5 W.
- Cause: the game steps 60 times a second, but the Thor's 120 Hz screen asks for frames 120 times a second, so MV drew the same picture twice.
- Fix: patch "asat-60fps" (the last patch in asat.js) only draws when updateScene ran since the last draw. The renderer already keeps its buffer (preserveDrawingBuffer, patch 1f), so a skipped frame shows the last picture.
- After (0.1.3): title 37% CPU / 10% GPU / 4.5 W; map 29% / 8% / 4.3 W. CDP check on the map: 60.1 updates/s, 60.1 draws/s, never 2 updates in one frame. SurfaceFlinger counts 44–48 fps because it skips frames that didn't change.
- Extra power over idle on the map: 2.9 W → 1.1 W (DroidDeck: 4.3 W).
- Real 120 fps isn't worth it: the game logic is tied to 60 steps a second.
- Player check (2026-12-14): "it feels smooth". Confirmed, keep the cap.
- Side bars (2026-12-15, map, 45 s each, Side Bars forced in memory): nothing drawn 3.6 W / 9% GPU; BLUR 4.1 W / 14%; STARS 4.2 W / 9%. STARS redrew one full-screen canvas 30×/s.
- 0.1.5: STARS draws on one small canvas per bar (sized from Graphics._canvas's rect), 10×/s. Same map: 3.8 W / 9% GPU. Device screenshot: stars in both bars.
- Steam Cloud PC → Thor confirmed by Claude (2026-12-15): the player saved slot 5 on PC; the setup screen's full sync brought file5.rpgsave in (PC save time kept). A sync started while the game is open only counts downloads as "waiting".

### Achievement unlocks never fired (0.1.6, 2026-12-15)
- Player: no unlocks, though save 4 is past several. `save/nwcompat.json` was still `{}`, so nothing was recorded locally either; not a Steam sync problem.
- Cause: OrangeGreenworks calls `greenworks.isSteamRunning()` before every unlock. Neither nwcompat's shim nor asat.js 1c had it: TypeError, swallowed by YEP_CoreEngine's `command355`. Fix: 1c adds `isSteamRunning` → true.
- Confirmed by the player and on Steam (2026-12-15): `jackpot` unlocked from save 5, card shown, unlock time stored by Steam. The player is re-triggering `act1` and `act2` too.
- 0.1.7 (player): top-screen popup removed; asat.js gives nwcompat a hidden element instead.
- Unlocks missed before 0.1.6 do not come back by themselves. A catch-up on save load is possible (switch 27 ⇒ `jackpot`; variable 2 ≥ 2 ⇒ `act1`, `act2`), but the player re-triggers them from older saves and wants no catch-up (2026-12-15). Not built.

### In-game on Steam (0.1.8–0.1.9, 2026-12-15)
- Player wants Steam to show ISAT as being played and count the hours, with an on/off switch (SAVES & STEAM > SHOW AS PLAYING, default on; pref `playingOn`).
- `SteamPresence.kt`: a second JavaSteam session, open while the game is on screen, sends `ClientGamesPlayedWithDataBlob` (0.1.8: `ClientGamesPlayed`) with app 1677310. Own login id "ASAP", so the short sync sessions ("ASAT") shouldn't replace it.
- Sleep / app switch / quit: GameActivity.onPause → the same message with no games, log off. Wake: onResume → new session. If sleep cuts the network first, Steam has to drop the silent session itself.
- Offline: the game is unaffected; retries after 3 s, growing to 60 s. Offline hours aren't counted.
- Unlocks made offline are stored in `save/nwcompat.json` first. Before 0.1.8 they were only re-sent by the launcher or the next unlock; now also as soon as the presence session signs in.
- Another device playing: `PlayingSessionStateCallback.isPlayingBlocked` → take our report back and wait, never kick.
- Log: `adb logcat -s ASAT-steam`. "Steam shows us playing app=" is Steam's own answer about this account (PersonaStatesCallback).
- Device-tested by Claude (0.1.9, title screen): Steam answers app=1677310; an achievement sync while in-game left the session up; sleep → "stopped" sent within about 1 s; unlock → in-game again within seconds; Wi-Fi off 60 s → in-game again 16 s after Wi-Fi came back. Remote wake needs the player (lock screen).
- Real offline unlock confirmed (2026-12-15): `act2` earned with Wi-Fi off, on Steam the second the session signed in again (Steam dates it at that moment).
- Hours going up on Steam: confirmed by the player (queue pass, 2026-12-18).
- Not tested: another device playing, the switch on screen. Battery: no measurable cost (2026-12-18, see "Later").

### Steam TCP logons refused (0.1.11, 2026-12-18)
- Player: no Steam sync for a few days, here and in Omori Dual Space. Launcher showed "Steam was busy (ServiceUnavailable), trying another server…" on every try; last good cloud sync 2026-12-15 23:55. Network fine (pings to Steam OK).
- Other Steam clients reported the same from 2026-12-16 (SteamKit2 over TCP: logon refused with ServiceUnavailable within a second; no fix published).
- Fix: `steamConfig()` in SteamAccount.kt = `ProtocolTypes.WEB_SOCKET` only, used by SteamAccount and SteamPresence (JavaSteam 1.5.0's default included TCP). Device: launcher synced right after install ("Saves synced with Steam Cloud · 12:32"). Omori Dual Space 0.5.57 got the same change, its SAVES & STEAM signed in again.
- If WebSocket ever breaks too: JavaSteam 1.6.0+ uses GetCMListForConnect and newer protocol versions.

### Zoomed-in picture (FIXED 0.1.14, 2026-12-18; 0.1.12 diary)
- Player saw the whole top screen zoomed in once, couldn't zoom out; a restart fixed it. Side bars probably zoomed too (player not sure). Not during a story scene, R2 off. Not reproduced.
- Ruled out: Android magnification (off: accessibility_display_magnification_enabled=0, no shortcut, scale 1.0 on both displays); touch (CDP synthetic pinch ×2 and double-tap on the title: visualViewport.scale stayed 1, Graphics._realScale 0.7516).
- Normal values: page 833×469, zoom 1.000, dpr 2.306, picture scale 0.7516, canvas 110,0 613×469; WebView 1920×1080.
- **Cause (found 0.1.13 test, reproduced on purpose):** PIXI's AccessibilityManager puts a hidden
  "enable accessibility" button in the page. The d-pad can move focus onto it; PIXI then adds a
  div the size of the game's own picture (816×624; 1120×630 with the widescreen mod) that only a
  mouse move removes. The page grows past the screen (833×469 → 980×552), and the next resize
  makes MV's scale bigger (0.744 → 0.875 seen): zoomed in until a restart. Seen in the diary as
  "page 980x552" with the canvas unchanged.
- **Fix 0.1.14:** asat.js 1f destroys the renderer's accessibility plugin; html/body overflow
  hidden; side bars measure clientWidth, not innerWidth. Checked: no hook button, Tab + d-pad keep
  the page at 833×469.
- 0.1.12: ViewLog.kt + patch "asat-view-log": a line on every change of page size, page zoom, dpr, picture scale or canvas rect (2 s check + resize events), plus WebView size changes and configuration changes. Last 400 lines, survives restarts: `adb shell run-as com.aynstars.companion cat files/view-log.txt`.

### Steam "what you're doing" (rich presence): not possible (2026-12-18)
- Player asked for the friends-list second line. Steam only shows rich presence through `steam_display` tokens from a localization file the developer uploads in Steamworks; free text is never shown.
- ISAT (1677310) has none: `ICommunityService/GetAppRichPresenceLocalization/v1/?appid=1677310&language=english` → `{"response":{"appid":1677310}}` (CS2, 730, returns its token lists). OMORI (1150690) has none either.

## 5. Sources
- nwcompat (MIT): <https://github.com/fifomori/nwcompat>, fifomori/android (MIT).
- Omori Dual Space: `../Omori-DS/PLAN.md` (architecture, device notes, test recipes).
- Idea notes: `../Ideas/In-Stars-and-Time.md`.
