package com.aynstars.companion

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.animateScrollBy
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex

/**
 * Dialogue the player has read (asat-parts 3d), drawn like the game's own message box (player,
 * 2026-12-10: the plain list was hectic; Omori Dual Space's framed boxes read better):
 *  - lines in a row from the same speaker share one box with one name tag (no name repeated
 *    on every line), the portrait beside it;
 *  - top to bottom like reading (player, 2026-12-30; before that the newest was on top): the newest
 *    box at the bottom, white frame; older ones grey and a little dimmer;
 *  - a name whose box runs past the top edge stays there until the next box pushes it out;
 *  - the list follows new lines, unless the player scrolled up; back at the bottom it follows again;
 *  - narration / thoughts (no speaker, no portrait): a box with a faint frame.
 * [title] null = scene view (only the current conversation, no header); otherwise the full
 * backlog with a header and CLOSE. [all] without a title: the full backlog as a tab (one screen).
 */
@Composable
fun DialogueScreen(lines: List<Line>, title: String?, close: (() -> Unit)?, all: Boolean = title != null) {
    val shown = if (!all) {
        val conv = lines.lastOrNull()?.conv
        lines.filter { it.conv == conv }
    } else lines
    val groups = group(shown)
    // The scene view starts over with each conversation, following again.
    val scene = if (all) null else shown.lastOrNull()?.conv
    val list = remember(scene) { LazyListState(groups.lastIndex.coerceAtLeast(0), TO_END) }
    var follow by remember(scene) { mutableStateOf(true) }
    LaunchedEffect(list) {
        var wasMoving = false
        snapshotFlow { list.isScrollInProgress to list.canScrollForward }.collect { (moving, more) ->
            if (moving || wasMoving) follow = !more
            else if (follow && more) list.scrollToItem(list.layoutInfo.totalItemsCount - 1, TO_END)
            wasMoving = moving
        }
    }
    Column(Modifier.fillMaxSize().padding(if (all && title == null) 0.dp else 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (title != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Panel(padding = 8.dp) { Text(title, fontSize = 15.sp) }
                Spacer(Modifier.weight(1f))
                if (close != null) {
                    Panel(onClick = close, padding = 8.dp) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("CLOSE", fontSize = 15.sp)
                            Text("  (SELECT)", fontSize = 11.sp, color = Dim)
                        }
                    }
                }
            }
        }
        if (groups.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(if (!all) "✦" else "Nothing read yet.", color = Dim, fontSize = if (!all) 40.sp else 14.sp)
            }
            return@Column
        }
        Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), state = list, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // Keyed by the box's FIRST line: it stays the same while the speaker adds lines (keying by
            // the last line re-created the box on every new line: a flash, player 2026-12-12).
            items(groups.size, key = { groups[it].lines.first().id }) { i ->
                val g = groups[i]
                val next = groups.getOrNull(i + 1)
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    GroupBox(g, newest = i == groups.lastIndex) {
                        val item = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == i }
                        (-(item?.offset ?: 0)).coerceAtLeast(0)
                    }
                    if (next != null && next.conv != g.conv) Divider()
                }
            }
        }
        // While following, a new line is below the edge for a moment: no "more" flash for that.
        MoreEdges(
            list.canScrollBackward, list.canScrollForward && !follow,
            { list.layoutInfo.viewportSize.height }, { list.animateScrollBy(it) },
        )
        }
    }
}

/** A scroll offset past any box: the list stops at its end. */
private const val TO_END = 1_000_000

/** Consecutive lines from one speaker (same name and portrait set) in one conversation. */
internal class Group(val conv: String, val speaker: String, val face: String, val lines: List<Line>, val self: Boolean = false)

/**
 * Who a face belongs to: a bust's code ("X_mood_1[BUST]"; the prologue puts "mc_" in front, which
 * made everyone there one person, player 2027-01-01), or for a face sheet ("xxx_battle_1#5") the
 * sheet plus its character: two rows of 4 cells each on the battle sheets, one cell each on any other
 * ("xxx_small", five people on one sheet; player, 2027-01-01). So each character gets their own box.
 */
private fun faceSet(face: String): String {
    val cell = face.substringAfter('#', "").toIntOrNull() ?: return face.removePrefix("mc_").substringBefore('[').substringBefore('_').trimEnd('-')
    val sheet = face.substringBefore('#')
    return sheet + "#" + if (sheet.startsWith("xxx_battle")) cell / 8 else cell
}

/** The lines as boxes, oldest first. */
internal fun group(lines: List<Line>): List<Group> {
    val out = ArrayList<Group>()
    var cur = ArrayList<Line>()
    fun flush() {
        if (cur.isEmpty()) return
        val last = cur.last()
        // A group may hold Siffrin's answers too: speaker and portrait come from his own lines.
        val spoken = cur.lastOrNull { !it.choice } ?: last
        out += Group(last.conv, spoken.speaker, spoken.face.ifEmpty { last.face }, cur, cur.any { it.self })
        cur = ArrayList()
    }
    for (l in lines) {
        val p = cur.lastOrNull()
        val sameSpeaker = p != null && p.conv == l.conv && p.speaker == l.speaker && faceSet(p.face) == faceSet(l.face) &&
            (l.speaker.isNotEmpty() || l.face.isNotEmpty()) && !p.choice && !l.choice
        // An answer right after Siffrin's own lines goes into his box, one portrait for both
        // (player, 2026-12-14: the portrait showed twice); so do his lines right after it.
        val intoSelf = p != null && p.conv == l.conv && cur.any { it.self } && (l.choice || l.self)
        if (!sameSpeaker && !intoSelf) flush()
        cur += l
    }
    flush()
    return out
}

/** [hidden]: how many pixels of the box are above the list's top edge; the name tag moves down by that. */
@Composable
private fun GroupBox(g: Group, newest: Boolean, hidden: () -> Int) {
    // (The condition tag strip also lives in asat-parts; this catches answers recorded before 0.0.20.)
    if (g.lines.all { it.choice }) { ChoiceBox(answerText(g.lines.first().text), g.lines.first().face, newest); return }
    // Siffrin's box reads from the right, like his side (player, 2026-12-14).
    val align = if (g.self) TextAlign.End else TextAlign.Start
    val frame = if (newest) Ink else Ink.copy(alpha = 0.45f)
    val text = if (newest) Ink else Ink.copy(alpha = 0.78f)
    val narrow = LocalNarrow.current
    val size = if (narrow) 14.sp else 16.sp
    val leading = if (narrow) 20.sp else 23.sp
    val narration = g.speaker.isEmpty() && g.face.isEmpty()
    // The player character (Siffrin) on the right, portrait and name too (player, 2026-12-14),
    // like the own side of a chat; everyone else on the left.
    val portrait: @Composable () -> Unit = {
        if (g.face.isNotEmpty()) Box(Modifier.background(Night).border(2.dp, frame).padding(2.dp)) { GameFace(g.face, if (narrow) 48.dp else 64.dp) }
    }
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!g.self) portrait()
        var boxHeight by remember { mutableIntStateOf(0) }
        Column(
            Modifier.weight(1f).onSizeChanged { boxHeight = it.height },
            horizontalAlignment = if (g.self) Alignment.End else Alignment.Start,
        ) {
            if (g.speaker.isNotEmpty()) {
                // The name tag: its own small box on the message's top-left, like the game's name box,
                // with the speaker's icon in front when the game drew one there.
                val icon = g.lines.firstOrNull { it.icon > 0 }?.icon ?: 0
                // Moved down, the strip beside the tag covers the lines passing under it and ends in the
                // box's top frame, so it looks the same as a box that isn't cut off.
                Box(
                    Modifier.fillMaxWidth().zIndex(1f).drawWithContent {
                        val tag = this.size
                        val line = 2.dp.toPx()
                        val down = hidden().toFloat().coerceIn(0f, (boxHeight - tag.height - line).coerceAtLeast(0f))
                        translate(top = down) {
                            if (down > 0f) {
                                drawRect(Night, size = Size(tag.width, tag.height + line))
                                drawRect(frame, Offset(0f, tag.height), Size(tag.width, line))
                            }
                            this@drawWithContent.drawContent()
                        }
                    },
                    contentAlignment = if (g.self) Alignment.CenterEnd else Alignment.CenterStart,
                ) {
                    Row(
                        Modifier.padding(start = 8.dp, end = 8.dp).background(Night).border(2.dp, frame)
                            .padding(start = if (icon > 0) 6.dp else 10.dp, end = 10.dp, top = 3.dp, bottom = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (icon > 0) GameIcon(icon, 20.dp)
                        Text(g.speaker.uppercase(), fontSize = 13.sp, color = text, letterSpacing = 1.sp)
                    }
                }
            }
            Column(
                Modifier.fillMaxWidth().background(Night)
                    .border(if (narration) 1.dp else 2.dp, if (narration) Ink.copy(alpha = 0.3f) else frame)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = if (g.self) Alignment.End else Alignment.Start,
            ) {
                for (l in g.lines) {
                    if (l.choice) {
                        // An answer inside Siffrin's box: green, no label or quotes (player, 2026-12-14).
                        Text("▸ " + answerText(l.text), fontSize = size, lineHeight = leading, textAlign = align,
                            color = Good.copy(alpha = if (newest) 1f else 0.78f))
                    } else {
                        Text(l.text, fontSize = size, lineHeight = leading, textAlign = align,
                            color = if (narration) text.copy(alpha = text.alpha * 0.85f) else text)
                    }
                }
            }
        }
        if (g.self) portrait()
    }
}

/**
 * A picked answer as shown: no ALOE condition tag (also stripped in asat-parts; this catches older
 * lines) and no quotes around it (player, 2026-12-14).
 */
private fun answerText(raw: String): String {
    val t = raw.replace(Regex("<<[\\s\\S]*?>>"), "").trim()
    return t.removeSurrounding("\"").removeSurrounding("“", "”").trim()
}

/** The answer the player picked (player, 2026-12-12: the talk that follows is about it): on the right. */
@Composable
private fun ChoiceBox(text: String, face: String, newest: Boolean) {
    // With the portrait the game showed during the choice (Siffrin's, 2026-12-14), on the right.
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalAlignment = Alignment.Bottom) {
        Column(horizontalAlignment = Alignment.End, modifier = Modifier.fillMaxWidth(0.8f)) {
            Text(
                "▸ $text", fontSize = if (LocalNarrow.current) 14.sp else 16.sp, lineHeight = if (LocalNarrow.current) 20.sp else 23.sp, color = if (newest) Ink else Ink.copy(alpha = 0.78f),
                modifier = Modifier.background(Night).border(2.dp, Good.copy(alpha = if (newest) 0.9f else 0.5f))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            )
        }
        if (face.isNotEmpty()) {
            Box(Modifier.background(Night).border(2.dp, Good.copy(alpha = if (newest) 0.9f else 0.5f)).padding(2.dp)) { GameFace(face, if (LocalNarrow.current) 48.dp else 64.dp) }
        }
    }
}

/** Between two conversations: a short dotted line, quiet. */
@Composable
private fun Divider() {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.Center) {
        repeat(14) {
            Box(Modifier.width(4.dp).height(2.dp).background(Faint))
            Spacer(Modifier.width(8.dp))
        }
    }
}
