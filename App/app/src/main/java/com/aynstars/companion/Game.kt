package com.aynstars.companion

import java.io.File

/**
 * The games this app plays: In Stars and Time and its prologue. Both are RPG Maker MV games run by
 * the same WebView, patches and companion; this holds what differs. Each has its own folder, saves,
 * backups, mods and Steam download, so nothing of one ever lands in the other.
 */
enum class Game(
    /** Stored in the settings and given to the page's scripts (asat.game): never change it. */
    val id: String,
    val title: String,
    val appId: Int,
    /** The folder in shared storage that holds www/, mods/ and save-backups/. */
    val folder: String,
    /** The folder name of the Steam install (PC and GameNative). */
    val steamFolder: String,
    /** In the title of the game's index.html. */
    private val marker: String,
    /** The www folder's size, for the copy from GameNative. */
    val copyMb: Int,
    /** The whole depot on disk, until Steam's app info says. */
    val guessBytes: Long,
    /** Steam has achievements and Steam Cloud for it. The prologue has neither (checked 2026-12-31). */
    val steamExtras: Boolean,
) {
    ISAT("isat", "In Stars and Time", 1677310, "InStarsAndTime", "In Stars And Time",
        "in stars and time", 215, 400_000_000L, steamExtras = true),
    PROLOGUE("prologue", "START AGAIN: a prologue", 1691420, "StartAgain", "START AGAIN START AGAIN START AGAIN A PROLOGUE",
        "start again start again", 128, 470_000_000L, steamExtras = false);

    /** Holds www/: the Steam download goes here, and it's the first place the app looks. */
    val dir get() = File("$SHARED/$folder")
    /** Where a copy of the game goes. */
    val copyTarget get() = "$SHARED/$folder/www"
    /** Same folder seen from root (the storage below the shared-storage view). */
    val copyTargetRaw get() = "/data/media/0/$folder/www"
    /** GameNative's Steam install (seen on the player's Thor, 2026-12-06). */
    val gameNativeWww get() = "/data/data/app.gamenative/Steam/steamapps/common/$steamFolder/www"
    val backups get() = File(dir, "save-backups")
    /** Settings key of the game's folder; In Stars and Time keeps the one from before there were two. */
    val dirKey get() = if (this == ISAT) "gameDir" else "gameDir_$id"

    companion object {
        const val SHARED = "/storage/emulated/0"

        /** The launcher's tabs from left to right: the prologue comes first (player, 2027-01-01). */
        val tabs = listOf(PROLOGUE, ISAT)

        /** The game picked in the launcher. [Prefs] fills and stores it. */
        @Volatile var current: Game = ISAT
            internal set

        fun byId(id: String?): Game = values().firstOrNull { it.id == id } ?: ISAT

        /** Which game a www folder holds (its index.html title + data/System.json); null for neither. */
        fun at(path: String?): Game? {
            if (path == null) return null
            val index = File(path, "index.html")
            if (!index.isFile || !File(path, "data/System.json").isFile) return null
            val html = runCatching { index.readText() }.getOrNull() ?: return null
            return values().firstOrNull { html.contains(it.marker, ignoreCase = true) }
        }
    }
}
