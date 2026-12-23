# Changelog

Each release on GitHub uses its section here as its notes (`tools/release.sh`). Write new
changes under `## Unreleased`; rename it to `## [<version>] - <date>` when releasing.

## Unreleased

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
