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

/*
 * The launcher (player's pick, 2026-12-12): in the game's look, one big PLAY that the
 * controller's A starts, one line about the saves, and everything else on SAVES & STEAM.
 */

/**
 * A button in the game's style: black with a thin white frame. Focused (controller) it turns
 * white, like the game's own cursor. A on the controller presses it too.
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
            if (enabled && (k == KeyEvent.KEYCODE_BUTTON_A || k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER)) {
                if (e.type == KeyEventType.KeyUp) onClick()
                true
            } else false
        }
        .focusable(enabled)
        .pointerInput(enabled) { if (enabled) detectTapGestures { click() } }
        .border(if (focused) 3.dp else if (big) 2.dp else 1.dp, if (enabled) Ink else Faint)
        .background(if (focused && enabled) Ink else Night)
        .padding(horizontal = if (big) 28.dp else 16.dp, vertical = if (big) 16.dp else 10.dp)
    Box(m, contentAlignment = Alignment.Center) {
        Text(text, color = fg, fontSize = if (big) 26.sp else 15.sp, letterSpacing = if (big) 6.sp else 1.sp, textAlign = TextAlign.Center)
    }
}

/** The one line under PLAY: where the saves stand. */
private fun saveStatus(s: SteamAccount.State): Pair<String, Color> = when {
    s.account == null -> "Saves stay on this device · Steam not connected" to Dim
    s.running -> (s.step.ifEmpty { "Syncing with Steam…" }) to Dim
    s.cloudError != null || s.error != null -> "Steam sync had a problem: see Saves & Steam" to Bad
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
private fun Title(small: Boolean = false) {
    Text("✦", fontSize = if (small) 34.sp else 56.sp, color = Ink.copy(alpha = 0.9f))
    Spacer(Modifier.height(if (small) 6.dp else 12.dp))
    Text("IN STARS AND TIME", fontSize = if (small) 22.sp else 30.sp, letterSpacing = 6.sp)
    Spacer(Modifier.height(6.dp))
    Text("on two screens · v${BuildConfig.VERSION_NAME}", fontSize = 14.sp, color = Dim)
}

/** Setup is done: the title, PLAY (focused, A starts it), the save line, SAVES & STEAM. */
@Composable
fun ReadyScreen(onPlay: () -> Unit, onSettings: () -> Unit) {
    val steam by SteamAccount.state.collectAsState()
    // A sync that may download saves is running: start once it's done (press again = now).
    var waiting by remember { mutableStateOf(false) }
    LaunchedEffect(waiting, steam.running) { if (waiting && !steam.running) onPlay() }
    val play = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { play.requestFocus() } }
    Box(Modifier.fillMaxSize().background(Night)) {
        StarField(count = 110, moving = true)
        Column(
            Modifier.fillMaxSize().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Title()
            Spacer(Modifier.height(44.dp))
            IsatButton(
                if (waiting) "SYNCING…" else "PLAY",
                onClick = {
                    if (steam.running && steam.account != null && steam.cloudOn && !waiting) waiting = true else onPlay()
                },
                Modifier.width(340.dp), big = true, focus = play,
            )
            Spacer(Modifier.height(14.dp))
            val (msg, color) = saveStatus(steam)
            Text(
                if (waiting) "Starts as soon as your saves are synced · press again to play now" else msg,
                fontSize = 15.sp, color = if (waiting) Dim else color, textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(28.dp))
            IsatButton(if (steam.account != null) "SAVES & STEAM ›" else "SAVES · CONNECT STEAM ›", onClick = onSettings)
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, fontSize = 18.sp, letterSpacing = 3.sp)
        Box(Modifier.fillMaxWidth().height(1.dp).background(Faint))
        content()
    }
}

/** SAVES & STEAM: backups and the game folder left, the Steam account and cloud saves right. */
@Composable
fun SettingsPage(gameDir: String, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val back = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { back.requestFocus() } }
    Box(Modifier.fillMaxSize().background(Night)) {
        StarField(alpha = 0.4f)
        Column(Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IsatButton("◂ BACK", onBack, focus = back)
                Spacer(Modifier.width(20.dp))
                Text("SAVES & STEAM", fontSize = 24.sp, letterSpacing = 4.sp)
            }
            Spacer(Modifier.height(18.dp))
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
                Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState())) { SavesSection(gameDir) }
                Column(Modifier.weight(1.3f).fillMaxHeight().verticalScroll(rememberScrollState())) { SteamSection(gameDir) }
            }
        }
    }
}

@Composable
private fun SavesSection(gameDir: String) {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var note by remember { mutableStateOf<String?>(null) }
    var info by remember { mutableStateOf(SaveBackup.slotCount(gameDir) to SaveBackup.backups().firstOrNull()?.name) }
    Section("SAVES") {
        Text(
            "${info.first} save slot(s) in use · " + (info.second?.let { "last backup $it" } ?: "no backup yet"),
            fontSize = 14.sp, color = Dim,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IsatButton("BACK UP", onClick = {
                scope.launch {
                    note = withContext(Dispatchers.IO) { SaveBackup.backup(gameDir) } ?: "Backed up."
                    info = SaveBackup.slotCount(gameDir) to SaveBackup.backups().firstOrNull()?.name
                }
            })
            IsatButton("RESTORE NEWEST", enabled = info.second != null, onClick = {
                scope.launch {
                    note = withContext(Dispatchers.IO) { SaveBackup.restoreNewest(gameDir) }
                        ?: "Restored the newest backup (your previous saves were kept as a safety copy)."
                    info = SaveBackup.slotCount(gameDir) to SaveBackup.backups().firstOrNull()?.name
                }
            })
        }
        note?.let { Text(it, fontSize = 14.sp, color = Dim) }
        Spacer(Modifier.height(10.dp))
        Text("GAME FOLDER", fontSize = 13.sp, color = Dim, letterSpacing = 2.sp)
        Text(gameDir, fontSize = 13.sp, color = Dim)
    }
}

@Composable
private fun SteamSection(gameDir: String) {
    val steam by SteamAccount.state.collectAsState()
    var local by remember { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(gameDir) { local = withContext(Dispatchers.IO) { AchievementList.localAchievements(gameDir) } }
    Section("STEAM") {
        if (steam.account != null) {
            Text(
                "Signed in as ${steam.account} · achievements here: ${local.size}, on Steam: ${local.count { it in steam.onSteam }}",
                fontSize = 14.sp, color = Dim,
            )
            if (steam.step.isNotEmpty()) Text(steam.step, fontSize = 14.sp)
            steam.note?.let { Text(it, fontSize = 14.sp, color = Good) }
            steam.error?.let { Text(it, fontSize = 14.sp, color = Bad) }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                IsatButton("SEND ACHIEVEMENTS", enabled = !steam.running, onClick = { SteamAccount.sync(local) })
                IsatButton("SIGN OUT", enabled = !steam.running, onClick = { SteamAccount.signOut() })
            }
            Spacer(Modifier.height(10.dp))
            Text("CLOUD SAVES", fontSize = 13.sp, color = Dim, letterSpacing = 2.sp)
            Text(
                if (steam.cloudOn) "On: saves come in from Steam when this screen opens and go up when you leave the game. " +
                    "Newest wins; a copy goes to save-backups first." +
                    (if (steam.cloudAt > 0) " Last sync ${whenText(steam.cloudAt)}." else " Not synced yet.")
                else "Off: saves stay on this device only.",
                fontSize = 14.sp, color = Dim,
            )
            steam.cloudNote?.let { Text(it, fontSize = 14.sp, color = Good) }
            steam.cloudError?.let { Text(it, fontSize = 14.sp, color = Bad) }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (steam.cloudOn) IsatButton("SYNC NOW", enabled = !steam.running, onClick = { SteamAccount.syncSaves(gameDir, full = true) })
                IsatButton(if (steam.cloudOn) "TURN OFF" else "TURN ON", enabled = !steam.running, onClick = { SteamAccount.setCloudOn(!steam.cloudOn) })
            }
            Spacer(Modifier.height(10.dp))
            Text("SHOW AS PLAYING", fontSize = 13.sp, color = Dim, letterSpacing = 2.sp)
            Text(
                if (steam.playingOn) "On: while you play, Steam shows you in In Stars and Time and counts the hours (online only)."
                else "Off: Steam doesn't show that you're playing and counts no hours.",
                fontSize = 14.sp, color = Dim,
            )
            IsatButton(if (steam.playingOn) "TURN OFF" else "TURN ON", onClick = { SteamAccount.setPlayingOn(!steam.playingOn) })
        } else {
            Text(
                "Sign in with the Steam app on your phone (scan a QR code). Then the Achievements screen shows " +
                    "every achievement with its real icon, the ones you get here go to your Steam account, and " +
                    "your saves sync with Steam Cloud. The login stays on this device, encrypted.",
                fontSize = 14.sp, color = Dim,
            )
            if (steam.running) {
                if (steam.step.isNotEmpty()) Text(steam.step, fontSize = 14.sp)
                steam.qrUrl?.let { QrCode(it, Modifier.width(240.dp).height(240.dp)) }
                IsatButton("CANCEL", onClick = { SteamAccount.cancel() })
            } else {
                IsatButton("SIGN IN WITH STEAM", onClick = { SteamAccount.signIn(local, gameDir) })
            }
            steam.error?.let { Text(it, fontSize = 14.sp, color = Bad) }
        }
    }
}

/** First run or something missing: the title and only the steps still to do. */
@Composable
fun SetupFrame(content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxSize().background(Night)) {
        StarField(alpha = 0.6f, moving = true)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 40.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Title(small = true)
            Spacer(Modifier.height(28.dp))
            Column(
                Modifier.fillMaxWidth(0.62f).border(1.dp, Ink).background(Night).padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = content,
            )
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
) : Presentation(activity, display) {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(ComposeView(context).apply {
            setViewTreeLifecycleOwner(activity)
            setViewTreeSavedStateRegistryOwner(activity)
            setContent {
                ProvideTextStyle(LocalTextStyle.current.copy(color = Ink, fontFamily = GameAssets.font ?: FontFamily.Monospace)) {
                    val text by hint.collectAsState()
                    Box(Modifier.fillMaxSize().background(Night), contentAlignment = Alignment.Center) {
                        StarField(moving = true)
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("✦", fontSize = 54.sp, color = Ink.copy(alpha = 0.85f))
                            Spacer(Modifier.height(10.dp))
                            Text("IN STARS AND TIME", fontSize = 14.sp, color = Dim, letterSpacing = 4.sp)
                            Spacer(Modifier.height(36.dp))
                            Text(text, fontSize = 16.sp, color = Ink.copy(alpha = 0.8f), letterSpacing = 2.sp)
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
