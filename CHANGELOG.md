# Changelog

Each release on GitHub uses its section here as its notes (`tools/release.sh`). Write new
changes under `## Unreleased`; rename it to `## [<version>] - <date>` when releasing.

## Unreleased

- **Fast forward**: at x3 / x4 a press no longer counts twice (Start opened and closed the
  menu; A on a save also answered the overwrite question; a move also picked the first foe).
  Holding a button repeats after the same real time as at x1.
- **Touch**: a two-finger tap does nothing (it went back). Touch is always on; its OPTIONS
  entry is gone, and so is the game's Fullscreen switch (the picture is always full screen).
- **L / R badges** in menus like Profile can be tapped. The Achievements screen no longer
  shows them; a tap on its info box shows or hides a hidden achievement.
- **POCKET**: easier-to-read descriptions; items are used through a card per fighting member
  with an HP bar; gear is listed by who wears it, then the spare gear.
- **Bottom screen**: swipe left / right to switch between MAP, PARTY and POCKET. The page
  follows your finger a little, the next tab slides in, and the ✦ glides to its name.
- **Battle**: tap a party portrait on the top screen to pick that ally (heals and the like).
- **Profile**: L / R wrap around (L on the first member goes to the last, and back).
- **POCKET**: what an item did shows inside the member's card, so nothing moves.
- **OPTIONS**: our category is now called "Companion".
- **Touch**: a tap beside a menu goes back when you lift your finger, so a two-finger tap never does.
- **Bottom screen**: a swipe that starts at the far left or right edge is a tab swipe, not
  Android's back gesture.
- **Profile**: a sideways swipe on the top screen works like L / R (left = next member, right =
  previous). A swipe never counts as "tap beside the menu = back".
- **PARTY**: on a member's page, swipe left / right for the next / previous member, like ◂ ▸.
- **Menus**: pressing down in a list with columns goes to the last item when nothing sits
  directly below it (skills, items).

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
