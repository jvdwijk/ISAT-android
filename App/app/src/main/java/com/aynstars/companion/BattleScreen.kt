package com.aynstars.companion

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Battle on the 2nd screen, laid out like the game's own battle menu (0.0.24, player 2026-12-13:
 * "Down selected Rock III but I expected Scissors III"): the turn timeline, the command row
 * (4 across), and the skill / item list in the game's 2 columns, so the D-pad moves the same
 * way on both screens. The top screen hides its lists (asat-parts "asat-battle-lists") and keeps the
 * description bar. No weak spots or damage rates: the game wants you to read those from a foe's
 * look. Targets are still picked on the top screen (the list here just follows along).
 * The prologue's commands are one column (up / down), so there they are a list here too.
 */
@Composable
fun BattleScreen(b: Battle, tapRow: (String, Int) -> Unit, back: () -> Unit) {
    val input = b.input
    // The acting member's command row, kept while they're in a list, like the game's top row.
    var commands by remember { mutableStateOf<Input?>(null) }
    if (input?.kind == "command") commands = input
    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Timeline(b.order)
        if (input == null) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Text("✦", color = Dim, fontSize = 28.sp)
            }
            return@Column
        }
        val inList = input.kind == "skill" || input.kind == "item"
        val row = commands?.takeIf { input.kind == "command" || (inList && it.actor == input.actor) }
        // One column: the live list below; no row above a skill list, it would read as left / right.
        val column = input.kind == "command" && input.cols == 1
        if (row != null && row.cols > 1) CommandRow(row, live = input.kind == "command", tapRow)
        if (column) {
            Grid(input, tapRow, Modifier.weight(1f))
        } else if (input.kind != "command") {
            Text(
                (if (input.actor.isNotEmpty() && input.kind != "party") input.actor.uppercase() + " · " else "") + kindTitle(input.kind),
                color = Dim, fontSize = 13.sp, maxLines = 1,
            )
            // No description here (player, 2026-12-13: it hid the 5th skill): the top screen's
            // description bar shows it.
            Grid(input, tapRow, Modifier.weight(1f))
        } else {
            Spacer(Modifier.weight(1f))
        }
        if (input.canBack) {
            GameWindow(Modifier.fillMaxWidth().height(62.dp).clickable(onClick = back)) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("BACK", fontSize = 17.sp) }
            }
        }
    }
}

/**
 * The game's window frame (player, 2026-12-13: "mimic the top screen a bit more"): a thick and
 * a thin line with a small ✦ on each corner, black inside.
 */
@Composable
internal fun GameWindow(modifier: Modifier = Modifier, alpha: Float = 1f, content: @Composable () -> Unit) {
    val line = Ink.copy(alpha = alpha)
    Box(modifier) {
        Box(
            Modifier.matchParentSize().padding(4.dp).background(Night)
                .border(2.dp, line).padding(4.dp).border(1.dp, line.copy(alpha = alpha * 0.6f)),
        )
        Box(Modifier.padding(12.dp)) { content() }
        Corners(color = line, size = 12.sp, inset = (-1).dp)
    }
}

/** A ✦ on each corner of the parent box, like the game's frames and its cursor. */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.Corners(color: androidx.compose.ui.graphics.Color, size: androidx.compose.ui.unit.TextUnit, inset: androidx.compose.ui.unit.Dp) {
    for (a in listOf(Alignment.TopStart, Alignment.TopEnd, Alignment.BottomStart, Alignment.BottomEnd)) {
        Text("✦", color = color, fontSize = size, lineHeight = size, modifier = Modifier.align(a).padding(inset.coerceAtLeast(0.dp)))
    }
}

/** The game's cursor: a white outline with a ✦ on each corner, around the highlighted entry. */
@Composable
internal fun Cursor(on: Boolean, modifier: Modifier, onClick: (() -> Unit)?, pad: androidx.compose.ui.unit.Dp = 16.dp, content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit) {
    Box(modifier.then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)) {
        if (on) {
            Box(Modifier.matchParentSize().padding(5.dp).border(2.dp, Ink))
            Corners(color = Ink, size = 11.sp, inset = 0.dp)
        }
        Box(Modifier.matchParentSize().padding(horizontal = pad), content = content)
    }
}

/** The game's command row, 4 across in one window. Only live (tappable) while the game asks for it. */
@Composable
private fun CommandRow(c: Input, live: Boolean, tapRow: (String, Int) -> Unit) {
    GameWindow(Modifier.fillMaxWidth(), alpha = if (live) 1f else 0.5f) {
        Row(Modifier.fillMaxWidth()) {
            for ((i, r) in c.rows.withIndex()) {
                val sel = i == c.index
                val color = when { !r.on -> Faint; live || sel -> Ink; else -> Dim }
                Cursor(sel, Modifier.weight(1f).height(if (live) 76.dp else 52.dp), if (live) ({ tapRow(c.kind, i) }) else null, pad = if (LocalNarrow.current) 2.dp else 6.dp) {
                    // The narrow panel: the icon above the word, still 4 across like the D-pad goes.
                    if (LocalNarrow.current) Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                        r.icon?.let { GameIcon(it, if (live) 24.dp else 16.dp) }
                        Text(r.label, fontSize = if (live) 12.sp else 11.sp, maxLines = 1, color = color)
                    } else Row(Modifier.align(Alignment.Center), verticalAlignment = Alignment.CenterVertically) {
                        r.icon?.let { GameIcon(it, if (live) 24.dp else 20.dp); Spacer(Modifier.width(2.dp)) }
                        Text(
                            r.label, fontSize = if (live) 20.sp else 16.sp, maxLines = 1,
                            color = color,
                        )
                    }
                }
            }
        }
    }
}

/** Rows in the game window's own columns, so a row sits where the D-pad expects it. */
@Composable
private fun Grid(input: Input, tapRow: (String, Int) -> Unit, modifier: Modifier) {
    val state = rememberLazyGridState()
    val narrow = LocalNarrow.current
    LaunchedEffect(input.kind, input.index) {
        if (input.index >= 0 && input.index < input.rows.size) state.animateScrollToItem(maxOf(0, input.index - input.cols * 2))
    }
    GameWindow(modifier.fillMaxWidth()) { Box(Modifier.fillMaxSize()) {
        LazyVerticalGrid(GridCells.Fixed(input.cols), Modifier.fillMaxSize(), state = state) {
            itemsIndexed(input.rows) { i, r ->
                // An empty row still takes its cell: the columns must line up with the game's.
                if (r.label.isEmpty()) { Spacer(Modifier.height(66.dp)); return@itemsIndexed }
                Cursor(i == input.index, Modifier.fillMaxWidth().height(66.dp), { tapRow(input.kind, i) }, pad = if (narrow) 9.dp else 12.dp) {
                    Row(Modifier.align(Alignment.CenterStart), verticalAlignment = Alignment.CenterVertically) {
                        r.icon?.let { GameIcon(it, if (narrow) 20.dp else 24.dp); Spacer(Modifier.width(if (narrow) 4.dp else 6.dp)) }
                        Text(r.label, color = if (r.on) Ink else Faint, fontSize = if (narrow) 13.sp else 17.sp, maxLines = if (narrow) 2 else 1,
                            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        r.count?.let { Text("  ×$it", color = Dim, fontSize = 14.sp) }
                    }
                }
            }
        }
        MoreEdges(state, fade = Night)
    } }
}

/**
 * One round only (player, 2026-12-10: the repeating names looked odd): turns until the first one
 * comes round again, then ↻. Someone fast enough to act twice in that round still shows twice.
 */
internal fun oneRound(order: List<Turn>): Pair<List<Turn>, Boolean> {
    if (order.isEmpty()) return order to false
    val first = order[0].name to order[0].kind
    val end = (1 until order.size).firstOrNull { order[it].name to order[it].kind == first } ?: return order to false
    return order.subList(0, end) to true
}

/** One line that scrolls when it is too long; in the narrow panel it wraps, so every turn is in sight. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Timeline(order: List<Turn>) {
    val (round, repeats) = oneRound(order)
    if (LocalNarrow.current) {
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) { Turns(round, repeats) }
    } else {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) { Turns(round, repeats) }
    }
}

/** Each arrow is one piece with the name after it, so a wrapped line never ends on a loose arrow. */
@Composable
private fun Turns(round: List<Turn>, repeats: Boolean) {
    Text("TURNS", color = Dim, fontSize = 12.sp, modifier = Modifier.padding(top = 3.dp, end = 2.dp))
    for ((i, t) in round.withIndex()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (i > 0) Text("›", color = Faint, fontSize = 12.sp)
            val foe = t.kind == "enemy"
            Box(
                Modifier
                    .background(if (t.now) Ink else Night)
                    .border(1.dp, if (foe) Bad.copy(alpha = 0.8f) else Ink.copy(alpha = 0.7f))
                    .padding(horizontal = 5.dp, vertical = 2.dp),
            ) {
                Text(
                    if (foe) t.name else t.name.uppercase(),
                    color = if (t.now) Night else if (foe) Bad else Ink,
                    fontSize = 13.sp, maxLines = 1,
                )
            }
        }
    }
    if (repeats) Text("↻", color = Dim, fontSize = 16.sp)
}

private fun kindTitle(kind: String) = when (kind) {
    "party" -> "CHOOSE"
    "skill" -> "SKILLS"
    "item" -> "ITEMS"
    "enemy" -> "TARGET"
    "actor" -> "WHO?"
    else -> kind.uppercase()
}
