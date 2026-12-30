package com.aynstars.companion

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.roundToInt

/**
 * The companion on a device with one screen (Omori Dual Space's design). The Thor never uses
 * this: with a 2nd display the companion is a Presentation there (CompanionPresentation).
 *  - Walking: a panel slides in over the right side of the game (SELECT, or the handle at the
 *    edge). It steps aside for messages, scenes and the game's own menus, and comes back.
 *  - Battle: the game moves to the left and the companion fills the room beside it.
 *  - Side Panel OFF (the game's OPTIONS): only the game, full screen; unlocks still show.
 */

/** True inside the narrow panel: pages stack what sits side by side on the Thor's 2nd screen. */
val LocalNarrow = staticCompositionLocalOf { false }

/**
 * Where everything goes on one screen.
 * [pane] = the panel's width in px; [beside] = there is room for it next to a battle.
 */
data class OneScreenLayout(val pane: Int, val beside: Boolean) {
    /** What asat.setOneScreen takes (asat-parts/02-view.js). */
    val mode get() = if (beside) 1 else 2

    companion object {
        /** The panel is laid out this wide (dp), whatever the screen's own density. */
        const val PANE_DP = 320f

        fun of(width: Int, height: Int): OneScreenLayout {
            // The 816×624 picture at full height (asat-scale). With the widescreen mod a battle
            // sits in a frame of about the same width in the middle, so the same sum holds.
            val room = width - (816 * minOf(width / 816f, height / 624f)).roundToInt()
            return if (room >= width / 4) OneScreenLayout(minOf(room, width / 2), true)
            else OneScreenLayout((width * 0.36f).roundToInt(), false)
        }
    }
}

/** Whether the player wants the panel ([open]), and whether it made room for the game ([aside]). */
class PanelState {
    val open = MutableStateFlow(false)
    val aside = MutableStateFlow(false)
    /** The tab the panel shows, kept while it's closed. */
    internal val tab = mutableStateOf(Tab.MAP)

    fun toggle() {
        if (open.value && !aside.value) open.value = false
        else {
            aside.value = false
            open.value = true
        }
    }
}

/**
 * Drawn over the whole game; only the panel and its handle take touches.
 * [badgeRoom]: px the speed badge takes at the top right (0 = hidden): it stays in the panel's
 * corner during a battle, so the page starts below it.
 * [onShift]: how far the game and the speed badge have to move to the left (px).
 */
@Composable
internal fun OneScreenCompanion(
    layout: OneScreenLayout,
    stateFlow: StateFlow<GameState>,
    panel: PanelState,
    badgeRoom: StateFlow<Int>,
    onShift: (game: Float, badge: Float) -> Unit,
    onBattleEnd: () -> Unit,
    content: @Composable () -> Unit,
) {
    val s by stateFlow.collectAsState()
    val open by panel.open.collectAsState()
    val aside by panel.aside.collectAsState()
    val badge by badgeRoom.collectAsState()
    // canGear: on the map with no event, message or transfer going on (asat.canChangeGear).
    val free = s.canGear && s.opts.sidePanel
    // Steps aside once the game needs the screen (a short wait, so a door or a one-frame event
    // doesn't make it flap), and is back as soon as the player can walk. Opened during a message
    // (to read back the log) it stays: only a panel that was already open steps aside.
    LaunchedEffect(free, s.inBattle) {
        if (free || s.inBattle) panel.aside.value = false
        else if (panel.open.value) {
            delay(ASIDE_MS)
            panel.aside.value = true
        }
    }
    LaunchedEffect(s.inBattle) { if (!s.inBattle) onBattleEnd() }
    val beside = s.inBattle && layout.beside && s.opts.sidePanel
    val shown = beside || (open && !aside && s.inGame && s.opts.sidePanel)

    val slide by animateFloatAsState(if (shown) 1f else 0f, tween(220), label = "panel")
    val shift by animateFloatAsState(if (beside) 1f else 0f, tween(220), label = "game")
    // Follows the animations themselves, not new game state (Omori Dual Space: with a SideEffect
    // the picture stayed under the panel until the next state came in).
    LaunchedEffect(layout) {
        snapshotFlow { shift to slide }.collect { (game, side) ->
            onShift(layout.pane / 2f * game, layout.pane * side * (1f - game))
        }
    }

    val pane = Density(layout.pane / OneScreenLayout.PANE_DP, 1f)
    CompositionLocalProvider(LocalDensity provides pane, LocalNarrow provides true) {
        ProvideTextStyle(LocalTextStyle.current.copy(color = Ink, fontFamily = GameAssets.font ?: FontFamily.Monospace)) {
            Box(Modifier.fillMaxSize()) {
                if (slide > 0f) Box(
                    Modifier
                        .align(Alignment.CenterEnd)
                        .offset { IntOffset((layout.pane * (1f - slide)).roundToInt(), 0) }
                        .width(OneScreenLayout.PANE_DP.dp)
                        .fillMaxHeight()
                        .background(Night)
                        // Touches between the panel's own buttons stay off the game underneath.
                        .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }
                        .padding(top = if (beside) (badge / pane.density).dp else 0.dp),
                ) { content() }
                // The handle: at the screen's edge while the player can walk, on the panel's edge
                // while it's open.
                val handle by animateFloatAsState(
                    if (beside) 0f else if (shown) 1f else if (free) 0.6f else 0f, tween(220), label = "handle",
                )
                if (handle > 0f) Box(
                    Modifier
                        .align(Alignment.CenterEnd)
                        .offset { IntOffset(-(layout.pane * slide).roundToInt(), 0) }
                        .alpha(handle)
                        .size(width = 28.dp, height = 60.dp)
                        .background(Night)
                        .border(2.dp, Ink)
                        .clickable(remember { MutableInteractionSource() }, indication = null) { panel.toggle() },
                    contentAlignment = Alignment.Center,
                ) { Text(if (shown) "▸" else "◂", fontSize = 18.sp) }
                // A fresh unlock: over the game at the top right, like the 2nd screen shows it.
                s.achUnlock?.let { u ->
                    Box(Modifier.align(Alignment.TopEnd).width(OneScreenLayout.PANE_DP.dp).fillMaxHeight()) {
                        key(u.seq) { AchievementCard(u) }
                    }
                }
            }
        }
    }
}

private const val ASIDE_MS = 350L
