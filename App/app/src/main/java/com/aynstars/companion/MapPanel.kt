package com.aynstars.companion

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/**
 * Map with fog of war (feature 4): only tiles the player has been near (asat-parts 3a sends
 * nothing else). Floor is grey, a white line marks where floor meets wall, the player is a star.
 * The whole map is fitted to the panel; a map too big for that (tiles under 6 dp) follows the
 * player instead. Pinch to zoom in (follows the player), double-tap to fit again.
 * Markers (option Map Markers): save points (ring) and people to talk to (dot); tap one for
 * what it is. No place or event names: ISAT's editor names are spoilers.
 */
@Composable
fun MapPanel(map: MapLayout?, player: Triple<Int, Int, Int>?, marks: List<Marker>) {
    if (map == null || map.rows.isEmpty() || player == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("✦", color = Dim, fontSize = 28.sp) }
        return
    }
    var zoom by remember(map.id) { mutableFloatStateOf(1f) }
    // Drag (player, 2026-12-10): shifts the view away from the player; double-tap brings it back.
    var pan by remember(map.id) { mutableStateOf(Offset.Zero) }
    var label by remember { mutableStateOf<String?>(null) }
    var picked by remember { mutableStateOf<Marker?>(null) }
    LaunchedEffect(label, picked) { if (label != null) { delay(3500); label = null; picked = null } }
    // Last layout, for tap hit tests: origin and tile size in px.
    val layout = remember { FloatArray(3) }
    val tapRadius = with(LocalDensity.current) { 28.dp.toPx() }
    val currentMarks by androidx.compose.runtime.rememberUpdatedState(marks)

    Box(Modifier.fillMaxSize()) {
        Canvas(
            Modifier.fillMaxSize()
                .pointerInput(map.id) {
                    detectTransformGestures { _, drag, z, _ ->
                        zoom = (zoom * z).coerceIn(1f, 4f)
                        // Kept within the map's size, so dragging back never feels stuck past an edge.
                        val t = layout[2]
                        val p = pan + drag
                        pan = if (t <= 0f) p else Offset(p.x.coerceIn(-map.w * t, map.w * t), p.y.coerceIn(-map.h * t, map.h * t))
                    }
                }
                // Keyed on the map only (player, 2026-12-12: double-tap did nothing): markers move
                // with walking people, and a restart per update dropped the double-tap mid-gesture.
                .pointerInput(map.id) {
                    detectTapGestures(
                        onDoubleTap = { zoom = 1f; pan = Offset.Zero },
                        onTap = { p ->
                            val (ox, oy, t) = Triple(layout[0], layout[1], layout[2])
                            val hit = currentMarks.minByOrNull { m ->
                                val dx = ox + (m.x + 0.5f) * t - p.x
                                val dy = oy + (m.y + 0.5f) * t - p.y
                                dx * dx + dy * dy
                            }?.takeIf { m ->
                                val dx = ox + (m.x + 0.5f) * t - p.x
                                val dy = oy + (m.y + 0.5f) * t - p.y
                                dx * dx + dy * dy <= maxOf(tapRadius, t) * maxOf(tapRadius, t)
                            }
                            picked = hit
                            label = when (hit?.kind) {
                                "save" -> "Save point: save your game here"
                                "talk" -> "Someone you can talk to"
                                else -> null
                            }
                        },
                    )
                },
        ) {
            val maxTile = 18.dp.toPx()
            val minTile = 6.dp.toPx()
            val fit = minOf(size.width / map.w, size.height / map.h)
            val t = fit.coerceIn(minTile, maxTile) * zoom
            // Fitted: centred. Too big: keep the player in the middle (plus the drag), clamped to the map's edges.
            fun origin(view: Float, tiles: Int, p: Int, drag: Float): Float {
                val full = tiles * t
                return if (full <= view) (view - full) / 2f
                else (view / 2f - (p + 0.5f) * t + drag).coerceIn(view - full, 0f)
            }
            val ox = origin(size.width, map.w, player.first, pan.x)
            val oy = origin(size.height, map.h, player.second, pan.y)
            layout[0] = ox; layout[1] = oy; layout[2] = t
            val floor = Color(0xFF2B2B2B)
            val wall = Ink.copy(alpha = 0.85f)
            fun at(x: Int, y: Int): Char = map.rows.getOrNull(y)?.getOrNull(x) ?: ' '
            val line = maxOf(1f, t / 9f)
            for (y in 0 until map.h) {
                val py = oy + y * t
                if (py > size.height || py + t < 0) continue
                for (x in 0 until map.w) {
                    if (at(x, y) != '.') continue
                    val px = ox + x * t
                    if (px > size.width || px + t < 0) continue
                    drawRect(floor, Offset(px, py), Size(t + 0.5f, t + 0.5f))
                    if (at(x, y - 1) == '#') drawRect(wall, Offset(px, py), Size(t, line))
                    if (at(x, y + 1) == '#') drawRect(wall, Offset(px, py + t - line), Size(t, line))
                    if (at(x - 1, y) == '#') drawRect(wall, Offset(px, py), Size(line, t))
                    if (at(x + 1, y) == '#') drawRect(wall, Offset(px + t - line, py), Size(line, t))
                }
            }
            // Markers, under the player.
            for (m in marks) {
                val c = Offset(ox + (m.x + 0.5f) * t, oy + (m.y + 0.5f) * t)
                when (m.kind) {
                    "save" -> {
                        val r = maxOf(t * 0.42f, 5.dp.toPx())
                        drawCircle(Ink, radius = r, center = c, style = Stroke(width = maxOf(1.5f, r * 0.28f)))
                        drawCircle(Ink, radius = r * 0.3f, center = c)
                    }
                    else -> drawCircle(Dim, radius = maxOf(t * 0.22f, 3.dp.toPx()), center = c)
                }
                // The tapped one: a ring around it while its label shows.
                if (m == picked) drawCircle(Good, radius = maxOf(t * 0.75f, 12.dp.toPx()), center = c, style = Stroke(width = 2.dp.toPx()))
            }
            // The player: a four-point star, a small tick on the side they face.
            val cx = ox + (player.first + 0.5f) * t
            val cy = oy + (player.second + 0.5f) * t
            val r = maxOf(t * 0.7f, 6.dp.toPx())
            val star = Path().apply {
                moveTo(cx, cy - r); lineTo(cx + r * 0.28f, cy - r * 0.28f); lineTo(cx + r, cy)
                lineTo(cx + r * 0.28f, cy + r * 0.28f); lineTo(cx, cy + r); lineTo(cx - r * 0.28f, cy + r * 0.28f)
                lineTo(cx - r, cy); lineTo(cx - r * 0.28f, cy - r * 0.28f); close()
            }
            drawPath(star, Ink)
            val (dx, dy) = when (player.third) { 4 -> -1f to 0f; 6 -> 1f to 0f; 8 -> 0f to -1f; else -> 0f to 1f }
            drawCircle(Ink, radius = maxOf(1.5f, r * 0.16f), center = Offset(cx + dx * r * 1.35f, cy + dy * r * 1.35f))
        }
        label?.let {
            Panel(Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp), padding = 10.dp) {
                Text(it, fontSize = 16.sp)
            }
        }
        if (zoom > 1.01f || pan != Offset.Zero) {
            Text("×%.1f · drag to look around · double-tap to reset".format(zoom), fontSize = 11.sp, color = Dim,
                modifier = Modifier.align(Alignment.TopEnd).padding(6.dp))
        }
    }
}
