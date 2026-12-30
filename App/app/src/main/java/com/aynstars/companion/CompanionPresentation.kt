package com.aynstars.companion

import android.app.Presentation
import android.graphics.Rect
import android.os.Bundle
import android.view.Display
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject

/**
 * The bottom screen. Owned by GameActivity, so it lives exactly as long as the game is in the
 * foreground. Contexts: BATTLE (matchups, timeline, touch commands), EXPLORE (MAP / PARTY
 * tabs), QUIET (title screen and scenes the game plays by itself).
 * [run] evaluates a call into asat-parts on the game page.
 */
class CompanionPresentation(
    private val activity: ComponentActivity,
    display: Display,
    private val state: StateFlow<GameState>,
    private val map: StateFlow<MapLayout?>,
    private val backlog: StateFlow<List<Line>>,
    private val pockets: StateFlow<List<PocketCat>>,
    private val used: StateFlow<PocketUse?>,
    private val backlogOpen: MutableStateFlow<Boolean>,
    private val run: (String) -> Unit,
) : Presentation(activity, display) {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val view = ComposeView(context).apply {
            setViewTreeLifecycleOwner(activity)
            setViewTreeSavedStateRegistryOwner(activity)
            setContent {
                ProvideTextStyle(LocalTextStyle.current.copy(color = Ink, fontFamily = GameAssets.font ?: FontFamily.Monospace)) {
                    CompanionScreen(state, map, backlog, pockets, used, backlogOpen, run)
                }
            }
        }
        setContentView(view)
        // Edge swipes on this screen are tab swipes, not system Back: ask Android to leave both
        // side edges to the app. Android honours at most 200 dp per edge by default (the
        // bottom-most part of the rect); raising window_manager/system_gesture_exclusion_limit_dp
        // on the device lets it cover the whole height.
        view.addOnLayoutChangeListener { v, l, t, r, b, _, _, _, _ ->
            val edge = (48 * v.resources.displayMetrics.density).toInt()
            val w = r - l
            val h = b - t
            v.systemGestureExclusionRects = listOf(Rect(0, 0, edge, h), Rect(w - edge, 0, w, h))
        }
    }

    // Touching the bottom screen moves Android's input focus to this display. Hand the
    // controller (and Back) to the game activity so it keeps working after a tap here; the
    // system back gesture (virtual-keyboard BACK) is dropped (Omori Dual Space finding).
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK && event.deviceId == KeyCharacterMap.VIRTUAL_KEYBOARD) return true
        return activity.dispatchKeyEvent(event)
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean =
        activity.dispatchGenericMotionEvent(event) || super.dispatchGenericMotionEvent(event)
}

private enum class Context { BACKLOG, QUIET, SCENE_DIALOGUE, BATTLE, EXPLORE }
/** LOG (the dialogue backlog) is only a tab on one screen, where SELECT opens the panel. */
internal enum class Tab(val label: String) { MAP("MAP"), PARTY("PARTY"), POCKET("POCKET"), LOG("LOG") }

/** [oneScreenTab]: the panel's tab on a device with one screen (OneScreen.kt), kept while it's closed. */
@Composable
internal fun CompanionScreen(
    stateFlow: StateFlow<GameState>,
    mapFlow: StateFlow<MapLayout?>,
    backlogFlow: StateFlow<List<Line>>,
    pocketsFlow: StateFlow<List<PocketCat>>,
    usedFlow: StateFlow<PocketUse?>,
    backlogOpen: MutableStateFlow<Boolean>,
    run: (String) -> Unit,
    oneScreenTab: androidx.compose.runtime.MutableState<Tab>? = null,
) {
    val narrow = oneScreenTab != null
    val s by stateFlow.collectAsState()
    val pockets by pocketsFlow.collectAsState()
    val used by usedFlow.collectAsState()
    val map by mapFlow.collectAsState()
    val lines by backlogFlow.collectAsState()
    val showBacklog by backlogOpen.collectAsState()

    // Story scenes: quiet after the scene has run 1.2 s, back 0.8 s after it ends, so short
    // events don't flash the screen.
    var quietStory by remember { mutableStateOf(false) }
    LaunchedEffect(s.story) {
        delay(if (s.story) 1200 else 800)
        quietStory = s.story
    }
    // A battle starting closes the dialogue backlog (player, 2026-12-10: it stayed open, so the
    // screen's switch to the battle went unnoticed). Select still opens it during the battle.
    LaunchedEffect(s.inBattle) { if (s.inBattle) backlogOpen.value = false }
    val battle = s.battle
    // During Scenes (OPTIONS): 0 MAP keeps the map, 1 STAR, 2 DIALOGUE (the scene's lines so far).
    // On one screen the panel steps aside for a scene; opened during one it's for the LOG.
    val scene = quietStory && s.opts.scenes != 0 && !narrow
    val context = when {
        showBacklog -> Context.BACKLOG
        battle != null -> Context.BATTLE
        !s.inGame || s.inBattle -> Context.QUIET // inBattle without data: battle still loading
        scene && s.opts.scenes == 2 -> Context.SCENE_DIALOGUE
        scene -> Context.QUIET
        else -> Context.EXPLORE
    }
    val tabState: androidx.compose.runtime.MutableState<Tab> = oneScreenTab ?: rememberSaveable { mutableStateOf(Tab.MAP) }
    var tab by tabState
    // PARTY: the member whose page is open (actorId, 0 = the cards). Back to the cards when
    // another tab is picked.
    var partyOpen by rememberSaveable { mutableStateOf(0) }
    LaunchedEffect(tab) { if (tab != Tab.PARTY) partyOpen = 0 }

    // Dim When Idle (OPTIONS → Thor): no activity for that many minutes → this screen goes dark
    // (Omori Dual Space's). Activity = a touch here or any button in the game (s.activeAt). Not in
    // battle or the backlog, where the player uses it. A new context or an unlock card wakes it;
    // a touch wakes it without reaching what's underneath.
    var lastTouch by remember { mutableStateOf(System.currentTimeMillis()) }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(s.dimIdle) {
        while (s.dimIdle > 0) { now = System.currentTimeMillis(); delay(1000) }
    }
    LaunchedEffect(context, s.achUnlock?.seq) { lastTouch = System.currentTimeMillis() }
    val dimmed = !narrow && s.dimIdle > 0 && context != Context.BATTLE && context != Context.BACKLOG &&
        now - maxOf(lastTouch, s.activeAt) > s.dimIdle * 60_000L
    val dimAlpha by animateFloatAsState(if (dimmed) DIM_ALPHA else 0f, tween(if (dimmed) 1500 else 200), label = "dim")

    Box(
        Modifier.fillMaxSize().background(Night).pointerInput(dimmed) {
            awaitPointerEventScope {
                while (true) {
                    val e = awaitPointerEvent(PointerEventPass.Initial)
                    lastTouch = System.currentTimeMillis()
                    now = lastTouch
                    if (dimmed) e.changes.forEach { it.consume() }
                }
            }
        },
    ) {
        StarField(alpha = if (context == Context.QUIET) 1f else 0.5f, moving = context == Context.QUIET && !dimmed)
        AnimatedContent(
            targetState = context,
            transitionSpec = { fadeIn(tween(350)) togetherWith fadeOut(tween(350)) },
            label = "context",
        ) { c ->
            when (c) {
                Context.QUIET -> QuietScreen()
                Context.BACKLOG -> DialogueScreen(lines, "DIALOGUE", close = { backlogOpen.value = false })
                Context.SCENE_DIALOGUE -> DialogueScreen(lines, null, null)
                Context.BATTLE -> if (battle != null) BattleScreen(
                    battle,
                    tapRow = { kind, i -> run("asat.tapRow(${JSONObject.quote(kind)}, $i)") },
                    back = { run("asat.tapBack()") },
                ) else QuietScreen()
                Context.EXPLORE -> ExploreTabs(if (narrow) Tab.entries else Tab.entries - Tab.LOG, tab, { tab = it }, tab == Tab.PARTY && s.party.any { it.actorId == partyOpen }, { step ->
                    val i = s.party.indexOfFirst { it.actorId == partyOpen }
                    if (i >= 0) partyOpen = s.party[(i + step + s.party.size) % s.party.size].actorId
                }) { t ->
                    when (t) {
                        Tab.MAP -> Panel(Modifier.fillMaxSize(), padding = 4.dp) { MapPanel(map?.takeIf { it.id == s.mapId }, s.player, if (s.opts.markers) s.marks else emptyList()) }
                        Tab.PARTY -> PartyPanel(
                            s, partyOpen, { partyOpen = it },
                            preview = { a, slot, k, id -> run("asat.previewEquip($a, $slot, ${JSONObject.quote(k)}, $id)") },
                            equip = { a, slot, k, id -> run("asat.equip($a, $slot, ${JSONObject.quote(k)}, $id)") },
                        )
                        Tab.POCKET -> PocketPanel(pockets, s.party, s.canGear, used) { id, actor -> run("asat.useItem($id, $actor)") }
                        Tab.LOG -> DialogueScreen(lines, null, null, all = true)
                    }
                }
            }
        }
        // A fresh unlock: a card over whatever shows (the game sends it for 8 s).
        val u = s.achUnlock
        if (u != null && !narrow) androidx.compose.runtime.key(u.seq) { AchievementCard(u) }
        if (dimAlpha > 0f) Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black.copy(alpha = dimAlpha)))
    }
}

/**
 * MAP / PARTY / POCKET with swipes (player, 0.1.36) and their animation (0.1.37, player's pick
 * "slight follow + slide"): while the finger moves sideways the page follows it a little
 * (a third of the drag, at most 48 dp; at the first / last tab only a hint of it). Let go past
 * 120 px and the next tab slides in from that side with a fade (Omori's launcher style); else
 * the page springs back. The ✦ glides to the new tab name. The map's own drag consumes its
 * moves first, so on MAP a drag still moves the map; a swipe on the tab row switches there.
 * While a member's page is open on PARTY ([pager]), a swipe flips members like ◂ ▸ instead
 * (player, 0.2.0): left = next member, right = previous. (0.1.39 did this for the game's
 * Profile; the player meant this page. Profile now takes swipes on the top screen, asat-parts.)
 */
@Composable
private fun ExploreTabs(tabs: List<Tab>, tab: Tab, onTab: (Tab) -> Unit, pager: Boolean, onPage: (Int) -> Unit, page: @Composable (Tab) -> Unit) {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val density = androidx.compose.ui.platform.LocalDensity.current
    val maxShift = with(density) { 48.dp.toPx() }
    val shift = remember { androidx.compose.animation.core.Animatable(0f) }
    val current by androidx.compose.runtime.rememberUpdatedState(tab)
    val switchTo by androidx.compose.runtime.rememberUpdatedState(onTab)
    val paging by androidx.compose.runtime.rememberUpdatedState(pager)
    val turnPage by androidx.compose.runtime.rememberUpdatedState(onPage)
    val springBack = { scope.launch { shift.animateTo(0f, androidx.compose.animation.core.spring(dampingRatio = 0.75f, stiffness = 500f)) } }
    Column(
        Modifier.fillMaxSize().pointerInput(Unit) {
            // A member's page open: a sideways swipe anywhere flips members. Read before the
            // children see it (Initial pass), so a scrolling list or button doesn't take it.
            awaitPointerEventScope { while (true) {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                if (!paging) continue
                var dx = 0f
                var dy = 0f
                var swiping = false
                while (true) {
                    val c = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                    if (!c.pressed) break
                    val d = c.position - c.previousPosition
                    dx += d.x
                    dy += d.y
                    if (!swiping && kotlin.math.abs(dx) > viewConfiguration.touchSlop && kotlin.math.abs(dx) > kotlin.math.abs(dy)) swiping = true
                    if (swiping) {
                        c.consume()
                        val v = (dx * 0.33f).coerceIn(-maxShift, maxShift)
                        scope.launch { shift.snapTo(v) }
                    }
                }
                if (swiping) {
                    if (dx < -120f) turnPage(1) else if (dx > 120f) turnPage(-1)
                    springBack()
                }
            } }
        }.pointerInput(Unit) {
            var drag = 0f
            detectHorizontalDragGestures(
                onDragStart = { drag = 0f },
                onDragEnd = {
                    val step = when { drag < -120f -> 1; drag > 120f -> -1; else -> 0 }
                    val next = (current.ordinal + step).coerceIn(0, tabs.lastIndex)
                    if (!paging && next != current.ordinal) switchTo(tabs[next])
                    springBack()
                },
                onDragCancel = { springBack() },
                onHorizontalDrag = { change, d ->
                    change.consume()
                    drag += d
                    val edge = !paging && ((drag > 0 && current.ordinal == 0) || (drag < 0 && current.ordinal == tabs.lastIndex))
                    val v = (drag * if (edge) 0.1f else 0.33f).coerceIn(-maxShift, maxShift)
                    scope.launch { shift.snapTo(v) }
                },
            )
        }.padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // Tab row: each name keeps room for the ✦ in front; one ✦ glides between them.
        val starX = remember { androidx.compose.runtime.mutableStateMapOf<Tab, Float>() }
        val target = starX[tab]
        val glide = remember { androidx.compose.animation.core.Animatable(0f) }
        var placed by remember { mutableStateOf(false) }
        LaunchedEffect(target) {
            if (target == null) return@LaunchedEffect
            if (!placed) { glide.snapTo(target); placed = true }
            else glide.animateTo(target, androidx.compose.animation.core.spring(dampingRatio = 0.8f, stiffness = 400f))
        }
        Box {
            Row(verticalAlignment = Alignment.CenterVertically) {
                for (t in tabs) {
                    val color by androidx.compose.animation.animateColorAsState(if (t == tab) Ink else Dim, tween(250), label = "tab")
                    Text(
                        "  " + t.label, color = color, fontSize = 15.sp, maxLines = 1,
                        modifier = Modifier
                            .onGloballyPositioned { starX[t] = it.positionInParent().x }
                            .clickable { onTab(t) }.padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
                Spacer(Modifier.weight(1f))
            }
            if (target != null) Text(
                "✦", color = Ink, fontSize = 15.sp,
                modifier = Modifier.offset { androidx.compose.ui.unit.IntOffset(glide.value.toInt(), 0) }.padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }
        Box(
            Modifier.fillMaxWidth().weight(1f).graphicsLayer {
                translationX = shift.value
                alpha = 1f - 0.2f * (kotlin.math.abs(shift.value) / maxShift)
            },
        ) {
            AnimatedContent(
                targetState = tab,
                transitionSpec = {
                    val dir = if (targetState.ordinal > initialState.ordinal) 1 else -1
                    (fadeIn(tween(260, delayMillis = 60)) + androidx.compose.animation.slideInHorizontally(tween(260, delayMillis = 60)) { w -> dir * w / 10 }) togetherWith
                        (fadeOut(tween(140)) + androidx.compose.animation.slideOutHorizontally(tween(140)) { w -> -dir * w / 10 })
                },
                label = "tab",
            ) { t -> Box(Modifier.fillMaxSize()) { page(t) } }
        }
    }
}

/** Dim When Idle: how dark the screen gets (not fully black, so it still looks on). */
private const val DIM_ALPHA = 0.85f

/** Calm screen: title, and scenes the game plays by itself (comfort item). */
@Composable
private fun QuietScreen() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("✦", fontSize = 54.sp, color = Ink.copy(alpha = 0.85f))
            Spacer(Modifier.height(10.dp))
            Text("IN STARS AND TIME", fontSize = 14.sp, color = Dim, letterSpacing = 4.sp)
            Spacer(Modifier.width(1.dp))
        }
    }
}
