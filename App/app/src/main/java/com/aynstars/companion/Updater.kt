package com.aynstars.companion

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * In-app updater (port of Omori Dual Space's Updater.kt; player, 2026-12-23, repo public): the
 * launcher asks GitHub for the newest release of jvdwijk/ISAT-android; if it's newer than this
 * build, UPDATE downloads its APK, checks it is this app signed with this app's own key, and hands
 * it to Android's installer (the player confirms Android's own dialog). Only from the launcher,
 * so never over a running game.
 *
 * Release = a GitHub release tagged "v<versionName>" with one .apk asset (tools/release.sh),
 * signed with the key App/keystore.properties points at. Every build is signed with that key, so
 * a release installs over a build from the PC and the other way round.
 */
object Updater {
    private const val REPO = "jvdwijk/ISAT-android"
    private const val AGENT = "ISAT-android-updater"
    const val ACTION_STATUS = "com.aynstars.companion.UPDATE_STATUS"

    data class Release(val version: String, val apkUrl: String, val size: Long)

    sealed interface State {
        data object Idle : State
        data object UpToDate : State
        data class Available(val release: Release) : State
        data class Downloading(val release: Release, val percent: Int) : State
        data object Installing : State
        /** "Install unknown apps" is off for this app: Android's switch is opened, then UPDATE again. */
        data class NeedsPermission(val release: Release) : State
        data class Failed(val message: String, val release: Release?) : State
    }

    val state = MutableStateFlow<State>(State.Idle)
    private var checkedAt = 0L

    /**
     * Each time the launcher comes to the front, at most once a minute (GitHub's API can answer
     * from a cache for a minute; Omori found a check right after a release missed it). Quiet on
     * failure: no network = no update line. Never interrupts a download or install.
     */
    suspend fun check() {
        val now = System.currentTimeMillis()
        if (now - checkedAt < 60_000) return
        val s = state.value
        if (s is State.Downloading || s is State.Installing || s is State.NeedsPermission || s is State.Failed) return
        checkedAt = now
        val r = runCatching { latest() }.getOrNull() ?: return
        state.value = if (newer(r.version, BuildConfig.VERSION_NAME)) State.Available(r) else State.UpToDate
    }

    /** Debug builds only (adb: --es fakeUpdate 9.9.9): show the update line without a release. */
    fun fake(version: String) {
        checkedAt = System.currentTimeMillis()
        state.value = State.Available(Release(version, "https://invalid.example/fake.apk", 30_000_000))
    }

    private suspend fun latest(): Release? = withContext(Dispatchers.IO) {
        val c = (URL("https://api.github.com/repos/$REPO/releases/latest").openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 10_000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", AGENT)
        }
        try {
            if (c.responseCode != 200) return@withContext null // 404 = no release yet
            val j = JSONObject(c.inputStream.bufferedReader().readText())
            val assets = j.optJSONArray("assets") ?: return@withContext null
            val apk = (0 until assets.length()).map { assets.getJSONObject(it) }
                .firstOrNull { it.optString("name").endsWith(".apk", ignoreCase = true) } ?: return@withContext null
            Release(
                version = j.optString("tag_name").removePrefix("v").removePrefix("V"),
                apkUrl = apk.getString("browser_download_url"),
                size = apk.optLong("size"),
            )
        } finally {
            c.disconnect()
        }
    }

    /** "0.1.30" > "0.1.29", "0.2.0" > "0.1.99"; anything unparsable is never newer. */
    internal fun newer(a: String, b: String): Boolean {
        val x = a.split('.').map { it.toIntOrNull() ?: return false }
        val y = b.split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }
            if (d != 0) return d > 0
        }
        return false
    }

    /** UPDATE: permission → download → check → Android's installer. */
    suspend fun update(context: Context, r: Release) {
        val ctx = context.applicationContext
        last = r
        if (!ctx.packageManager.canRequestPackageInstalls()) {
            state.value = State.NeedsPermission(r)
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            return
        }
        try {
            val apk = download(ctx, r)
            check(ctx, apk)?.let { state.value = State.Failed(it, r); return }
            state.value = State.Installing
            install(ctx, apk)
        } catch (e: Exception) {
            state.value = State.Failed("The update couldn't be downloaded. Check the Wi-Fi and try again.", r)
        }
    }

    private suspend fun download(ctx: Context, r: Release): File = withContext(Dispatchers.IO) {
        val out = File(ctx.cacheDir, "update.apk")
        out.delete()
        state.value = State.Downloading(r, 0)
        // GitHub answers with a redirect to its file host (https → https, followed by itself).
        val c = (URL(r.apkUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            setRequestProperty("User-Agent", AGENT)
        }
        try {
            if (c.responseCode != 200) throw java.io.IOException("HTTP ${c.responseCode}")
            val total = c.contentLengthLong.takeIf { it > 0 } ?: r.size
            var done = 0L
            var shown = -1
            c.inputStream.use { input ->
                out.outputStream().use { o ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        o.write(buf, 0, n)
                        done += n
                        val pct = if (total > 0) (done * 100 / total).toInt() else 0
                        if (pct != shown) { shown = pct; state.value = State.Downloading(r, pct) }
                    }
                }
            }
            out
        } finally {
            c.disconnect()
        }
    }

    /** null = fine; else why not. Android refuses a different key too; this says so in plain words. */
    private fun check(ctx: Context, apk: File): String? {
        val pm = ctx.packageManager
        val flags = PackageManager.GET_SIGNING_CERTIFICATES
        val info = pm.getPackageArchiveInfo(apk.path, flags) ?: return "The downloaded update is damaged. Try again."
        if (info.packageName != ctx.packageName) return "The download isn't ISAT-android. Not installed."
        val mine = pm.getPackageInfo(ctx.packageName, flags)
        if (info.longVersionCode <= mine.longVersionCode) return "The download isn't newer than this version."
        val theirs = info.signingInfo?.apkContentsSigners?.map { sha256(it.toByteArray()) }?.toSet()
        val ours = mine.signingInfo?.apkContentsSigners?.map { sha256(it.toByteArray()) }?.toSet()
        if (theirs != null && ours != null && theirs != ours) {
            return "This update is signed with a different key than your copy, so Android can't install it over it."
        }
        return null
    }

    private fun sha256(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    private suspend fun install(ctx: Context, apk: File) = withContext(Dispatchers.IO) {
        val installer = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(ctx.packageName)
            setSize(apk.length())
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { s ->
            apk.inputStream().use { input ->
                s.openWrite("update.apk", 0, apk.length()).use { o ->
                    input.copyTo(o)
                    s.fsync(o)
                }
            }
            // Android answers on MainActivity (onNewIntent / onCreate → onStatus): first "needs the
            // player's OK" with its own dialog to show, then success (this app is replaced and
            // closes) or failure. Mutable: the installer fills in the extras.
            val pi = PendingIntent.getActivity(
                ctx, id,
                Intent(ctx, MainActivity::class.java).setAction(ACTION_STATUS).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
            s.commit(pi.intentSender)
        }
    }

    /** MainActivity hands the installer's answers here. */
    fun onStatus(context: Context, intent: Intent) {
        val release = last
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS -> state.value = State.UpToDate
            PackageInstaller.STATUS_FAILURE_ABORTED -> state.value = State.Failed("Update cancelled.", release)
            else -> state.value = State.Failed(
                "Android couldn't install the update" +
                    (intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)?.let { ": $it" } ?: "."),
                release,
            )
        }
    }

    /** The release being installed, so a cancel or failure can offer UPDATE again. */
    private var last: Release? = null
}
