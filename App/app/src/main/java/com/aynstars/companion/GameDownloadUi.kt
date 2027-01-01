package com.aynstars.companion

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/*
 * The screens' side of GameDownload: the download step in setup, and the progress / update
 * lines on the ready screen and the STEAM & SAVES page.
 */

fun mbText(bytes: Long) = "${(bytes + 524_288) / 1_048_576} MB"

/** What a running download says, in one line. */
fun downloadLine(dl: GameDownload.State): String = when (dl.phase) {
    GameDownload.Phase.Waiting -> dl.message ?: "Connecting to Steam…"
    GameDownload.Phase.Downloading ->
        (if (dl.updating) "Updating from Steam… " else "Downloading… ") + "${dl.percent.toInt()} %" +
            (if (dl.speed > 0) "  ·  ${"%.1f".format(dl.speed / 1_048_576.0)} MB/s" else "")
    GameDownload.Phase.Checking -> "Checking the files… ${dl.percent.toInt()} %"
    else -> dl.message ?: ""
}

/**
 * Starts (or resumes, or updates) the download. Android 13+ asks first whether the app may show
 * the progress notification; the download starts either way. [onError] gets the reason it
 * couldn't start, or null.
 */
@Composable
fun rememberStartDownload(onError: (String?) -> Unit): () -> Unit {
    val context = LocalContext.current
    remember { GameDownload.init(context); true }
    val gd = remember { GameDownload.current }
    val start = { onError(gd.start()) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { start() }
    return {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) ask.launch(Manifest.permission.POST_NOTIFICATIONS) else start()
    }
}

/** A running download: its line, a bar, PAUSE (greyed out while the files are checked, so the focus stays). */
@Composable
fun ColumnScope.DownloadProgress(dl: GameDownload.State, focus: FocusRequester? = null) {
    Text(downloadLine(dl), fontSize = 15.sp)
    if (dl.phase == GameDownload.Phase.Waiting) {
        LinearProgressIndicator(Modifier.width(400.dp).height(4.dp), color = Ink, trackColor = Faint)
    } else {
        LinearProgressIndicator(progress = { dl.percent / 100f }, modifier = Modifier.width(400.dp).height(4.dp), color = Ink, trackColor = Faint)
    }
    IsatButton("PAUSE", enabled = dl.phase != GameDownload.Phase.Checking, onClick = { GameDownload.active.pause() }, focus = focus)
}

/**
 * Setup, STEP 2: get the game from Steam. Not signed in → the QR sign-in; signed in → size, free
 * space and DOWNLOAD (RESUME / TRY AGAIN); running → progress. The copy routes stay below it in
 * SetupScreen.
 */
@Composable
fun ColumnScope.DownloadStep(focus: FocusRequester) {
    val steam by SteamAccount.state.collectAsState()
    val gd = remember { GameDownload.current }
    val dl by gd.state.collectAsState()
    var error by remember { mutableStateOf<String?>(null) }
    val download = rememberStartDownload { error = it }
    // Steam's sizes before the first press (anonymous, no account needed).
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { gd.checkLatest(everyMs = 0L) } }
    LaunchedEffect(steam.account, steam.running, dl.running) { kotlinx.coroutines.delay(80); runCatching { focus.requestFocus() } }
    val size = dl.installBytes.takeIf { it > 0 }?.let { " (${mbText(it)})" } ?: ""
    when {
        dl.running -> DownloadProgress(dl, focus)
        steam.account == null -> {
            Text("Download ${gd.game.title}$size from Steam. Sign in first: scan a QR code with the Steam app on your phone. You need the Steam account that owns the game.", fontSize = 15.sp, color = Dim)
            if (steam.running) {
                if (steam.step.isNotEmpty()) Text(steam.step, fontSize = 15.sp)
                steam.qrUrl?.let { QrCode(it, Modifier.width(200.dp).height(200.dp)) }
            }
            IsatButton(
                if (steam.running) "CANCEL" else "SIGN IN WITH STEAM",
                onClick = { if (steam.running) SteamAccount.cancel() else SteamAccount.signIn(emptyList()) }, focus = focus,
            )
            steam.error?.let { Text(it, fontSize = 15.sp, color = Bad) }
        }
        else -> {
            Text(
                "Signed in to Steam as ${steam.shownName}. The game$size goes to Internal storage/${gd.downloadDir.name}. " +
                    "Free: ${"%.1f".format(GameDownload.freeBytes(gd.downloadDir) / 1_073_741_824.0)} GB.",
                fontSize = 15.sp, color = Dim,
            )
            IsatButton(
                when (dl.phase) {
                    GameDownload.Phase.Paused -> "RESUME DOWNLOAD (${dl.percent.toInt()} %)"
                    GameDownload.Phase.Failed -> "TRY AGAIN"
                    else -> "DOWNLOAD FROM STEAM"
                },
                onClick = { error = null; download() }, focus = focus,
            )
            // The last run's failure, unless a newer reason (it couldn't even start) is shown below.
            if (dl.phase == GameDownload.Phase.Failed && error == null) dl.message?.let { Text(it, fontSize = 15.sp, color = Bad) }
        }
    }
    error?.let { Text(it, fontSize = 15.sp, color = Bad) }
}
