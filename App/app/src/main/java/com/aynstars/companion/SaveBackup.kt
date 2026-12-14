package com.aynstars.companion

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Save backup / restore (comfort item). The game saves into its own `www/save` folder
 * (file1.rpgsave …, global.rpgsave, config.rpgsave, persistent.rpgsave, nwcompat.json); a
 * backup is a dated copy of that folder next to the game. Restore takes the newest backup,
 * keeps a safety copy of what it replaces, and is refused while the game is open.
 */
object SaveBackup {
    private const val ROOT = "/storage/emulated/0/InStarsAndTime/save-backups"
    private const val SAFETY_PREFIX = "before-restore_"
    private val stamp get() = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date())

    private fun saveDir(gameDir: String) = File(gameDir, "save")
    private fun files(dir: File) = dir.listFiles()?.filter { it.isFile } ?: emptyList()

    /** Dated backups, newest first (safety copies left out). */
    fun backups(): List<File> = File(ROOT).listFiles()
        ?.filter { it.isDirectory && !it.name.startsWith("before-") && files(it).isNotEmpty() }
        ?.sortedByDescending { it.name } ?: emptyList()

    /** Number of save slots in use right now. */
    fun slotCount(gameDir: String): Int = files(saveDir(gameDir)).count { Regex("""file\d+\.rpgsave""").matches(it.name) }

    /** Null when done, else a short reason. */
    fun backup(gameDir: String): String? {
        val src = files(saveDir(gameDir))
        if (src.isEmpty()) return "No saves yet."
        return copyAll(src, File(ROOT, stamp))
    }

    fun restoreNewest(gameDir: String): String? {
        if (GameActivity.resumable) return "Close the game first (quit from its menu)."
        val newest = backups().firstOrNull() ?: return "No backup found."
        val dir = saveDir(gameDir)
        val current = files(dir)
        if (current.isNotEmpty()) copyAll(current, File(ROOT, SAFETY_PREFIX + stamp))?.let { return "Safety copy failed: $it" }
        // Slots that aren't in the backup would otherwise survive the restore.
        current.filter { it.name.endsWith(".rpgsave") }.forEach { it.delete() }
        return copyAll(files(newest), dir)
    }

    /** A safety copy of [saveDir] (e.g. before Steam Cloud saves replace files). Null when done. */
    fun safetyCopy(saveDir: File, prefix: String): String? = copyAll(files(saveDir), File(ROOT, prefix + stamp))

    private fun copyAll(src: List<File>, to: File): String? = try {
        to.mkdirs()
        for (f in src) f.copyTo(File(to, f.name), overwrite = true)
        null
    } catch (e: Exception) {
        e.message ?: "Copy failed."
    }
}
