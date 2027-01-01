package com.aynstars.companion

import android.app.Presentation
import android.os.Bundle
import android.view.Display
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import thor.steam.SteamCloudSaves

/*
 * The launcher (player's pick, 2026-12-12): in the game's look, one big PLAY that the
 * controller's A starts, one line about the saves, and the settings pages STEAM & SAVES and MODS.
 */

/**
 * A button in the game's style: black with a thin white frame. Focused (controller) it turns
 * white, like the game's own cursor. A on the controller presses it too.
 *
 * Greyed out, it keeps the focus it has (grey frame, A does nothing) until the player moves away:
 * losing it would send the next A to another button, like BACK. A page's own first button
 * ([focus]) can also take the focus while greyed out.
 */
@Composable
fun IsatButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    big: Boolean = false,
    focus: FocusRequester? = null,
) {
    var focused by remember { mutableStateOf(false) }
    val click by androidx.compose.runtime.rememberUpdatedState(onClick)
    val fg =when { !enabled -> Dim; focused -> Night; else -> Ink }
    var m = modifier
    if (focus != null) m = m.focusRequester(focus)
    // Not clickable(): its focus only exists outside touch mode, so on a fresh screen A had
    // nothing to press. focusable() always takes focus; taps and confirm keys are ours.
    m = m
        .onFocusChanged { focused = it.isFocused }
        .onPreviewKeyEvent { e ->
            val k = e.nativeKeyEvent.keyCode
            if (k == KeyEvent.KEYCODE_BUTTON_A || k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER) {
                if (enabled && e.type == KeyEventType.KeyUp) onClick()
                true
            } else false
        }
        .focusable(enabled || focused || focus != null)
        .pointerInput(enabled) { if (enabled) detectTapGestures { click() } }
        .border(if (focused) 3.dp else if (big) 2.dp else 1.dp, if (enabled) Ink else if (focused) Dim else Faint)
        .background(if (focused && enabled) Ink else Night)
        .padding(horizontal = if (big) 28.dp else 16.dp, vertical = if (big) 16.dp else 10.dp)
    Box(m, contentAlignment = Alignment.Center) {
        Text(text, color = fg, fontSize = if (big) 26.sp else 15.sp, letterSpacing = if (big) 6.sp else 1.sp, textAlign = TextAlign.Center)
    }
}

/** The one line under PLAY: where the saves stand. */
private fun saveStatus(game: Game, s: SteamAccount.State): Pair<String, Color> = when {
    !game.steamExtras -> "Saves stay on this device · backed up when you press PLAY" to Dim
    s.account == null -> "Saves stay on this device · Steam not connected" to Dim
    s.running -> (s.step.ifEmpty { "Syncing with Steam…" }) to Dim
    s.cloudError != null || s.error != null -> "Steam sync had a problem: see Saves & Steam" to Bad
    s.clash != null -> "Your saves differ from Steam's · choose on STEAM & SAVES" to Ink
    !s.cloudOn -> "Cloud saves off · saves stay on this device" to Dim
    s.cloudAt > 0 -> "Saves synced with Steam Cloud · ${whenText(s.cloudAt)}" to Good
    else -> "Saves not synced with Steam yet" to Dim
}

private fun whenText(t: Long): String {
    val then = Calendar.getInstance().apply { timeInMillis = t }
    val now = Calendar.getInstance()
    val today = then.get(Calendar.YEAR) == now.get(Calendar.YEAR) && then.get(Calendar.DAY_OF_YEAR) == now.get(Calendar.DAY_OF_YEAR)
    return SimpleDateFormat(if (today) "HH:mm" else "d MMM HH:mm", Locale.getDefault()).format(Date(t))
}

@Composable
private fun Title(game: Game, small: Boolean = false, smallStar: Boolean = small) {
    Text("✦", fontSize = if (smallStar) 34.sp else 56.sp, color = Ink.copy(alpha = 0.9f))
    Spacer(Modifier.height(if (small) 6.dp else 12.dp))
    Text(game.title.uppercase(), fontSize = if (small) 22.sp else 30.sp, letterSpacing = 6.sp)
    Spacer(Modifier.height(6.dp))
    VersionLine()
}

/**
 * The version under the title, which is also the update notice (Updater.kt, as in Omori Dual
 * Space): "on two screens · v0.1.30" (one screen: only the version) while up to date or offline; when GitHub has a newer
 * release an "UPDATE TO V…" button under it (d-pad up from PLAY reaches it; PLAY keeps the
 * focus), then the download's progress or what went wrong in the same spot.
 */
@Composable
private fun VersionLine() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val st by Updater.state.collectAsState()
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) { Updater.check() }
    }
    val go: (Updater.Release) -> Unit = { r -> scope.launch { Updater.update(context, r) } }
    fun mb(r: Updater.Release) = ((r.size + 500_000) / 1_000_000).let { if (it > 0) " · $it MB" else "" }
    val note: @Composable (String, Color) -> Unit = { t, c ->
        Spacer(Modifier.height(6.dp))
        Text(t, fontSize = 13.sp, color = c, textAlign = TextAlign.Center)
    }
    val button: @Composable (String, Updater.Release) -> Unit = { t, r ->
        Spacer(Modifier.height(8.dp))
        IsatButton(t, onClick = { go(r) })
    }
    val twoScreens = remember {
        context.getSystemService(android.hardware.display.DisplayManager::class.java)
            .getDisplays(android.hardware.display.DisplayManager.DISPLAY_CATEGORY_PRESENTATION)
            .any { it.displayId != context.display?.displayId }
    }
    Text((if (twoScreens) "on two screens · " else "") + "v${BuildConfig.VERSION_NAME}", fontSize = 14.sp, color = Dim)
    when (val s = st) {
        is Updater.State.Available -> button("UPDATE TO V${s.release.version}${mb(s.release)} ›", s.release)
        is Updater.State.Downloading -> note("Downloading v${s.release.version}… ${s.percent}%${mb(s.release)}", Dim)
        Updater.State.Installing -> note("Installing the update…", Dim)
        is Updater.State.NeedsPermission -> {
            button("UPDATE TO V${s.release.version} ›", s.release)
            note("Allow \"Install unknown apps\" for ISAT-android first, then press UPDATE again.", Ink)
        }
        is Updater.State.Failed -> {
            s.release?.let { button("TRY AGAIN ›", it) }
            note(s.message, Bad)
        }
        else -> {}
    }
}

/** True when [gameDir] is the www folder inside the Steam download folder (GameDownload.downloadDir) of either game. */
fun isDownloadDir(gameDir: String): Boolean =
    runCatching { Game.values().any { java.io.File(gameDir).canonicalPath == java.io.File(it.copyTarget).canonicalPath } }.getOrDefault(false)

/** Setup is done: the title, PLAY (focused, A starts it), the save line, the two settings buttons. */
@Composable
fun ReadyScreen(game: Game, gameDir: String, tabs: @Composable () -> Unit, onPlay: () -> Unit, onSettings: (SettingsTab) -> Unit) {
    val steam by SteamAccount.state.collectAsState()
    // The game from Steam (GameDownload): an update to install, or one running. Only for the
    // folder the app downloads into; a game somewhere else is the player's own business.
    val ctx0 = androidx.compose.ui.platform.LocalContext.current
    val gd = remember { GameDownload.of(game) }
    val steamGame = remember(gameDir) { GameDownload.init(ctx0); gd.scan(); isDownloadDir(gameDir) }
    val dl by gd.state.collectAsState()
    LaunchedEffect(steamGame) { if (steamGame && gd.installed()) withContext(Dispatchers.IO) { gd.checkLatest() } }
    val gameBusy = steamGame && dl.running && dl.dir == gd.downloadDir.path
    // A download, check or update that stopped halfway: finish it first, no PLAY on missing or mixed files.
    val unfinished = steamGame && dl.unfinished && !gameBusy
    var dlError by remember { mutableStateOf<String?>(null) }
    val update = rememberStartDownload { dlError = it }
    // A sync that may download saves is running: start once it's done (press again = now).
    var waiting by remember { mutableStateOf(false) }
    // Never into a game that's being updated: an update drops the waiting PLAY.
    LaunchedEffect(waiting, steam.running, gameBusy, unfinished) {
        if (gameBusy || unfinished) waiting = false else if (waiting && !steam.running) onPlay()
    }
    val startUpdate = { dlError = null; waiting = false; update() }
    val play = remember { FocusRequester() }
    // Also when an update starts: the UPDATE button that had the focus is gone then.
    LaunchedEffect(gameBusy) { runCatching { play.requestFocus() } }
    Box(Modifier.fillMaxSize().background(Night)) {
        StarField(count = 110, moving = true)
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        tabs()
        Column(
            // Scrolls only if it doesn't fit: without it, extra lines squash the bottom buttons flat.
            Modifier.fillMaxWidth().weight(1f).padding(horizontal = 24.dp, vertical = 8.dp)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            // Small star, one row of buttons: with the tabs on top the page just fits the screen.
            Title(game, smallStar = true)
            Spacer(Modifier.height(20.dp))
            IsatButton(
                when { gameBusy -> if (dl.updating) "UPDATING…" else "DOWNLOADING…"; unfinished -> "RESUME"; waiting -> "SYNCING…"; else -> "PLAY" },
                onClick = {
                    if (unfinished) startUpdate()
                    else if (game.steamExtras && steam.running && steam.account != null && steam.cloudOn && !waiting) waiting = true else onPlay()
                },
                Modifier.width(340.dp), big = true, focus = play, enabled = !gameBusy,
            )
            Spacer(Modifier.height(10.dp))
            val (msg, color) = saveStatus(game, steam)
            Text(
                if (waiting) "Starts as soon as your saves are synced · press again to play now" else msg,
                fontSize = 15.sp, color = if (waiting) Dim else color, textAlign = TextAlign.Center,
            )
            val ctx = androidx.compose.ui.platform.LocalContext.current
            val modsOn = remember { Mods.list(ctx, gameDir).filter { it.on }.map { it.name } }
            // Gives its room to the resume line or the UPDATE button.
            if (modsOn.isNotEmpty() && !unfinished && !(steamGame && dl.updateAvailable)) {
                Spacer(Modifier.height(6.dp))
                Text("Mods on: " + modsOn.joinToString(", "), fontSize = 14.sp, color = Dim)
            }
            if (steamGame) when {
                gameBusy -> {
                    Spacer(Modifier.height(8.dp))
                    Text(downloadLine(dl), fontSize = 14.sp, color = Dim)
                }
                dl.updateAvailable -> {
                    Spacer(Modifier.height(10.dp))
                    if (steam.account != null) {
                        IsatButton("UPDATE THE GAME FROM STEAM ›", onClick = startUpdate)
                    } else {
                        Text("A game update is on Steam · sign in on STEAM & SAVES to get it", fontSize = 14.sp, color = Ink)
                    }
                }
                unfinished -> {
                    Spacer(Modifier.height(6.dp))
                    Text("The game's files aren't complete yet. Resume to finish them.", fontSize = 14.sp, color = Dim, textAlign = TextAlign.Center)
                }
            }
            // Under the UPDATE / RESUME button; a reason it couldn't start wins over the last run's failure.
            val failed = dl.message?.takeIf { steamGame && dl.phase == GameDownload.Phase.Failed && dl.dir == gd.downloadDir.path }
            (dlError ?: failed?.let { "Game files: $it" })?.let {
                Spacer(Modifier.height(6.dp))
                Text(it, fontSize = 14.sp, color = Bad, textAlign = TextAlign.Center)
            }
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                IsatButton(if (steam.account != null) "STEAM & SAVES ›" else "SAVES · CONNECT STEAM ›", onClick = { onSettings(SettingsTab.STEAM) })
                IsatButton("MODS ›", onClick = { onSettings(SettingsTab.MODS) })
                ReportButton()
            }
        }
        }
    }
}

/** REPORT A PROBLEM: makes a report without the Steam login and opens the share menu (ProblemReport.kt). */
@Composable
private fun ReportButton() {
    val activity = androidx.compose.ui.platform.LocalContext.current as? android.app.Activity ?: return
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    IsatButton(if (busy) "MAKING THE REPORT…" else "REPORT A PROBLEM ›", enabled = !busy, onClick = {
        busy = true
        scope.launch { try { ProblemReport.share(activity) } finally { busy = false } }
    })
}

/**
 * The games at the top of the launcher, in the settings tabs' style: L2/R2, a tap or a sideways
 * swipe on the bar picks one. Not focusable, so PLAY keeps the controller's focus.
 */
@Composable
fun GameTabs(game: Game, enabled: Boolean, onPick: (Game) -> Unit) {
    val all = Game.tabs
    val on by androidx.compose.runtime.rememberUpdatedState(enabled)
    val step = { s: Int -> all.getOrNull(all.indexOf(game) + s)?.let { if (on) onPick(it) } }
    LaunchedEffect(game) { LauncherTabs.step.collect { step(it) } }
    var drag by remember { mutableStateOf(0f) }
    Row(
        Modifier.fillMaxWidth().pointerInput(game) {
            detectHorizontalDragGestures(
                onDragStart = { drag = 0f },
                onDragEnd = { if (drag < -120f) step(1) else if (drag > 120f) step(-1) },
                onHorizontalDrag = { _, d: Float -> drag += d },
            )
        }.padding(top = 10.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("L2", fontSize = 13.sp, color = Dim)
        Spacer(Modifier.width(12.dp))
        for (g in all) {
            val here = g == game
            Box(
                Modifier
                    .pointerInput(g, game) { detectTapGestures { if (!here && on) onPick(g) } }
                    .border(if (here) 2.dp else 0.dp, if (here) Ink else Color.Transparent)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Text(g.title.uppercase(), fontSize = 15.sp, letterSpacing = 2.sp, color = if (here) Ink else Dim)
            }
            Spacer(Modifier.width(8.dp))
        }
        Spacer(Modifier.width(4.dp))
        Text("R2", fontSize = 13.sp, color = Dim)
    }
}

/** The two settings pages; L2/R2, a tap on a tab or a swipe switches. */
enum class SettingsTab(val title: String) { STEAM("STEAM & SAVES"), MODS("MODS") }

/**
 * L2/R2 on the launcher (MainActivity forwards them): -1 = page left, +1 = page right. The Thor
 * sends its triggers as key events or as analog axes, so both feed this.
 */
object LauncherTabs {
    val step = kotlinx.coroutines.flow.MutableSharedFlow<Int>(extraBufferCapacity = 4)
    private var lDown = false
    private var rDown = false

    /** True when the key was L2/R2 (consumed). */
    fun onKey(event: KeyEvent): Boolean {
        val s = when (event.keyCode) {
            KeyEvent.KEYCODE_BUTTON_L2 -> -1
            KeyEvent.KEYCODE_BUTTON_R2 -> 1
            else -> return false
        }
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) step.tryEmit(s)
        return true
    }

    fun onMotion(event: MotionEvent) {
        val l = maxOf(event.getAxisValue(MotionEvent.AXIS_LTRIGGER), event.getAxisValue(MotionEvent.AXIS_BRAKE))
        val r = maxOf(event.getAxisValue(MotionEvent.AXIS_RTRIGGER), event.getAxisValue(MotionEvent.AXIS_GAS))
        if (l > 0.6f && !lDown) { lDown = true; step.tryEmit(-1) } else if (l < 0.3f) lDown = false
        if (r > 0.6f && !rDown) { rDown = true; step.tryEmit(1) } else if (r < 0.3f) rDown = false
    }
}

/** A titled box on the settings pages: one status line or two, then its buttons. */
@Composable
private fun Card(title: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.border(1.dp, Faint).background(Night.copy(alpha = 0.85f)).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(title, fontSize = 13.sp, color = Dim, letterSpacing = 2.sp)
        content()
    }
}

@Composable
private fun Line(text: String, color: Color = Ink, small: Boolean = false, lines: Int = 2) =
    Text(text, fontSize = if (small) 12.sp else 14.sp, color = color, maxLines = lines, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)

/**
 * Settings (player 2026-12-18: "separate pages you can click, swipe or press L2/R2"):
 * STEAM & SAVES (account, cloud saves, show as playing, backups) and MODS.
 */
@Composable
fun SettingsPage(gameDir: String, start: SettingsTab, onBack: () -> Unit) {
    var tab by remember { mutableStateOf(start) }
    // The list of backups, in place of STEAM & SAVES; BACK returns there.
    var restoring by remember { mutableStateOf(false) }
    val back = { if (restoring) restoring = false else onBack() }
    BackHandler(onBack = back)
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        LauncherTabs.step.collect { s ->
            val next = (tab.ordinal + s).coerceIn(0, SettingsTab.values().size - 1)
            tab = SettingsTab.values()[next]
        }
    }
    // Focus the page's first button whenever the page changes (A works right away).
    LaunchedEffect(tab, restoring) {
        if (tab != SettingsTab.STEAM) restoring = false
        kotlinx.coroutines.delay(50); runCatching { first.requestFocus() }
    }
    var drag by remember { mutableStateOf(0f) }
    Box(
        Modifier.fillMaxSize().background(Night).pointerInput(Unit) {
            detectHorizontalDragGestures(
                onDragStart = { drag = 0f },
                onDragEnd = {
                    val s = when { drag < -120f -> 1; drag > 120f -> -1; else -> 0 }
                    if (s != 0) tab = SettingsTab.values()[(tab.ordinal + s).coerceIn(0, SettingsTab.values().size - 1)]
                },
                onHorizontalDrag = { _, d: Float -> drag += d },
            )
        },
    ) {
        StarField(alpha = 0.4f)
        Column(Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IsatButton("◂ BACK", back)
                Spacer(Modifier.weight(1f))
                Text("L2", fontSize = 13.sp, color = Dim)
                Spacer(Modifier.width(12.dp))
                for (t in SettingsTab.values()) {
                    val on = t == tab
                    Box(
                        Modifier
                            .pointerInput(t) { detectTapGestures { tab = t } }
                            .border(if (on) 2.dp else 0.dp, if (on) Ink else Color.Transparent)
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                    ) {
                        Text(t.title, fontSize = 17.sp, letterSpacing = 3.sp, color = if (on) Ink else Dim)
                    }
                    Spacer(Modifier.width(8.dp))
                }
                Spacer(Modifier.width(4.dp))
                Text("R2", fontSize = 13.sp, color = Dim)
                Spacer(Modifier.weight(1f))
                Text(SettingsTab.values().joinToString(" ") { if (it == tab) "●" else "○" }, fontSize = 13.sp, color = Dim)
            }
            Spacer(Modifier.height(10.dp))
            Box(Modifier.fillMaxSize()) {
                when (tab) {
                    SettingsTab.STEAM -> if (restoring) RestorePage(gameDir, first) else SteamPage(gameDir, first, onRestore = { restoring = true })
                    SettingsTab.MODS -> ModsPage(gameDir, first)
                }
            }
        }
    }
}

@Composable
private fun SteamPage(gameDir: String, first: FocusRequester, onRestore: () -> Unit) {
    val game = remember { Game.current }
    val steam by SteamAccount.state.collectAsState()
    var local by remember { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(gameDir) { local = withContext(Dispatchers.IO) { AchievementList.localAchievements(gameDir) } }
    val gap = 14.dp
    // Signing in or out swaps the whole page, and the focused button with it.
    LaunchedEffect(steam.account == null) { kotlinx.coroutines.delay(50); runCatching { first.requestFocus() } }
    if (steam.account == null) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(gap)) {
            Card("STEAM ACCOUNT", Modifier.fillMaxWidth()) {
                Line(
                    if (game.steamExtras) "Sign in with the Steam app on your phone (scan a QR code): achievements go to your account, " +
                        "the Achievements screen shows real icons, saves sync with Steam Cloud. The login stays on this device, encrypted."
                    else "Sign in with the Steam app on your phone (scan a QR code) to download the game and show it as playing. " +
                        "Steam has no achievements or cloud saves for it. The login stays on this device, encrypted.",
                    Dim,
                )
                if (steam.running) {
                    if (steam.step.isNotEmpty()) Line(steam.step)
                    steam.qrUrl?.let { QrCode(it, Modifier.width(200.dp).height(200.dp)) }
                }
                // One button for both states, so the controller stays on it.
                IsatButton(
                    if (steam.running) "CANCEL" else "SIGN IN WITH STEAM",
                    onClick = { if (steam.running) SteamAccount.cancel() else SteamAccount.signIn(local, gameDir) }, focus = first,
                )
                steam.error?.let { Line(it, Bad) }
            }
            BackupsCard(gameDir, Modifier.fillMaxWidth(0.5f), null, onRestore)
        }
        return
    }
    if (!game.steamExtras) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(gap)) {
            // More height for the top row, as below: its text squashed the SIGN OUT button.
            Row(Modifier.weight(1.3f), horizontalArrangement = Arrangement.spacedBy(gap)) {
                Card("ACCOUNT", Modifier.weight(1f).fillMaxHeight()) {
                    Line("Signed in as ${steam.shownName}", lines = 1)
                    Line("No achievements or cloud saves on Steam: saves stay on this device.", Dim, small = true, lines = 3)
                    Spacer(Modifier.weight(1f))
                    IsatButton("SIGN OUT", enabled = !steam.running, onClick = { SteamAccount.signOut() })
                }
                PlayingCard(steam, Modifier.weight(1f).fillMaxHeight())
            }
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(gap)) {
                if (isDownloadDir(gameDir)) GameFilesCard(Modifier.weight(1f).fillMaxHeight())
                BackupsCard(gameDir, Modifier.weight(1f).fillMaxHeight(), first, onRestore, fill = true)
            }
        }
        return
    }
    // Signed in: a 2×2 grid that fits the screen (rows share the height, buttons at the bottom).
    val unsent = local.any { it !in steam.onSteam }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(gap)) {
        // The top cards hold more lines, so their row gets more of the height.
        Row(Modifier.weight(1.3f), horizontalArrangement = Arrangement.spacedBy(gap)) {
            Card("ACCOUNT", Modifier.weight(1f).fillMaxHeight()) {
                Line("Signed in as ${steam.shownName}", lines = 1)
                Line("Achievements on Steam: ${local.count { it in steam.onSteam }} of ${local.size}", Dim, small = true, lines = 1)
                when {
                    steam.error != null -> Line(steam.error!!, Bad, small = true)
                    steam.step.isNotEmpty() -> Line(steam.step, Dim, small = true, lines = 1)
                    steam.note != null -> Line(steam.note!!, Good, small = true, lines = 1)
                }
                Spacer(Modifier.weight(1f))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    // Nothing to send: greyed out, and focus starts on the cloud card instead.
                    IsatButton("SEND ACHIEVEMENTS", enabled = !steam.running && unsent, onClick = { SteamAccount.sync(local) }, focus = if (unsent) first else null)
                    IsatButton("SIGN OUT", enabled = !steam.running, onClick = { SteamAccount.signOut() })
                }
            }
            Card("CLOUD SAVES", Modifier.weight(1f).fillMaxHeight()) {
                Line(
                    if (steam.cloudOn) "On · " + (if (steam.cloudAt > 0) "last sync ${whenText(steam.cloudAt)}" else "not synced yet") else "Off · saves stay on this device",
                    if (steam.cloudOn) Ink else Dim, lines = 1,
                )
                when {
                    steam.cloudError != null -> Line(steam.cloudError!!, Bad, small = true)
                    steam.clash != null -> Line("Your saves changed here and on Steam. Nothing syncs until you choose.", small = true)
                    steam.cloudNote != null -> Line(steam.cloudNote!!, Good, small = true, lines = 1)
                    else -> Line(if (steam.cloudOn) "In when this screen opens, up when you leave the game. Both changed? You choose." else "Turn on to keep saves in Steam Cloud.", Dim, small = true)
                }
                Spacer(Modifier.weight(1f))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (steam.cloudOn) IsatButton(if (steam.clash != null) "CHOOSE ›" else "SYNC NOW", enabled = !steam.running, onClick = { if (steam.clash != null) SteamAccount.clashLater(false) else SteamAccount.syncSaves(gameDir, full = true) }, focus = if (unsent) null else first)
                    IsatButton(if (steam.cloudOn) "TURN OFF" else "TURN ON", enabled = !steam.running, onClick = { SteamAccount.setCloudOn(!steam.cloudOn) }, focus = if (unsent || steam.cloudOn) null else first)
                }
            }
        }
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(gap)) {
            PlayingCard(steam, Modifier.weight(0.8f).fillMaxHeight())
            if (isDownloadDir(gameDir)) GameFilesCard(Modifier.weight(1f).fillMaxHeight())
            BackupsCard(gameDir, Modifier.weight(1.1f).fillMaxHeight(), null, onRestore, fill = true)
        }
    }
}

@Composable
private fun PlayingCard(steam: SteamAccount.State, modifier: Modifier) {
    Card("SHOW AS PLAYING", modifier) {
        Line(if (steam.playingOn) "On · Steam shows you in-game" else "Off · not shown on Steam", if (steam.playingOn) Ink else Dim, lines = 2)
        Spacer(Modifier.weight(1f))
        IsatButton(if (steam.playingOn) "TURN OFF" else "TURN ON", onClick = { SteamAccount.setPlayingOn(!steam.playingOn) })
    }
}

/**
 * The game's files against Steam's (GameDownload): downloaded and checked → up to date or UPDATE;
 * copied by hand → CHECK WITH STEAM, which repairs or updates them in place and from then on
 * lets the app see updates. Saves and mods aren't in Steam's list, so they're never touched.
 */
@Composable
private fun GameFilesCard(modifier: Modifier) {
    val gd = remember { GameDownload.current }
    val dl by gd.state.collectAsState()
    var error by remember { mutableStateOf<String?>(null) }
    val start = rememberStartDownload { error = it }
    val mine = dl.dir == gd.downloadDir.path
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { gd.checkLatest() } }
    val paused = mine && dl.phase == GameDownload.Phase.Paused
    Card("GAME FILES", modifier) {
        when {
            // Short lines: the card is a third of the row and the game's font is wide (0.2.2 screenshot).
            mine && dl.running -> {
                Line(downloadLine(dl), lines = 2)
            }
            dl.installedGid != 0L -> {
                Column {
                    Line(
                        when {
                            dl.updateAvailable -> "An update is on Steam"
                            dl.latestGid != 0L -> "From Steam · up to date"
                            else -> "From Steam · checked"
                        },
                        if (dl.updateAvailable) Ink else Good, lines = 1,
                    )
                    Line("Saves and mods stay.", Dim, small = true, lines = 1)
                }
            }
            else -> {
                // One column: a gap fewer than two lines, so the button fits the card's height.
                Column {
                    Line(
                        when {
                            paused && dl.percent > 0f -> "Paused at ${dl.percent.toInt()} %"
                            paused || dl.unfinished -> "Not finished yet"
                            else -> "Copied by hand"
                        },
                        lines = 1,
                    )
                    Line("Saves and mods stay.", Dim, small = true, lines = 1)
                }
            }
        }
        Spacer(Modifier.weight(1f))
        // One button for every state: a new one per state would drop the controller's focus, and the
        // next A then left the page. CHECKING… does nothing but isn't greyed out, for the same reason.
        val running = mine && dl.running
        val checking = running && dl.phase == GameDownload.Phase.Checking
        IsatButton(
            when {
                checking -> "CHECKING…"
                running -> "PAUSE"
                dl.installedGid != 0L -> if (dl.updateAvailable) "UPDATE" else "CHECK FILES"
                paused || dl.unfinished -> "RESUME"
                else -> "CHECK WITH STEAM"
            },
            onClick = {
                when {
                    checking -> Unit
                    running -> gd.pause()
                    else -> { error = null; start() }
                }
            },
        )
        // A reason it couldn't start wins over the last run's failure.
        (error ?: dl.message?.takeIf { mine && dl.phase == GameDownload.Phase.Failed })?.let { Line(it, Bad, small = true) }
    }
}

@Composable
private fun BackupsCard(gameDir: String, modifier: Modifier, focus: FocusRequester?, onRestore: () -> Unit, fill: Boolean = false) {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var note by remember { mutableStateOf(SaveBackup.autoError?.let { "Automatic backup failed: $it" to false }) }
    var busy by remember { mutableStateOf(false) }
    fun read() = Triple(SaveBackup.slotCount(gameDir), SaveBackup.newest()?.time, SaveBackup.all().isNotEmpty())
    var info by remember { mutableStateOf(read()) }
    Card("BACKUPS", modifier) {
        // One column and two lines at most, so the buttons keep their height in the small card.
        val n = note
        Column {
            if (n != null && !n.second) Line(n.first, Bad, small = true)
            else {
                Line("${slotsText(info.first)} · " + (info.second?.let { "last backup ${whenText(it)}" } ?: "no backup yet"), lines = 1)
                Line(n?.first ?: "Automatic when you press PLAY", if (n != null) Good else Dim, small = true, lines = 1)
            }
        }
        if (fill) Spacer(Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            // Not greyed out while busy: that would drop the controller's focus.
            IsatButton("BACK UP", focus = focus, onClick = {
                if (busy) return@IsatButton
                busy = true
                scope.launch {
                    val error = withContext(Dispatchers.IO) { SaveBackup.backup(gameDir) }
                    note = (error ?: "Backed up.") to (error == null)
                    info = read()
                    busy = false
                }
            })
            IsatButton("RESTORE ›", enabled = info.third, onClick = { if (!busy) onRestore() })
        }
    }
}

/**
 * Saves changed here and on Steam since the last sync (SaveCloud.Clash): the player picks which to
 * keep. B or DECIDE LATER leaves it open; PLAY still works, and nothing syncs until the pick.
 */
@Composable
fun ClashPage(gameDir: String, clash: SaveCloud.Clash) {
    val steam by SteamAccount.state.collectAsState()
    val first = remember { FocusRequester() }
    val later = { SteamAccount.clashLater(true) }
    BackHandler(onBack = later)
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(50); runCatching { first.requestFocus() } }
    @Composable
    fun side(title: String, time: Long, slots: Int, newest: Boolean, button: String, side: SteamCloudSaves.Side, modifier: Modifier, focus: FocusRequester?) =
        Card(title, modifier) {
            Text("Saved " + whenText(time), fontSize = 20.sp)
            Line(slotsText(slots) + if (newest) " · newest" else "", if (newest) Good else Dim)
            Spacer(Modifier.height(8.dp))
            // Steam may still be busy with achievements: greyed out until then.
            IsatButton(button, onClick = { SteamAccount.pickSaves(gameDir, side) }, Modifier.fillMaxWidth(), enabled = !steam.running, focus = focus)
        }
    Box(Modifier.fillMaxSize().background(Night)) {
        StarField(alpha = 0.4f)
        Column(
            Modifier.fillMaxSize().padding(horizontal = 40.dp, vertical = 16.dp).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterVertically),
        ) {
            Text("WHICH SAVES DO YOU WANT TO KEEP?", fontSize = 22.sp, letterSpacing = 3.sp, textAlign = TextAlign.Center)
            Text("Your saves changed here and on Steam since the last sync.", fontSize = 15.sp, color = Dim, textAlign = TextAlign.Center)
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                side("THIS DEVICE", clash.deviceTime, clash.deviceSlots, clash.deviceTime > clash.steamTime, "KEEP THESE", SteamCloudSaves.Side.DEVICE, Modifier.weight(1f), first)
                side("STEAM CLOUD", clash.steamTime, clash.steamSlots, clash.steamTime > clash.deviceTime, "KEEP STEAM'S", SteamCloudSaves.Side.STEAM, Modifier.weight(1f), null)
            }
            Text("This goes for all your saves. The ones you don't keep go to BACKUPS first.", fontSize = 15.sp, color = Dim, textAlign = TextAlign.Center)
            IsatButton("DECIDE LATER", onClick = later)
        }
    }
}

private fun slotsText(n: Int) = "$n save${if (n == 1) "" else "s"}"

/** Pick a backup to put back, newest first. The second press on the same one restores it. */
@Composable
private fun RestorePage(gameDir: String, first: FocusRequester) {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val steam by SteamAccount.state.collectAsState()
    var list by remember { mutableStateOf(SaveBackup.all()) }
    var confirm by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    Card("RESTORE A BACKUP", Modifier.fillMaxSize()) {
        val n = note
        when {
            n != null -> Line(n.first, if (n.second) Good else Bad)
            // A sync could be writing the same files.
            steam.running -> Line("Waiting for Steam to finish…", Dim)
            else -> Line(
                "This replaces all your saves. The ones you have now are kept as a backup in this list." +
                    if (steam.account != null && steam.cloudOn && Game.current.steamExtras) " Saves that aren't in the backup can come back from Steam Cloud." else "",
                Dim,
            )
        }
        val scroll = rememberScrollState()
        Box(Modifier.weight(1f)) {
            Column(Modifier.fillMaxSize().verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (list.isEmpty()) Line("No backups yet.", Dim)
                list.forEachIndexed { i, b ->
                    val name = b.dir.name
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        IsatButton(
                            if (confirm == name) "PRESS AGAIN" else "RESTORE",
                            onClick = {
                                if (busy || steam.running) return@IsatButton
                                if (confirm != name) { confirm = name; note = null; return@IsatButton }
                                confirm = null
                                busy = true
                                scope.launch {
                                    val error = withContext(Dispatchers.IO) { SaveBackup.restore(gameDir, b) }
                                    note = (error ?: "Restored the backup of ${whenText(b.time)}.") to (error == null)
                                    list = SaveBackup.all()
                                    busy = false
                                }
                            },
                            Modifier.width(150.dp).onFocusChanged { if (it.isFocused && confirm != name) confirm = null },
                            focus = if (i == 0) first else null,
                        )
                        Text(whenText(b.time), Modifier.width(130.dp), fontSize = 15.sp, maxLines = 1)
                        Text(slotsText(b.slots), Modifier.width(80.dp), fontSize = 14.sp, color = Dim, maxLines = 1)
                        Text(b.kind.label, fontSize = 14.sp, color = Dim, maxLines = 1)
                    }
                }
            }
            MoreEdges(scroll)
        }
    }
}

/**
 * MODS: the mods found on the left (ON/OFF per mod, kept on disk while OFF), what the focused
 * one does on the right with REMOVE, and ADD ZIP / ADD FOLDER below (Android's own picker;
 * the mod is copied into mods/, see ModInstall).
 */
@Composable
private fun ModsPage(gameDir: String, first: FocusRequester) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var mods by remember { mutableStateOf(Mods.list(ctx, gameDir)) }
    var selected by remember { mutableStateOf(mods.firstOrNull()?.name) }
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var confirmRemove by remember { mutableStateOf<String?>(null) }
    // REMOVE goes away with the last mod: on to + ADD ZIP, the first button then.
    LaunchedEffect(mods.isEmpty()) { if (mods.isEmpty()) { kotlinx.coroutines.delay(50); runCatching { first.requestFocus() } } }

    fun added(r: ModInstall.Result) {
        busy = false
        mods = Mods.list(ctx, gameDir)
        if (r.name != null) selected = r.name
        note = r.message to (r.name != null)
    }
    val pickZip = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true; note = "Copying the mod…" to true
        scope.launch { added(withContext(Dispatchers.IO) { ModInstall.addZip(ctx, gameDir, uri) }) }
    }
    val pickFolder = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true; note = "Copying the mod…" to true
        scope.launch { added(withContext(Dispatchers.IO) { ModInstall.addFolder(ctx, gameDir, uri) }) }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Card("MODS FOUND", Modifier.weight(1f).fillMaxHeight()) {
                if (mods.isEmpty()) Line("None yet. Add one below.", Dim)
                val modScroll = rememberScrollState()
                Box(Modifier.weight(1f)) {
                Column(Modifier.fillMaxSize().verticalScroll(modScroll), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    mods.forEachIndexed { i, m ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            IsatButton(
                                // The action; the tag after the name shows the state.
                                if (m.on) "TURN OFF" else "TURN ON",
                                onClick = {
                                    Mods.setOn(ctx, m.name, !m.on)
                                    mods = Mods.list(ctx, gameDir)
                                },
                                Modifier.width(124.dp).onFocusChanged { if (it.isFocused) { selected = m.name; confirmRemove = null } },
                                enabled = !busy,
                                focus = if (i == 0) first else null,
                            )
                            Text(m.known?.title ?: m.name, Modifier.weight(1f, fill = false), fontSize = 15.sp, color = if (m.on) Ink else Dim, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            // The state stays readable while the button is focused (white).
                            Text(if (m.on) "ON" else "OFF", fontSize = 12.sp, color = if (m.on) Good else Dim, letterSpacing = 2.sp)
                        }
                    }
                }
                MoreEdges(modScroll)
                }
                // Adding sits with the list it adds to.
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    IsatButton("+ ADD ZIP", enabled = !busy, onClick = { note = null; pickZip.launch(arrayOf("*/*")) }, focus = if (mods.isEmpty()) first else null)
                    IsatButton("+ ADD FOLDER", enabled = !busy, onClick = { note = null; pickFolder.launch(null) })
                }
                val n = note
                if (n != null) Line(n.first, if (n.second) Good else Bad, small = true, lines = 3)
                else Line("A ZIP as downloaded, or an unzipped folder, with a www folder inside.", Dim, small = true, lines = 2)
            }
            val m = mods.firstOrNull { it.name == selected }
            Card((m?.known?.title ?: m?.name)?.uppercase() ?: "ABOUT MODS", Modifier.weight(1f).fillMaxHeight()) {
                when {
                    m == null -> Line("Mods are optional changes to the game made by other players. You download them yourself; the app never ships them. A mod you turn OFF stays here for later.", Dim, lines = 5)
                    m.known != null -> {
                        Line("Known mod · the app adjusts to it", Good, small = true)
                        Line(m.known.what, lines = 5)
                        Line(m.known.source, Dim, small = true)
                    }
                    else -> {
                        Line("Unknown to this app: it may not work.", Bad, small = true)
                        Line("Its files are used over the game's own while it's ON. If something breaks, turn it OFF.", Dim, lines = 4)
                    }
                }
                if (m != null) {
                    Line(if (m.on) "ON · used from the next PLAY" else "OFF · kept, not used", if (m.on) Good else Dim, small = true)
                    // Destructive, so apart from the info at the bottom of the card.
                    Spacer(Modifier.weight(1f))
                    IsatButton(
                        if (confirmRemove == m.name) "PRESS AGAIN TO DELETE" else "REMOVE",
                        enabled = !busy,
                        onClick = {
                            if (confirmRemove != m.name) { confirmRemove = m.name; return@IsatButton }
                            confirmRemove = null
                            val ok = ModInstall.remove(ctx, gameDir, m.name)
                            mods = Mods.list(ctx, gameDir)
                            selected = mods.firstOrNull()?.name
                            note = (if (ok) "Removed \"${m.name}\" from this device." else "Couldn't remove \"${m.name}\".") to ok
                        },
                    )
                }
            }
        }
        if (GameActivity.resumable) Line("A game is open: quit it from the game's menu for a change to apply.", Dim, small = true)
    }
}

/** First run or something missing: the title and only the steps still to do. */
@Composable
fun SetupFrame(game: Game, tabs: @Composable () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxSize().background(Night)) {
        StarField(alpha = 0.6f, moving = true)
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        tabs()
        Column(
            Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 40.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Title(game, small = true)
            Spacer(Modifier.height(28.dp))
            Column(
                Modifier.fillMaxWidth(0.62f).border(1.dp, Ink).background(Night).padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = content,
            )
            Spacer(Modifier.height(16.dp))
            ReportButton()
        }
        }
    }
}

/** A QR code for [text], black on white with a quiet border (ZXing). */
@Composable
fun QrCode(text: String, modifier: Modifier) {
    val bmp = remember(text) {
        val m = com.google.zxing.qrcode.QRCodeWriter().encode(text, com.google.zxing.BarcodeFormat.QR_CODE, 512, 512)
        val b = android.graphics.Bitmap.createBitmap(m.width, m.height, android.graphics.Bitmap.Config.ARGB_8888)
        for (y in 0 until m.height) for (x in 0 until m.width) b.setPixel(x, y, if (m[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
        b.asImageBitmap()
    }
    androidx.compose.foundation.Image(bmp, "Steam sign-in QR code", modifier.background(Color.White).padding(8.dp))
}

/**
 * The bottom screen while the launcher is open: the companion's drifting sky and a hint, so
 * the second screen belongs to the game from the start (instead of the home screen).
 */
class LauncherPresentation(
    private val activity: ComponentActivity,
    display: Display,
    private val hint: StateFlow<String>,
    private val game: StateFlow<Game>,
) : Presentation(activity, display) {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(ComposeView(context).apply {
            setViewTreeLifecycleOwner(activity)
            setViewTreeSavedStateRegistryOwner(activity)
            setContent {
                ProvideTextStyle(LocalTextStyle.current.copy(color = Ink, fontFamily = GameAssets.font ?: FontFamily.Monospace)) {
                    val text by hint.collectAsState()
                    val shown by game.collectAsState()
                    Box(Modifier.fillMaxSize().background(Night), contentAlignment = Alignment.Center) {
                        StarField(moving = true)
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("✦", fontSize = 54.sp, color = Ink.copy(alpha = 0.85f))
                            Spacer(Modifier.height(10.dp))
                            Text(shown.title.uppercase(), fontSize = 14.sp, color = Dim, letterSpacing = 4.sp)
                            if (text.isNotEmpty()) {
                                Spacer(Modifier.height(36.dp))
                                Text(text, fontSize = 16.sp, color = Ink.copy(alpha = 0.8f), letterSpacing = 2.sp, textAlign = TextAlign.Center)
                            }
                        }
                    }
                }
            }
        })
    }

    // Keys pressed while this display has focus (after a tap here) go to the launcher.
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK && event.deviceId == KeyCharacterMap.VIRTUAL_KEYBOARD) return true
        return activity.dispatchKeyEvent(event)
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean =
        activity.dispatchGenericMotionEvent(event) || super.dispatchGenericMotionEvent(event)
}
