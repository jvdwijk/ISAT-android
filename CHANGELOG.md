# Changelog

Each release on GitHub uses its section here as its notes (`tools/release.sh`). Write new
changes under `## Unreleased`; rename it to `## [<version>] - <date>` when releasing.

## Unreleased

- Cloud saves: before your saves go to Steam, the ones they replace there are kept in BACKUPS too
  (the newest 10).
- Signing in, downloading and syncing with Steam now use the same code as my other Thor apps.
  You stay signed in.

## [0.4.0] - 2027-01-01

- Cloud saves: when your saves changed both on this device and on Steam, the app now asks which to keep.
  Before, the newest won without asking. The saves you don't keep go to BACKUPS first.
- The app now also plays the prologue, START AGAIN START AGAIN START AGAIN: a prologue. Pick the game
  at the top of the start screen (L2/R2, a tap or a swipe). You need your own copy of each game.
- Each game has its own folder, saves, backups and Steam download, so they never mix.
- The prologue has no achievements or cloud saves on Steam: its saves stay on this device, with a
  backup when you press PLAY.
- The start screen opens on the game you picked last. The first time that is In Stars and Time.
- START opens the menu in the prologue too. The prologue's title leaves out its link to the store.
- The prologue explains its controls with the controller's buttons instead of keyboard keys.
- In the prologue's battles the companion lists the commands from top to bottom, the way the D-pad goes.
- The dialogue backlog keeps the line breaks of the game's messages.
- The party's portraits stay on the top screen while you pick a skill or an item in the prologue's battles.
- In the prologue's message about the party, each person gets their own box in the dialogue backlog.

## [0.3.1] - 2026-12-30

- The app now also works on handhelds with one screen. While you walk, SELECT or the handle at the
  right edge opens the companion as a panel over the game. It steps aside for dialogue, scenes and
  menus. In battle the companion sits beside the picture. Nothing changes with two screens.
- One screen: OPTIONS → Companion → Side Panel OFF plays without the companion, for example to give
  the 16:9 Widescreen mod the whole screen.
- Your saves are backed up by themselves when you press PLAY, if they changed since the last backup.
  The newest 10 automatic backups are kept; backups you make yourself are never removed.
- STEAM & SAVES → BACKUPS → RESTORE now shows every backup with its date, so you can pick which one
  to put back. The copies made before a restore or a cloud sync are in the list too.
- A backup that couldn't be finished no longer shows up as one.
- STEAM & SAVES → GAME FILES: the controller stays on the button after CHECK FILES, UPDATE or RESUME.
  Before, pressing A again left the page.
- The same for every other button that is greyed out for a moment, like SYNC NOW while Steam is busy,
  and after signing in or out.
- Fixed a crash in long sessions: pictures the game no longer showed stayed in memory too long, until
  a new song or picture didn't fit anymore.
- If the game does stop, the app now says so and offers to restart it, instead of closing.
- New: REPORT A PROBLEM, on the start screen and in the message when the game stops. It makes one
  text file with the app's log and opens Android's share menu; you pick where it goes. Your Steam
  login, account name and saves are not in it.
- Answers in a conversation no longer overlap when one of them takes two lines.
- Answers no longer appear over the portrait when its picture loads a moment later.
- The dialogue on the companion screen now reads from top to bottom, with the newest line at the
  bottom. The speaker's name stays in view when they talk for long. Scroll up to reread; back at the
  bottom it follows the conversation again.

## [0.2.8] - 2026-12-29

- A game download or update that stopped halfway shows RESUME instead of PLAY, also after
  restarting the app.
- Starting a game update cancels a PLAY that was still waiting for the save sync, so the game can't
  start while its files are being replaced.
- An update that fails right away (no Wi-Fi, for example) now says why under the UPDATE button.
- A failed check for a game update is tried again on the next visit instead of after 30 minutes.
- A game download that gets nothing from Steam for 3 minutes stops and says so, instead of showing
  "Downloading" forever. Trying again continues where it was.
- Losing the Wi-Fi while a download starts now says so in plain words.
- PAUSE and then RESUME right away can't run two downloads over the same files any more.
- The file check no longer fails when Steam goes back to an older version of the game.
- STEAM & SAVES shows your Steam nickname instead of your login name.

## [0.2.5] - 2026-12-27

**The game from Steam, inside the app**
- **Download**: setup now offers DOWNLOAD FROM STEAM. Sign in with the Steam app on your phone
  and the app downloads In Stars and Time to `Internal storage/InStarsAndTime`, checks every file
  and starts. No PC and no root needed. Pause and resume any time; it keeps going with the screen
  off. With Steam Cloud on, your saves come back by themselves. Copying from GameNative or from a
  PC still works.
- **Updates**: when Steam has a newer version of the game, the start screen shows UPDATE THE GAME
  FROM STEAM. A copy you made by hand can be checked once on STEAM & SAVES → GAME FILES → CHECK
  WITH STEAM: it repairs or updates the files in place, and from then on the app sees updates.
  Saves and mods are never touched.
- If a download hits an error, the screen says what went wrong (it used to stay at
  "Downloading… 0 %").
- **No surprise root prompt** on a fresh install: setup asks for root only when you tap LOOK IN
  GAMENATIVE.

**Battle**
- A foe with a very large picture showed as a black block on the top screen (only visible while
  it flashed as a target). The Thor's graphics take pictures up to 4096 pixels wide; the app now
  hands bigger ones over one frame at a time.
- Tapping a party portrait to pick an ally works again after choosing the move on the bottom
  screen.

**Behind the scenes**: 126 automated tests for the page scripts (run on GitHub on every push)
and 21 for the app side. The page patches are now 18 numbered files (`assets/asat-parts/`)
instead of one long `asat.js`.

## [0.2.0] - 2026-12-25

**Swipes**
- **Bottom screen**: swipe left / right to switch between MAP, PARTY and POCKET. The page
  follows your finger a little, the next tab slides in, and the ✦ glides to its name.
- **PARTY**: on someone's page, swipe left / right for the next / previous member, like ◂ ▸.
- **Profile**: a sideways swipe on the top screen works like L / R (left = next member).
- **Screen edges**: a swipe that starts at the far left or right edge of the bottom screen is
  a swipe, not Android's back gesture. Android allows this for the lower part of each edge;
  for the whole edge, run once over adb:
  `adb shell device_config put android system_gesture_exclusion_limit_dp 2000`

**Touch**
- A two-finger tap does nothing (it went back). A tap beside a menu goes back when you lift
  your finger, and a swipe never does.
- The **L / R badges** in menus like Profile can be tapped. The Achievements screen no longer
  shows them; a tap on its info box shows or hides a hidden achievement.
- **Battle**: tap a party portrait on the top screen to pick that ally (heals and the like).
- Touch is always on; its OPTIONS entry is gone, and so is the game's Fullscreen switch (the
  picture is always full screen).

**Controls**
- **Fast forward**: at x3 / x4 a press no longer counts twice (Start opened and closed the
  menu; A on a save also answered the overwrite question; a move also picked the first foe).
  Holding a button repeats after the same real time as at x1.
- **Profile**: L / R wrap around (L on the first member goes to the last, and back).
- **Lists with columns**: down goes to the last item when nothing sits directly below it
  (skills, items).

**POCKET**
- Easier-to-read descriptions.
- Items are used through a card per fighting member with an HP bar; what an item did shows
  inside that card, so nothing moves.
- Gear is listed by who wears it, then the spare gear.

**OPTIONS**: our category is now called "Companion".

## [0.1.35] - 2026-12-23

- **Steam sign-out**: SIGN OUT now also deletes the saved achievement list of that account, so
  nothing of it stays on the device. Achievements then shows the offline list until you sign in again.
- **App icon**: a gold star inside a time-loop arrow on navy, instead of the plain Android
  icon. It also works with Android's themed (single-color) icons.

## [0.1.34] - 2026-12-23

- **POCKET tab** on the bottom screen, next to MAP and PARTY: everything in your Pockets with
  the game's own categories and order, worn gear included. Tap an item for its description.
  Items the menu can use get a button per party member; items that start something in the
  game are used from the game's own Pockets.

## [0.1.31] - 2026-12-23

First release with the in-app updater: from now on the launcher shows "UPDATE TO V…" under
the version when a newer release is on GitHub. Pressing it downloads the update and opens
Android's install dialog.

Since 0.1.21:
- **Touch on the top screen** (OPTIONS → Thor → Touch, on by default): tap menus, the title,
  the save list, answers, options, gear and the Achievements screen. Tap once to point, again
  to pick; tap outside a menu to go back. In battle, tap a foe to target it.
- Volume bars in OPTIONS follow your finger; tapping a value's left or right half steps it.
- The save list scrolls with a swipe and never picks a save by accident.
- "▼ more" / "▲ more" at the edge of long lists on the bottom screen; tap it to scroll.
- Pinching the top screen no longer zooms the picture.
