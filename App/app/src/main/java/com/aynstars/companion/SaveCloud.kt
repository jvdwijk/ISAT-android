package com.aynstars.companion

import android.content.SharedPreferences
import android.util.Log
import `in`.dragonbra.javasteam.steam.steamclient.SteamClient
import thor.steam.CloudBackups
import thor.steam.CloudCall
import thor.steam.CloudException
import thor.steam.CloudProblem
import thor.steam.CloudRecord
import thor.steam.SteamCloudSaves
import thor.steam.SteamCopy
import java.io.File
import java.io.IOException

/**
 * Steam Cloud saves for In Stars and Time, both ways. The game uses Steam's Auto-Cloud (app info
 * "ufs"): root gameinstall, path www/save, pattern *, 50 files / 10 MB. So a PC's or GameNative's
 * Steam keeps the files of www/save as "%GameInstall%www/save/<name>", the same folder this app
 * plays from.
 *
 * The sync is the shared code in thor/steam (SteamCloudSaves); here are this game's rules and texts.
 *  - Changed on one side → that one goes to the other. Changed on both → a [Clash]: nothing moves
 *    until the player picks a side in the launcher (standard 5a, 2027-01-01). Only for the settings
 *    file ([SETTINGS]) the newer one wins without asking.
 *  - What gets replaced is backed up first ([SaveBackup]), on either side.
 *  - Nothing is ever deleted, and nothing is written here while the game is open.
 */
object SaveCloud {
    private const val TAG = "ASAT-steam"
    private const val FOLDER = "www/save"
    /** Our own file next to the saves (nwcompat's achievement store), not part of the game. */
    private const val OURS = "nwcompat.json"
    /** The game's options (volume and such): no progress in it, so never worth a question. */
    private const val SETTINGS = "config.rpgsave"
    private val SLOT = Regex("""file\d+\.rpgsave""")

    /**
     * Saves changed here and on Steam since the last sync. [key] holds both sides' checksums: a
     * pick only counts for the saves the player was shown.
     */
    data class Clash(val deviceTime: Long, val deviceSlots: Int, val steamTime: Long, val steamSlots: Int, val key: String)

    class Pick(val side: SteamCloudSaves.Side, val clash: Clash)
    class Result(val note: String?, val clash: Clash? = null)

    private fun saves(dir: File, prefs: SharedPreferences) = SteamCloudSaves(
        Game.ISAT.appId, // the only one with Steam Cloud
        "Ayn Stars And Time", dir, CloudRecord(prefs), Backups(dir),
        mayWrite = { !GameActivity.resumable },
        isSave = { it != OURS }, settings = { it == SETTINGS },
        folder = FOLDER, newFiles = "%GameInstall%$FOLDER/",
        log = { Log.i(TAG, it) },
    )

    /** In this app's own backup list. Always the whole folder: a restore removes slots that the backup doesn't have. */
    private class Backups(private val dir: File) : CloudBackups {
        override fun device(saves: List<File>) = done(SaveBackup.safetyCopy(dir, SaveBackup.Kind.BEFORE_CLOUD.prefix, Game.ISAT))

        override fun steam(saves: List<SteamCopy>, chosen: Boolean) {
            val theirs = saves.associate { it.name to it.data }
            if (chosen) return done(SaveBackup.keepSteams(theirs, Game.ISAT))
            // Only the files about to be replaced came along; the rest is filled in from here.
            val rest = dir.listFiles().orEmpty().filter { it.isFile && it.name != OURS && !it.name.endsWith(".tmp") && it.name !in theirs }
            done(SaveBackup.keepSteams(rest.associate { it.name to it.readBytes() } + theirs, Game.ISAT, SaveBackup.Kind.BEFORE_UPLOAD))
        }

        private fun done(error: String?) { if (error != null) throw IOException(error) }
    }

    /** True when a save here differs from the last sync (cheap, no network): worth an upload. */
    fun localChanged(saveDir: File, prefs: SharedPreferences): Boolean = saves(saveDir, prefs).changedHere()

    /** Runs one sync on a signed-in [client]; [pick] = the player's answer to a clash. Throws with a reason on failure. */
    fun run(client: SteamClient, saveDir: File, prefs: SharedPreferences, full: Boolean, pick: Pick? = null): Result =
        result(saves(saveDir, prefs).sync(client, full, shared(pick)))

    /** The same with one function for the Steam Cloud calls (unit tests put their own Steam behind it). */
    internal fun sync(call: CloudCall, saveDir: File, prefs: SharedPreferences, full: Boolean, pick: Pick? = null): Result =
        result(saves(saveDir, prefs).sync(call, full, shared(pick)))

    /** Only the key counts there: the sync makes the lists again. */
    private fun shared(pick: Pick?) = pick?.let {
        SteamCloudSaves.Pick(it.side, SteamCloudSaves.Clash(it.clash.deviceTime, emptyList(), it.clash.steamTime, emptyList(), it.clash.key))
    }

    private fun result(r: SteamCloudSaves.Result): Result {
        fun slots(names: List<String>) = names.count { SLOT.matches(it) }
        r.clash?.let { return Result(null, Clash(it.deviceTime, slots(it.deviceSaves), it.steamTime, slots(it.steamSaves), it.key)) }
        // "files", not "saves": the save folder also holds settings (config) and the game's own extra data.
        fun files(n: Int) = if (n == 1) "1 file" else "$n files"
        val parts = ArrayList<String>()
        if (r.downloaded.isNotEmpty()) parts += "got ${files(r.downloaded.size)} from Steam Cloud"
        if (r.uploaded.isNotEmpty()) parts += "sent ${files(r.uploaded.size)} to Steam Cloud"
        if (r.waiting.isNotEmpty()) parts += "${files(r.waiting.size)} newer on Steam (they come in on the setup screen, with the game closed)"
        if (r.missing.isNotEmpty()) parts += "${files(r.missing.size)} not ready on Steam yet (the next sync tries again)"
        return Result(if (parts.isEmpty()) "Save folder matches Steam Cloud (${files(r.onSteam)} there)."
        else parts.joinToString(", ").replaceFirstChar { it.uppercase() } + ".")
    }

    /** What went wrong, for the player. */
    internal fun text(e: CloudException): String {
        val why = e.cause?.message ?: e.message.orEmpty().substringAfter(", ")
        return "Steam Cloud: " + when (e.problem) {
            CloudProblem.REFUSED -> "refused $why."
            CloudProblem.DOWNLOAD_FAILED -> "a save didn't come in ($why). Nothing was changed."
            CloudProblem.BACKUP_FAILED -> "the backup failed ($why). Nothing was changed."
            CloudProblem.WRITE_FAILED -> "couldn't write a save here ($why). BACKUPS has the old ones."
            CloudProblem.UPLOAD_FAILED -> "$why files. The next sync sends the rest."
        }
    }
}
