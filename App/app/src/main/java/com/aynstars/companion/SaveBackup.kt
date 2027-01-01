package com.aynstars.companion

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Save backup / restore. The game saves into its own `www/save` folder (file1.rpgsave …,
 * global.rpgsave, config.rpgsave, filePersistent.rpgsave, nwcompat.json); a backup is a dated
 * copy of that folder next to the game. One is made by itself at every PLAY when the saves
 * changed ([auto], the newest [KEEP_AUTO] are kept); the player's own are never cleaned up.
 * A restore keeps a safety copy of what it replaces and is refused while the game is open.
 */
object SaveBackup {
    const val KEEP_AUTO = 10
    internal var testRoot: File? = null // unit tests use their own
    /** Each game's backups sit next to that game. */
    internal fun rootOf(game: Game) = testRoot ?: game.backups
    private const val PART = ".part"
    private const val FORMAT = "yyyy-MM-dd_HH-mm-ss"
    private val NAME = Regex("""(auto_|before-restore_|before-cloud_|from-steam_|cloud-before-upload_|)(\d{4}-\d\d-\d\d_\d\d-\d\d-\d\d)""")
    private val SLOT = Regex("""file\d+\.rpgsave""")

    enum class Kind(val prefix: String, val label: String) {
        AUTO("auto_", "Automatic"),
        MANUAL("", "Made by you"),
        BEFORE_RESTORE("before-restore_", "Before a restore"),
        BEFORE_CLOUD("before-cloud_", "Before a cloud sync"),
        FROM_STEAM("from-steam_", "Steam's saves, not chosen"),
        BEFORE_UPLOAD("cloud-before-upload_", "Steam's saves, before an upload"),
    }

    class Backup(val dir: File, val kind: Kind, val stamp: String, val slots: Int) {
        val time: Long get() = runCatching { SimpleDateFormat(FORMAT, Locale.US).parse(stamp)!!.time }.getOrDefault(0L)
    }

    /** Why the last automatic backup failed; null when it went fine. */
    @Volatile var autoError: String? = null
        private set

    private fun saveDir(gameDir: String) = File(gameDir, "save")
    private fun files(dir: File) = dir.listFiles()?.filter { it.isFile && !it.name.endsWith(".tmp") } ?: emptyList()
    private fun slots(dir: File) = files(dir).count { SLOT.matches(it.name) }

    /** Every backup, safety copies too, newest first. */
    fun all(game: Game = Game.current): List<Backup> = (rootOf(game).listFiles() ?: emptyArray()).mapNotNull { d ->
        val m = NAME.matchEntire(d.name) ?: return@mapNotNull null
        if (!d.isDirectory || files(d).isEmpty()) return@mapNotNull null
        Backup(d, Kind.values().first { it.prefix == m.groupValues[1] }, m.groupValues[2], slots(d))
    }.sortedByDescending { it.stamp }

    /** The newest real backup (not a safety copy). */
    fun newest(): Backup? = all().firstOrNull { it.kind == Kind.AUTO || it.kind == Kind.MANUAL }

    /** Number of save slots in use right now. */
    fun slotCount(gameDir: String): Int = slots(saveDir(gameDir))

    /** The player's own backup. Null when done, else a short reason. */
    fun backup(gameDir: String): String? {
        val src = files(saveDir(gameDir))
        if (src.isEmpty()) return "No saves yet."
        return snapshot(src, Kind.MANUAL.prefix)
    }

    /**
     * At PLAY, before the game opens. Nothing to do without save slots (an emptied folder must
     * not push good backups out) or when the newest backup already holds the same saves. A
     * failure never stops the game: BACKUPS shows it ([autoError]).
     */
    fun auto(gameDir: String) {
        autoError = try {
            val src = files(saveDir(gameDir))
            if (src.none { SLOT.matches(it.name) } || newest()?.let { same(src, files(it.dir)) } == true) null
            else snapshot(src, Kind.AUTO.prefix).also { if (it == null) prune() }
        } catch (e: Exception) {
            e.message ?: "Copy failed."
        }
    }

    /** Null when done, else a short reason. */
    fun restore(gameDir: String, from: Backup): String? {
        if (GameActivity.resumable) return "Close the game first (quit from its menu)."
        val src = files(from.dir)
        if (src.isEmpty()) return "That backup is gone."
        val dir = saveDir(gameDir)
        val current = files(dir)
        if (current.isNotEmpty()) snapshot(current, Kind.BEFORE_RESTORE.prefix)?.let { return "Safety copy failed: $it" }
        copyAll(src, dir)?.let { return "Restore failed: $it" }
        // Slots that aren't in the backup would otherwise survive the restore.
        val names = src.map { it.name }.toSet()
        current.filter { it.name.endsWith(".rpgsave") && it.name !in names }.forEach { it.delete() }
        return null
    }

    /**
     * A safety copy of [saveDir] (before Steam Cloud saves replace files). Null when done. Always
     * [game]'s: a sync can still run while the launcher already shows the other game.
     */
    fun safetyCopy(saveDir: File, prefix: String, game: Game): String? = snapshot(files(saveDir), prefix, game)

    /** Keeps Steam's saves ([saves]: name → content) as a backup, before an upload replaces them. Null when done. */
    fun keepSteams(saves: Map<String, ByteArray>, game: Game, kind: Kind = Kind.FROM_STEAM): String? {
        val tmp = File(rootOf(game), "steam-saves$PART")
        return try {
            tmp.deleteRecursively()
            tmp.mkdirs()
            for ((name, data) in saves) File(tmp, name).writeBytes(data)
            snapshot(files(tmp), kind.prefix, game).also { if (it == null && kind == Kind.BEFORE_UPLOAD) prune(kind, game) }
        } catch (e: Exception) {
            e.message ?: "Copy failed."
        } finally {
            tmp.deleteRecursively()
        }
    }

    /** Only the saves count: nwcompat.json changes by itself. */
    private fun same(a: List<File>, b: List<File>): Boolean {
        fun saves(l: List<File>) = l.filter { it.name.endsWith(".rpgsave") }.associateBy { it.name }
        val x = saves(a)
        val y = saves(b)
        return x.keys == y.keys && x.all { (n, f) -> f.readBytes().contentEquals(y.getValue(n).readBytes()) }
    }

    /** Only the kinds the app makes at every play or upload, by their exact name. */
    private fun prune(kind: Kind = Kind.AUTO, game: Game = Game.current) = all(game).filter { it.kind == kind }.drop(KEEP_AUTO).forEach { it.dir.deleteRecursively() }

    /** Copies under a temporary name first, so a half-made backup never shows up as one. */
    private fun snapshot(src: List<File>, prefix: String, game: Game = Game.current): String? {
        val root = rootOf(game)
        var t = System.currentTimeMillis()
        fun target() = File(root, prefix + SimpleDateFormat(FORMAT, Locale.US).format(Date(t)))
        while (target().exists()) t += 1000
        val to = target()
        val part = File(root, to.name + PART)
        part.deleteRecursively()
        val error = copyAll(src, part) ?: if (part.renameTo(to)) null else "Couldn't write ${to.name}."
        if (error != null) part.deleteRecursively()
        return error
    }

    private fun copyAll(src: List<File>, to: File): String? = try {
        to.mkdirs()
        for (f in src) f.copyTo(File(to, f.name), overwrite = true)
        null
    } catch (e: Exception) {
        e.message ?: "Copy failed."
    }
}
