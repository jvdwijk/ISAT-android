package com.aynstars.companion

import android.app.AlertDialog
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.ui.platform.ComposeView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/**
 * The game, full screen on the display this activity was launched on (the Thor's top
 * screen), plus the companion as a Presentation on the other display. On a device with one
 * screen the companion is a panel over or beside the game instead (OneScreen.kt).
 * Ported from Omori Dual Space's GameActivity, minus its OMORI-only parts.
 */
class GameActivity : ComponentActivity() {
    private val pad = ThorPad()
    private lateinit var asat: AsatBridge
    private var webView: GameWebView? = null
    private var companion: CompanionPresentation? = null
    /** One screen: the layout (null while there is a 2nd one), the panel's state and its view. */
    private var oneScreen: OneScreenLayout? = null
    private val panel = PanelState()
    private var panelView: ComposeView? = null
    private lateinit var root: FrameLayout
    private lateinit var badge: TextView
    /** Where the speed badge ends (px from the top), 0 while it's hidden. */
    private val badgeRoom = MutableStateFlow(0)
    private var clock: TextView? = null
    private var gameDir: String? = null
    /** Widescreen mod ON: the picture fills the screen, no side bar for the clock. */
    private var wide = false
    /** Dialogue backlog open on the 2nd screen (Select toggles it). */
    private val backlogOpen = MutableStateFlow(false)
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private val tickClock = object : Runnable {
        override fun run() {
            updateClock()
            handler.postDelayed(this, 15_000)
        }
    }

    companion object {
        @Volatile private var current: GameActivity? = null
        /** A suspended game the player can go back to (not one that is closing). */
        val resumable get() = current?.isFinishing == false
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        current = this
        val gameDir = Prefs(this).gameDir
        if (gameDir == null || !GameSetup.isGameDir(gameDir)) {
            finish()
            return
        }

        // Fast-forward badge, top-right corner (in the side bar next to the 816×624 picture; over the
        // picture's corner with the widescreen mod).
        badge = TextView(this).apply {
            textSize = 22f
            setTextColor(android.graphics.Color.WHITE)
            typeface = runCatching {
                java.io.File(gameDir, "fonts/VCR_OSD_MONO_1.001.ttf").takeIf { it.isFile }
                    ?.let { android.graphics.Typeface.createFromFile(it) }
            }.getOrNull() ?: android.graphics.Typeface.DEFAULT_BOLD
            setPadding(28, 10, 28, 10)
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = 24f
                setColor(0xAA000000.toInt())
            }
            visibility = View.GONE
            // Tap: next fast speed (same as our OPTIONS entry R2 Speed).
            setOnClickListener { webView?.evaluateJavascript("window.asat && asat.stepFastSpeed()", null) }
        }
        pad.onSelect = { runOnUiThread { onSelect() } }
        SteamAccount.init(this)
        ViewLog.init(filesDir)
        ViewLog.add("app", "game started (${Prefs(this).game.id}), v${BuildConfig.VERSION_NAME}")
        this.gameDir = gameDir
        asat = AsatBridge(
            pad,
            gameDir,
            onRumble = ::rumble,
            // Signed in to Steam: a new unlock goes there right away (only what's missing is sent).
            onUnlock = { SteamAccount.sync(AchievementList.localAchievements(gameDir)) },
            onQuit = { runOnUiThread { finishAndRemoveTask() } },
            onSpeed = { speed ->
                runOnUiThread {
                    badge.text = (if (speed % 1.0 == 0.0) speed.toInt().toString() else speed.toString()) + "×"
                    badge.visibility = if (speed > 1.0) View.VISIBLE else View.GONE
                    // After its layout: bottom is only right then.
                    badge.post { badgeRoom.value = if (badge.visibility == View.VISIBLE) badge.bottom else 0 }
                }
            },
        )
        // Before the page starts: it asks once while loading.
        if (companionDisplay() == null) oneScreen = oneScreenLayout()
        asat.oneScreenMode = oneScreen?.mode ?: 0
        GameAssets.init(gameDir)
        clock = sidebarClock(gameDir)
        // ISAT needs no key: nwcompat only uses it for OMORI's encrypted files.
        // Optional mods (Mods.kt), as set on SAVES, STEAM & MODS; fixed for this game session.
        val mods = ModLayer(this, gameDir)
        wide = mods.wide
        if (mods.mods.isNotEmpty()) ViewLog.add("app", "mods on: " + mods.mods.joinToString { it.name })
        val nwcompat = NwCompatBridge(gameDir, filesDir.path, "", BuildConfig.VERSION_NAME, mods)
        val view = GameWebView(this, gameDir, nwcompat, asat, mods, ::onGameGone)
        webView = view
        root = FrameLayout(this).apply {
            setBackgroundColor(android.graphics.Color.BLACK)
            addView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(badge, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END,
            ).apply { setMargins(0, 32, 40, 0) })
            addView(clock, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.START,
            ).apply { setMargins(44, 0, 0, 36) })
        }
        setContentView(root)
        hideSystemBars()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = confirmQuit()
        })

        view.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, orr, ob ->
            if (r - l != orr - ol || b - t != ob - ot) ViewLog.add("app", "webview ${r - l}x${b - t} (was ${orr - ol}x${ob - ot})")
        }
        view.start()

        // Clock & Battery option (asat-parts 1e).
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                asat.state.collect { s -> clock?.visibility = if (s.opts.clock && !wide) View.VISIBLE else View.GONE }
            }
        }
    }

    // ── Controller ────────────────────────────────────────────────────────
    // Caught here, before the WebView: otherwise Android turns unhandled pad buttons into
    // Back / focus navigation.

    override fun dispatchKeyEvent(event: KeyEvent): Boolean =
        pad.onKey(event) || super.dispatchKeyEvent(event)

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean =
        pad.onMotion(event) || super.dispatchGenericMotionEvent(event)

    // ── Lifecycle ─────────────────────────────────────────────────────────

    override fun onResume() {
        super.onResume()
        hideSystemBars()
        webView?.onResume()
        webView?.evaluateJavascript("window.nw && nw.Window.get().dispatchEvent(new Event('restore'));", null)
        showCompanion()
        handler.removeCallbacks(tickClock)
        tickClock.run()
        // In-game on Steam while the game is on screen; once online, send unlocks made offline.
        gameDir?.let { dir ->
            SteamPresence.start(Game.at(dir) ?: Game.ISAT, onOnline = {
                val local = AchievementList.localAchievements(dir)
                if (local.any { it !in SteamAccount.state.value.onSteam }) SteamAccount.sync(local)
            })
        }
    }

    override fun onPause() {
        handler.removeCallbacks(tickClock)
        pad.reset()
        SteamPresence.stop()
        webView?.evaluateJavascript("window.nw && nw.Window.get().dispatchEvent(new Event('minimize'));", null)
        webView?.onPause()
        companion?.dismiss()
        companion = null
        // Steam Cloud saves: leaving the game sends saves that changed (upload only, no-op otherwise).
        gameDir?.let { SteamAccount.syncSaves(it, full = false) }
        super.onPause()
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        ViewLog.add("app", "config ${newConfig.screenWidthDp}x${newConfig.screenHeightDp}dp density ${newConfig.densityDpi} orientation ${newConfig.orientation} display ${display?.displayId}")
    }

    override fun onDestroy() {
        if (current === this) current = null
        dropWebView()
        super.onDestroy()
    }

    private fun dropWebView() {
        webView?.let {
            (it.parent as? ViewGroup)?.removeView(it)
            it.destroy()
        }
        webView = null
    }

    /** The game page died: say so, and offer to start it again, instead of closing without a word. */
    private fun onGameGone(crashed: Boolean) {
        ViewLog.add("app", "game page gone, crashed=$crashed")
        dropWebView()
        pad.reset()
        if (isFinishing || isDestroyed) return
        val dialog = AlertDialog.Builder(this)
            .setTitle("The game stopped")
            .setMessage("It crashed or ran out of memory. Restart to continue from your last save.")
            .setPositiveButton("Restart") { _, _ -> recreate() }
            .setNegativeButton("Quit") { _, _ -> finishAndRemoveTask() }
            .setNeutralButton("Report a problem", null)
            .setCancelable(false)
            .show()
        // Set here, not above: a button set there closes the message, and Restart is still needed after sharing.
        // Not greyed out meanwhile: that would hand the controller's focus to Quit.
        var report: kotlinx.coroutines.Job? = null
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
            if (report?.isActive != true) report = lifecycleScope.launch { ProblemReport.share(this@GameActivity) }
        }
    }

    /** The display for the companion, null on a device with one screen. */
    private fun companionDisplay(): android.view.Display? {
        val myDisplay = display?.displayId
        return getSystemService(DisplayManager::class.java)
            .getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)
            .firstOrNull { it.displayId != myDisplay }
    }

    private fun oneScreenLayout(): OneScreenLayout {
        val b = windowManager.currentWindowMetrics.bounds
        return OneScreenLayout.of(maxOf(b.width(), b.height()), minOf(b.width(), b.height()))
    }

    /** Select: the backlog on the 2nd screen. One screen: the panel, or beside a battle the backlog in it. */
    private fun onSelect() {
        val one = oneScreen
        val s = asat.state.value
        when {
            one != null && !s.opts.sidePanel -> {}
            one == null || (one.beside && s.inBattle) -> backlogOpen.value = !backlogOpen.value
            s.inGame -> panel.toggle()
        }
    }

    private fun showCompanion() {
        if (companion != null) return
        val target = companionDisplay()
        val one = if (target == null) oneScreen ?: oneScreenLayout() else null
        if (one != oneScreen) {
            // A 2nd screen came or went while the game was away.
            oneScreen = one
            backlogOpen.value = false
            asat.oneScreenMode = one?.mode ?: 0
            webView?.evaluateJavascript("window.asat && asat.setOneScreen && asat.setOneScreen(${asat.oneScreenMode})", null)
        }
        if (one == null) removePanel() else if (panelView != null) return
        // Taps on the 2nd screen call into asat-parts on the game page (main thread, like the game).
        val run: (String) -> Unit = { js -> webView?.evaluateJavascript("window.asat && $js", null) }
        if (target == null) {
            if (one != null) addPanel(one, run)
            return
        }
        companion = CompanionPresentation(this, target, asat.state, asat.map, asat.backlog, asat.pockets, asat.used, backlogOpen, run).also { it.show() }
    }

    private fun addPanel(one: OneScreenLayout, run: (String) -> Unit) {
        val view = ComposeView(this)
        view.setContent {
            OneScreenCompanion(
                one, asat.state, panel, badgeRoom,
                onShift = { game, side ->
                    webView?.translationX = -game
                    badge.translationX = -side
                    // The clock's side bar is gone while the picture sits at the left edge.
                    clock?.alpha = 1f - game / (one.pane / 2f)
                },
                onBattleEnd = { backlogOpen.value = false },
            ) {
                CompanionScreen(asat.state, asat.map, asat.backlog, asat.pockets, asat.used, backlogOpen, run, panel.tab)
            }
        }
        // Swipes at the right edge are ours, not Android's Back (as in CompanionPresentation).
        view.addOnLayoutChangeListener { v, l, t, r, b, _, _, _, _ ->
            val edge = (48 * v.resources.displayMetrics.density).toInt()
            v.systemGestureExclusionRects = listOf(android.graphics.Rect(r - l - edge, 0, r - l, b - t))
        }
        panelView = view
        // Under the speed badge, which stays in the panel's corner during a battle.
        root.addView(view, root.indexOfChild(badge), ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    private fun removePanel() {
        root.removeView(panelView ?: return)
        panelView = null
        webView?.translationX = 0f
        badge.translationX = 0f
        clock?.alpha = 1f
    }

    // ── Side bar clock (comfort item) ─────────────────────────────────────
    // The 816×624 picture leaves ~254 px black bars at the sides of the 1080p screen; clock and
    // battery sit at the bottom of the left one, in the game's own font, quiet grey.

    private fun sidebarClock(gameDir: String) = TextView(this).apply {
        visibility = View.GONE // shown once the Clock option says so
        textSize = 15f
        setTextColor(0xFF9A9A9A.toInt())
        setLineSpacing(6f, 1f)
        typeface = runCatching {
            java.io.File(gameDir, "fonts/VCR_OSD_MONO_1.001.ttf").takeIf { it.isFile }
                ?.let { android.graphics.Typeface.createFromFile(it) }
        }.getOrNull() ?: android.graphics.Typeface.MONOSPACE
    }

    private fun updateClock() {
        val view = clock ?: return
        val h24 = android.text.format.DateFormat.is24HourFormat(this)
        val time = java.text.SimpleDateFormat(if (h24) "HH:mm" else "h:mm a", java.util.Locale.getDefault()).format(java.util.Date())
        val bm = getSystemService(android.os.BatteryManager::class.java)
        val pct = bm?.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
        val charging = bm?.isCharging == true
        view.text = if (pct >= 0) "$time\n$pct%" + (if (charging) " +" else "") else time
    }

    // ── Rumble (asat-parts 3f) ───────────────────────────────────────────────
    // The Thor's motor is Android's default vibrator (amplitude control; Omori Dual Space
    // finding). Game usage, so the system's media vibration intensity applies.
    private val vibrator by lazy {
        getSystemService(android.os.VibratorManager::class.java)?.defaultVibrator
    }
    private val rumbleAttrs = android.media.AudioAttributes.Builder()
        .setUsage(android.media.AudioAttributes.USAGE_GAME)
        .build()

    private fun rumble(ms: Int, amplitude: Int) {
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        val amp = if (v.hasAmplitudeControl()) amplitude else android.os.VibrationEffect.DEFAULT_AMPLITUDE
        @Suppress("DEPRECATION")
        v.vibrate(android.os.VibrationEffect.createOneShot(ms.toLong(), amp), rumbleAttrs)
    }

    private fun confirmQuit() {
        AlertDialog.Builder(this)
            .setTitle("Quit ${Prefs(this).game.title}?")
            .setMessage("Unsaved progress is lost.")
            .setPositiveButton("Quit") { _, _ -> finishAndRemoveTask() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun hideSystemBars() {
        WindowCompat.getInsetsController(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }
}
