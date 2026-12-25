package com.reiux.lumen.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

private class SparkleState {
    var xFraction: Float = 0f
    var yFraction: Float = 0f
    var riseSpeed: Float = 0.03f
    var radiusDp: Float = 4f
    var baseAlpha: Float = 0.4f
    var twinkleSpeed: Float = 2f
    var twinklePhase: Float = 0f
    var colorSlot: Int = 0
}

private fun resetSparkle(target: SparkleState, random: Random, yFraction: Float) {
    target.xFraction = random.nextFloat()
    target.yFraction = yFraction
    target.riseSpeed = random.nextFloat() * 0.035f + 0.020f
    target.radiusDp = random.nextFloat() * 3.0f + 2.5f
    target.baseAlpha = random.nextFloat() * 0.30f + 0.28f
    target.twinkleSpeed = random.nextFloat() * 2.4f + 1.8f
    target.twinklePhase = random.nextFloat() * (2f * PI.toFloat())
    target.colorSlot = random.nextInt(3)
}

@Composable
fun NewYearSparkleOverlay(
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    if (!enabled || rememberReducedMotion()) return

    val lifecycleOwner = LocalLifecycleOwner.current
    val palette = listOf(
        MaterialTheme.colorScheme.primary,
        MaterialTheme.colorScheme.tertiary,
        MaterialTheme.colorScheme.secondary
    )
    val random = remember { Random(System.nanoTime()) }
    val sparkles = remember {
        List(28) { idx ->
            SparkleState().also {
                val staggeredY = (idx.toFloat() / 28f + random.nextFloat() * (1f / 28f)) * 1.08f - 0.04f
                resetSparkle(it, random, staggeredY)
            }
        }
    }
    val starPath = remember { Path() }
    var frameTick by remember { mutableLongStateOf(0L) }
    val elapsedHolder = remember { FloatArray(1) }

    LaunchedEffect(enabled, lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            runSparkleFrameLoop(sparkles, random, elapsedHolder) { frameTick = it }
        }
    }

    Canvas(modifier = modifier.fillMaxSize()) {
        @Suppress("UNUSED_EXPRESSION")
        frameTick
        if (size.width <= 0f || size.height <= 0f) return@Canvas
        val t = elapsedHolder[0]
        for (sparkle in sparkles) {
            drawSparkleStar(sparkle, t, palette, starPath)
        }
    }
}

private suspend fun runSparkleFrameLoop(
    sparkles: List<SparkleState>,
    random: Random,
    elapsedHolder: FloatArray,
    onTick: (Long) -> Unit
) {
    var lastNanos = 0L
    while (true) {
        withFrameNanos { nowNanos ->
            if (lastNanos != 0L) {
                val dt = ((nowNanos - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                elapsedHolder[0] += dt
                for (s in sparkles) {
                    s.yFraction -= s.riseSpeed * dt
                    if (s.yFraction < -0.06f) {
                        resetSparkle(s, random, 1.04f + random.nextFloat() * 0.08f)
                    }
                }
                onTick(nowNanos)
            }
            lastNanos = nowNanos
        }
    }
}

private fun DrawScope.drawSparkleStar(
    s: SparkleState,
    t: Float,
    palette: List<Color>,
    starPath: Path
) {
    val twinkle = 0.55f + 0.45f * sin(t * s.twinkleSpeed + s.twinklePhase)
    val edgeFade = when {
        s.yFraction < 0.10f -> ((s.yFraction + 0.06f) / 0.16f).coerceIn(0f, 1f)
        s.yFraction > 0.88f -> ((1.06f - s.yFraction) / 0.18f).coerceIn(0f, 1f)
        else -> 1f
    }
    val alpha = (s.baseAlpha * twinkle * edgeFade).coerceIn(0f, 0.65f)
    if (alpha <= 0.01f) return

    val cx = s.xFraction * size.width
    val cy = s.yFraction * size.height
    val r = s.radiusDp * density * (0.85f + 0.3f * twinkle)
    val inner = r * 0.28f
    starPath.reset()
    starPath.moveTo(cx, cy - r)
    starPath.lineTo(cx + inner, cy - inner)
    starPath.lineTo(cx + r, cy)
    starPath.lineTo(cx + inner, cy + inner)
    starPath.lineTo(cx, cy + r)
    starPath.lineTo(cx - inner, cy + inner)
    starPath.lineTo(cx - r, cy)
    starPath.lineTo(cx - inner, cy - inner)
    starPath.close()

    val color = palette[s.colorSlot % palette.size]
    drawPath(path = starPath, color = color.copy(alpha = alpha))
    drawCircle(color = color.copy(alpha = alpha * 0.45f), radius = inner * 1.4f, center = Offset(cx, cy))
}
