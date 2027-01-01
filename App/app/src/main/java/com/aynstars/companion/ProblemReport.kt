package com.aynstars.companion

import android.app.Activity
import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.os.Build
import android.webkit.WebView
import android.widget.Toast
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * REPORT A PROBLEM (launcher, and the "The game stopped" message): one text file with what's
 * needed to look into a problem, handed to Android's share menu. Nothing leaves the device until
 * the player picks an app there. Never in it: the Steam login, account name, nickname and Steam ID
 * ([clean] runs over the whole text), or the saves themselves (only their sizes and dates).
 */
object ProblemReport {
    private const val LOG_LINES = 2000

    /** Makes the report and opens the share menu; says so when it couldn't. */
    suspend fun share(activity: Activity) {
        try {
            val file = withContext(Dispatchers.IO) { write(activity) }
            val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.report", file)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "ISAT-android problem report, v${BuildConfig.VERSION_NAME}")
                clipData = ClipData.newRawUri(null, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            activity.startActivity(Intent.createChooser(send, "Send the problem report"))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Toast.makeText(activity, "The report couldn't be made: ${e.message ?: e.javaClass.simpleName}", Toast.LENGTH_LONG).show()
        }
    }

    private fun write(ctx: Context): File {
        val dir = File(ctx.cacheDir, "reports").apply { mkdirs() }
        // The last two stay: an app may still be sending one.
        dir.listFiles().orEmpty().sortedByDescending { it.lastModified() }.drop(2).forEach { it.delete() }
        SteamAccount.init(ctx)
        val steam = SteamAccount.state.value
        val name = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        return File(dir, "isat-report-$name.txt").apply { writeText(clean(text(ctx), listOf(steam.account, steam.nickname))) }
    }

    /**
     * Takes out who the player is on Steam: the given [names], sign-in tokens and links, Steam IDs
     * and e-mail addresses. A name of 1 or 2 letters only as a whole word, or it would eat the log.
     */
    fun clean(text: String, names: List<String?>): String {
        // First the patterns: a name inside an address or token would break them up.
        var out = text
            .replace(Regex("""eyJ[\w-]+(\.[\w-]*)*"""), "[token]")
            .replace(Regex("""s\.team/q/\S+"""), "[sign-in link]")
            .replace(Regex("""[\w.+-]+@[\w-]+(\.[\w-]+)+"""), "[e-mail]")
            .replace(Regex("""(?<!\d)7656119\d{10}(?!\d)"""), "[Steam ID]")
            .replace(Regex("""\[?U:1:\d+]?"""), "[Steam ID]")
            .replace(Regex("""STEAM_\d:\d:\d+"""), "[Steam ID]")
        names.mapNotNull { it?.trim()?.ifEmpty { null } }.distinct().sortedByDescending { it.length }.forEach { n ->
            val word = Regex.escape(n)
            val find = if (n.length > 2) word else "(?<![\\p{L}\\p{N}_])$word(?![\\p{L}\\p{N}_])"
            out = Regex(find, RegexOption.IGNORE_CASE).replace(out, "[name]")
        }
        return out
    }

    private fun text(ctx: Context) = buildString {
        /** One part of the report; a part that fails must not cost the rest. */
        fun part(title: String, body: () -> String) {
            append("== $title ==\n")
            append(runCatching(body).getOrElse { "could not be read: $it" }.trim().ifEmpty { "nothing" })
            append("\n\n")
        }
        val gameDir = Prefs(ctx).gameDir
        append("ISAT-android problem report\n")
        append("Without your Steam login, account name and saves.\n\n")
        part("App and device") { about(ctx, gameDir) }
        part("Steam") {
            val s = SteamAccount.state.value
            val d = GameDownload.current.state.value
            "signed in: ${s.account != null}, cloud saves: ${s.cloudOn}, last sync: ${if (s.cloudAt > 0) time(s.cloudAt) else "never"}\n" +
                "last answers: ${listOfNotNull(s.note, s.error, s.cloudNote, s.cloudError).joinToString(" | ").ifEmpty { "-" }}\n" +
                "game files: ${d.phase ?: "-"}, unfinished: ${d.unfinished}, installed ${d.installedGid}, latest ${d.latestGid}, ${d.message ?: "no message"}"
        }
        part("Save files (names, sizes and dates only)") {
            if (gameDir == null) "no game folder"
            else File(gameDir, "save").listFiles().orEmpty().filter { it.isFile }.sortedBy { it.name }
                .joinToString("\n") { "${it.name}  ${it.length()} B  ${time(it.lastModified())}" }
        }
        part("Earlier stops of the app") { exits(ctx) }
        part("Diary (view-log.txt)") { File(ctx.filesDir, "view-log.txt").takeIf { it.isFile }?.readText() ?: "" }
        part("Log of this app") { log() }
    }

    private fun about(ctx: Context, gameDir: String?): String {
        val am = ctx.getSystemService(ActivityManager::class.java)
        val mem = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        val screens = ctx.getSystemService(DisplayManager::class.java).displays
            .joinToString { "${it.displayId}: ${it.mode.physicalWidth}x${it.mode.physicalHeight}" }
        val web = WebView.getCurrentWebViewPackage()
        val mods = gameDir?.let { dir -> Mods.list(ctx, dir).joinToString { it.name + if (it.on) " (on)" else " (off)" } }
        fun mb(b: Long) = "${b / 1_048_576} MB"
        return listOf(
            "made: ${time(System.currentTimeMillis())}",
            "app: v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}, ${BuildConfig.BUILD_TYPE})",
            "device: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (${Build.DISPLAY})",
            "WebView: ${web?.packageName} ${web?.versionName}",
            "screens: $screens",
            "memory: ${mb(mem.availMem)} free of ${mb(mem.totalMem)}, low: ${mem.lowMemory}",
            "storage: ${gameDir?.let { mb(File(it).usableSpace) } ?: "?"} free",
            "game: ${Prefs(ctx).game.id}",
            "game folder: ${gameDir ?: "not set"}, complete: ${gameDir != null && GameSetup.isGameDir(gameDir)}",
            "mods: ${mods.orEmpty().ifEmpty { "none" }}",
        ).joinToString("\n")
    }

    /** Why Android says the app's last processes ended. */
    private fun exits(ctx: Context) = ctx.getSystemService(ActivityManager::class.java)
        .getHistoricalProcessExitReasons(null, 0, 10)
        .joinToString("\n") { "${time(it.timestamp)}  ${reason(it.reason)} (status ${it.status}), ${it.pss / 1024} MB, ${it.description ?: "-"}" }

    private fun reason(r: Int) = when (r) {
        ApplicationExitInfo.REASON_ANR -> "not responding"
        ApplicationExitInfo.REASON_CRASH -> "crash"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "native crash"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "low memory"
        ApplicationExitInfo.REASON_EXIT_SELF -> "closed itself"
        ApplicationExitInfo.REASON_SIGNALED -> "killed by a signal"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "closed by the player or an install"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "used too much"
        else -> "reason $r"
    }

    /** Android only gives an app its own lines, so no permission is needed. */
    private fun log(): String {
        val p = ProcessBuilder("logcat", "-d", "-v", "threadtime", "-b", "main,crash", "-t", "$LOG_LINES").redirectErrorStream(true).start()
        return p.inputStream.bufferedReader().use { it.readText() }
    }

    private fun time(t: Long) = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(t))
}
