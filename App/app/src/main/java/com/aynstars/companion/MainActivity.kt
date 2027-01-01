package com.aynstars.companion

import android.app.ActivityOptions
import android.content.Intent
import android.hardware.display.DisplayManager
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.width
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The launcher: setup when something's missing, else the ready screen; PLAY starts the game on display 0. */
class MainActivity : ComponentActivity() {
    /** What the bottom screen says while the launcher is open. */
    private val hint = MutableStateFlow("")
    private val shownGame = MutableStateFlow(Game.ISAT)
    private var bottom: LauncherPresentation? = null
    private var leaving = false

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == Updater.ACTION_STATUS) Updater.onStatus(this, intent)
        if (BuildConfig.DEBUG) debugDownload(this, intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // First of all: nothing below may reach Steam in an offline test.
        if (BuildConfig.DEBUG && intent.getBooleanExtra("steamOffline", false)) {
            SteamAccount.debugOffline = true
            android.util.Log.i("ASAT-steam", "offline test: on")
        }
        // The installer's answer while its own dialog was on top: a fresh copy of this activity
        // got it. Pass it on and close, so the launcher underneath (same Updater.state) shows it.
        if (intent.action == Updater.ACTION_STATUS) {
            Updater.onStatus(this, intent)
            finish()
            return
        }
        if (BuildConfig.DEBUG) intent.getStringExtra("fakeUpdate")?.let { Updater.fake(it) }
        // The "which saves" question with made-up numbers, for a look at the screen (use with steamOffline).
        if (BuildConfig.DEBUG && intent.getBooleanExtra("fakeClash", false)) { SteamAccount.init(this); SteamAccount.debugClash() }
        // Debug-only download tests over adb into a test folder (--es dlTest <folder>, see debugDownload).
        if (BuildConfig.DEBUG) debugDownload(this, intent)
        // Opened from the launcher while the game is suspended: straight back into it.
        if (GameActivity.resumable) {
            launchGame()
            return
        }
        val prefs = Prefs(this)
        shownGame.value = prefs.game
        prefs.gameDir?.let { GameAssets.init(it) }
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides Ink) {
                    val game by shownGame.collectAsState()
                    // Another game = the whole launcher anew, on that game's files.
                    androidx.compose.runtime.key(game) { SetupScreen(
                        game = game,
                        onGame = { if (!leaving) { prefs.game = it; shownGame.value = it } },
                        onGrantStorage = {
                            startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
                        },
                        onPlay = ::play,
                        setHint = { hint.value = it },
                    ) }
                }
            }
        }
    }

    // L2/R2 switch the settings pages (LauncherTabs); everything else as usual.
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean =
        LauncherTabs.onKey(event) || super.dispatchKeyEvent(event)

    override fun dispatchGenericMotionEvent(event: android.view.MotionEvent): Boolean {
        LauncherTabs.onMotion(event)
        return super.dispatchGenericMotionEvent(event)
    }

    override fun onStart() {
        super.onStart()
        if (leaving || bottom != null) return
        val dm = getSystemService(DisplayManager::class.java)
        val mine = display?.displayId
        val target = dm.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION).firstOrNull { it.displayId != mine } ?: return
        bottom = runCatching { LauncherPresentation(this, target, hint, shownGame).also { it.show() } }.getOrNull()
    }

    override fun onStop() {
        bottom?.dismiss()
        bottom = null
        super.onStop()
    }

    /** PLAY: the saves are backed up first, before the game can write to them. */
    private fun play() {
        if (leaving) return
        leaving = true
        val dir = Prefs(this).gameDir
        lifecycleScope.launch {
            if (dir != null) withContext(Dispatchers.IO) { SaveBackup.auto(dir) }
            launchGame()
        }
    }

    private fun launchGame() {
        leaving = true
        // The Thor's top screen is display 0; the companion goes to the other one.
        val options = ActivityOptions.makeBasic().setLaunchDisplayId(0)
        startActivity(Intent(this, GameActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), options.toBundle())
        finish()
    }
}

/**
 * Debug-only download tests over adb, never on the player's own folder:
 * `am start --activity-single-top -n com.aynstars.companion/.MainActivity --es dlTest <folder>`,
 * `--ez dlPause true`, `--ez dlLatest true` (anonymous update check), `--el dlFreeBytes <n>`,
 * `--ez dlNoLicenses true`, `--es dlGame prologue` (default: In Stars and Time). Logs tag ASAT-download every 5 s. The same extras also work without
 * opening any screen (another app stays in front), as root:
 * `su -c am start-foreground-service -a com.aynstars.companion.DEBUG_DOWNLOAD --es dlTest <folder> -n com.aynstars.companion/.DownloadService`.
 */
internal fun debugDownload(ctx: android.content.Context, i: Intent) {
    GameDownload.init(ctx)
    SteamAccount.init(ctx)
    if (i.hasExtra("dlNoLicenses")) GameDownload.debugNoLicenses = i.getBooleanExtra("dlNoLicenses", false)
    if (i.hasExtra("dlFreeBytes")) GameDownload.debugFreeBytes = i.getLongExtra("dlFreeBytes", -1L)
    if (i.getBooleanExtra("dlPause", false)) { GameDownload.active.pause(); return }
    val gd = GameDownload.of(Game.byId(i.getStringExtra("dlGame")))
    if (i.getBooleanExtra("steamTest", false)) {
        val dir = Prefs(ctx).gameDir ?: return
        SteamAccount.debugSessionCheck(dir)
        Thread({
            Thread.sleep(1000)
            while (SteamAccount.state.value.running) Thread.sleep(500)
            val s = SteamAccount.state.value
            android.util.Log.i("ASAT-download", "steamTest: cloudOn=${s.cloudOn} note=${s.note} cloudNote=${s.cloudNote} error=${s.error} cloudError=${s.cloudError} onSteam=${s.onSteam.size}")
        }, "steam-test").apply { isDaemon = true }.start()
        return
    }
    if (i.getBooleanExtra("dlLatest", false)) {
        Thread({
            gd.checkLatest(everyMs = 0L)
            val s = gd.state.value
            android.util.Log.i("ASAT-download", "latest: gid ${s.latestGid}, ${s.installBytes} B on disk, ${s.downloadBytes} B download")
        }, "dl-latest").apply { isDaemon = true }.start()
        return
    }
    val path = i.getStringExtra("dlTest") ?: return
    if (Game.values().any { java.io.File(path).canonicalPath == it.dir.canonicalPath }) {
        android.util.Log.w("ASAT-download", "dlTest is for test folders only, not $path")
        return
    }
    val dir = java.io.File(path)
    gd.scan(dir)
    val err = gd.start(dir)
    android.util.Log.i("ASAT-download", "debug start in $path: ${err ?: "started"}")
    Thread({
        while (true) {
            val st = gd.state.value
            android.util.Log.i("ASAT-download", "state ${st.phase} ${"%.1f".format(st.percent)}% ${st.speed / 1_048_576} MB/s ${st.message ?: ""}")
            if (!st.running) break
            Thread.sleep(5000)
        }
    }, "dl-debug-log").apply { isDaemon = true }.start()
}

private enum class Page { READY, STEAM, MODS }

private enum class GameNativeCheck { NOT_ASKED, CHECKING, NO_ROOT, NOT_FOUND, FOUND }

/**
 * Checks everything by itself and offers one action per missing piece:
 *  1. Storage access (a system switch, no root).
 *  2. The game's www: found in shared storage; if not, download from Steam, or LOOK IN
 *     GAMENATIVE → "Copy from GameNative", or copy it from a PC.
 * Tabs at the top pick the game (GameTabs); a game that isn't there shows its own step 2.
 * Root is only asked for when the player taps LOOK IN GAMENATIVE, never by itself.
 * Once both are fine: the ready screen (Launcher.kt).
 */
@Composable
private fun SetupScreen(game: Game, onGame: (Game) -> Unit, onGrantStorage: () -> Unit, onPlay: () -> Unit, setHint: (String) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember { Prefs(context) }
    val scope = rememberCoroutineScope()
    remember { SteamAccount.init(context) }

    var storageOk by remember { mutableStateOf(Environment.isExternalStorageManager()) }
    var gameDir by remember { mutableStateOf(prefs.dirOf(game) ?: game.copyTarget) }
    var refresh by remember { mutableIntStateOf(0) }
    var searching by remember { mutableStateOf(false) }
    // GameNative needs root; asked only when the player taps LOOK IN GAMENATIVE, so a fresh
    // install doesn't pop up a root prompt by itself.
    var gameNative by remember { mutableStateOf(GameNativeCheck.NOT_ASKED) }
    var copyProgress by remember { mutableStateOf<Float?>(null) }
    var copyError by remember { mutableStateOf<String?>(null) }
    var page by remember { mutableStateOf(Page.READY) }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            storageOk = Environment.isExternalStorageManager()
            refresh++
        }
    }

    val dirOk = remember(gameDir, storageOk, refresh) { storageOk && GameSetup.isGameDir(gameDir, game) }
    LaunchedEffect(dirOk, gameDir) { if (dirOk) prefs.gameDir = gameDir }

    // The Steam download (GameDownload): into Internal storage/<Game.folder>, so www/ lands
    // where the app looks first and saves (www/save) survive an uninstall.
    val gd = remember { GameDownload.init(context); GameDownload.of(game).also { it.scan() } }
    val dl by gd.state.collectAsState()
    val downloadFocus = remember { FocusRequester() }
    // Downloaded and checked: play from it.
    LaunchedEffect(dl.phase) {
        if (dl.phase == GameDownload.Phase.Installed && dl.dir == gd.downloadDir.path && !dirOk) {
            gameDir = game.copyTarget
            prefs.gameDir = gameDir
            refresh++
        }
    }

    LaunchedEffect(storageOk, dirOk, refresh) {
        if (!storageOk || dirOk) return@LaunchedEffect
        searching = true
        val found = withContext(Dispatchers.IO) { GameSetup.findGameDir(game) }
        searching = false
        if (found != null) {
            gameDir = found
            prefs.gameDir = found
        }
    }

    // Each visit once the game is there: saves both ways with Steam Cloud (also sends
    // achievements), or achievements only. PLAY waits for a running save sync. The prologue has
    // neither on Steam.
    LaunchedEffect(dirOk, gameDir) {
        if (!dirOk || !game.steamExtras) return@LaunchedEffect
        val local = withContext(Dispatchers.IO) { AchievementList.localAchievements(gameDir) }
        val st = SteamAccount.state.value
        if (SteamAccount.signedIn && st.cloudOn) SteamAccount.syncSaves(gameDir, full = true)
        else if (SteamAccount.signedIn && local.any { it !in st.onSteam }) SteamAccount.sync(local)
    }

    val steam by SteamAccount.state.collectAsState()
    val clash = steam.clash?.takeIf { dirOk && game.steamExtras && !steam.clashLater }
    val unfinished = dl.unfinished && isDownloadDir(gameDir)
    LaunchedEffect(dirOk, page, unfinished, clash != null) {
        setHint(
            when {
                !dirOk -> "Finish setup on the top screen"
                clash != null -> "Choose your saves on the top screen"
                page == Page.STEAM || page == Page.MODS -> ""
                unfinished -> "Finish the game download on the top screen"
                else -> "Press Ⓐ to play"
            },
        )
    }

    // Both games have the same font: a missing one borrows it from the other.
    val font = remember(dirOk, gameDir, storageOk) {
        val from = if (dirOk) gameDir else Game.values().firstNotNullOfOrNull { g -> prefs.dirOf(g)?.takeIf { GameSetup.isGameDir(it, g) } }
        from?.let { GameAssets.init(it); GameAssets.font }
    }
    // Not while files are being copied: this screen follows that copy.
    val tabs: @Composable () -> Unit = { GameTabs(game, enabled = copyProgress == null, onGame) }
    ProvideTextStyle(LocalTextStyle.current.copy(color = Ink, fontFamily = font ?: FontFamily.Monospace)) {
        when {
            clash != null -> ClashPage(gameDir, clash)
            dirOk && (page == Page.STEAM || page == Page.MODS) ->
                SettingsPage(gameDir, if (page == Page.MODS) SettingsTab.MODS else SettingsTab.STEAM, onBack = { page = Page.READY })
            dirOk -> ReadyScreen(game, gameDir, tabs, onPlay = onPlay, onSettings = { page = if (it == SettingsTab.MODS) Page.MODS else Page.STEAM })
            else -> SetupFrame(game, tabs) {
                if (!storageOk) {
                    Text("STEP 1 OF 2 · STORAGE ACCESS", fontSize = 16.sp, letterSpacing = 2.sp)
                    Text("The game's files live in shared storage; the app needs access to read them.", fontSize = 15.sp, color = Dim)
                    IsatButton("ALLOW ACCESS", onClick = onGrantStorage)
                } else {
                    Text("STEP 2 OF 2 · GAME FILES", fontSize = 16.sp, letterSpacing = 2.sp)
                    when {
                        searching -> Text("Looking for ${game.title}…", fontSize = 15.sp, color = Dim)
                        copyProgress != null -> {
                            Text("Copying from GameNative… ${((copyProgress ?: 0f) * 100).toInt()}%", fontSize = 15.sp)
                            LinearProgressIndicator(progress = { copyProgress ?: 0f }, modifier = Modifier.width(400.dp), color = Ink, trackColor = Faint)
                        }
                        else -> DownloadStep(downloadFocus)
                    }
                    // The other ways in, under the download (not while something is copying).
                    if (!searching && copyProgress == null && !dl.running) {
                        // PC text first, GameNative button last: focusing the button scrolls the
                        // whole card into view, so a d-pad player sees every option.
                        Text(
                            "Or copy the game's www folder from a PC (the Steam install: ${game.steamFolder}/www) to " +
                                "${game.copyTarget}, then come back here. Or, from GameNative:",
                            fontSize = 15.sp, color = Dim,
                        )
                        when (gameNative) {
                            GameNativeCheck.NOT_ASKED -> IsatButton("LOOK IN GAMENATIVE (ROOT)", onClick = {
                                gameNative = GameNativeCheck.CHECKING
                                scope.launch {
                                    gameNative = withContext(Dispatchers.IO) {
                                        when {
                                            !GameSetup.hasRoot() -> GameNativeCheck.NO_ROOT
                                            GameSetup.gameNativeHasGame(game) -> GameNativeCheck.FOUND
                                            else -> GameNativeCheck.NOT_FOUND
                                        }
                                    }
                                }
                            })
                            GameNativeCheck.CHECKING -> Text("Asking for root to look in GameNative…", fontSize = 15.sp, color = Dim)
                            GameNativeCheck.NO_ROOT -> Text("No root access, so GameNative can't be read.", fontSize = 15.sp, color = Dim)
                            GameNativeCheck.NOT_FOUND -> Text("${game.title} isn't installed in GameNative.", fontSize = 15.sp, color = Dim)
                            GameNativeCheck.FOUND -> {
                            Text("Found ${game.title} in GameNative. Copy its game files (about ${game.copyMb} MB) to ${game.copyTarget}?", fontSize = 15.sp, color = Dim)
                            IsatButton("COPY FROM GAMENATIVE", onClick = {
                                copyError = null
                                copyProgress = 0f
                                scope.launch {
                                    val err = withContext(Dispatchers.IO) { GameSetup.copyFromGameNative(game) { p -> copyProgress = p } }
                                    copyProgress = null
                                    copyError = err
                                    if (err == null) { gameDir = game.copyTarget; refresh++ }
                                }
                            })
                            }
                        }
                    }
                    copyError?.let { Text(it, fontSize = 15.sp, color = Bad) }
                }
            }
        }
    }
}
