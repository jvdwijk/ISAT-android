package com.aynstars.companion

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.random.Random

// ISAT's look: black and white, thin white frames, a few stars. Colour only where it means
// something (good / bad matchup).
val Night = Color(0xFF000000)
val Ink = Color(0xFFF2F2F2)
val Dim = Color(0xFF8A8A8A)
val Faint = Color(0xFF3A3A3A)
val Good = Color(0xFF8FE39A)
val Bad = Color(0xFFFF8A8A)

/** A box framed like the game's windows: black, thin white line. */
@Composable
fun Panel(
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    padding: Dp = 6.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    var m = modifier
        .background(if (selected) Color(0xFF262626) else Color(0xE6000000))
        .border(if (selected) 2.dp else 1.dp, if (selected) Ink else Ink.copy(alpha = 0.7f))
    if (onClick != null) m = m.clickable(onClick = onClick)
    Box(m.padding(padding), content = content)
}

/** "×2", "×0.5", "×1.25". */
fun rateText(r: Float): String {
    val v = (r * 100).toInt() / 100f
    return "×" + if (v % 1f == 0f) v.toInt().toString() else v.toString().trimEnd('0')
}

fun rateColor(r: Float): Color = when {
    r > 1.001f -> Good
    r < 0.999f -> Bad
    else -> Dim
}

@Composable
fun RateText(r: Float, size: TextUnit = 13.sp) = Text(rateText(r), color = rateColor(r), fontSize = size)

private class Star(val x: Float, val y: Float, val k: Float, val phase: Float, val rate: Float, val twinkle: Float)

/**
 * The night sky (same stars every time: fixed seed). With [moving] (title screen and quiet
 * scenes, player 2026-12-12) the stars drift slowly left, nearer (bigger) ones faster, and
 * twinkle softly. Elsewhere they hold still behind the panels and keep their place.
 */
@Composable
fun StarField(count: Int = 70, alpha: Float = 1f, moving: Boolean = false) {
    val stars = remember(count) {
        val r = Random(5)
        List(count) {
            Star(
                x = r.nextFloat(), y = r.nextFloat(), k = r.nextFloat(),
                phase = r.nextFloat() * 6.283f,
                rate = 0.6f + r.nextFloat() * 1.8f,                         // radians per second
                twinkle = if (r.nextFloat() < 0.4f) 0.55f else 0.2f,       // a few twinkle clearly
            )
        }
    }
    val time = remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    androidx.compose.runtime.LaunchedEffect(moving) {
        if (!moving) return@LaunchedEffect
        var last = -1L
        while (true) {
            androidx.compose.runtime.withFrameMillis { ms ->
                if (last >= 0) time.floatValue += (ms - last).coerceAtMost(100) / 1000f
                last = ms
            }
        }
    }
    Canvas(Modifier.fillMaxSize()) {
        val t = time.floatValue  // read while drawing: only the canvas redraws each frame
        for (s in stars) {
            // ~5 minutes for the nearest stars to cross the screen, ~15 for the farthest.
            val drift = t * (0.0011f + 0.0023f * s.k)
            val x = ((s.x - drift) % 1f + 1f) % 1f
            val glow = 1f - s.twinkle * (0.5f + 0.5f * kotlin.math.sin(t * s.rate + s.phase))
            drawCircle(
                Ink.copy(alpha = ((0.12f + 0.4f * s.k) * glow * alpha).coerceIn(0f, 1f)),
                radius = 0.7.dp.toPx() + 1.2.dp.toPx() * s.k,
                center = Offset(x * size.width, s.y * size.height),
            )
        }
    }
}

/** Rock / Paper / Scissors (elements 2, 3, 4) as the game's own skill icons (IconSet 115-117). */
val RPS_ICON = listOf(115, 116, 117)
