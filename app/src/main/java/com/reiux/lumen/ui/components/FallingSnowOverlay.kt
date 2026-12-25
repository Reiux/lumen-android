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
import androidx.compose.ui.graphics.luminance
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

private class SnowflakeState {
    var xFraction: Float = 0f
    var yFraction: Float = 0f
    var speedPerSecond: Float = 0.06f
    var radiusDp: Float = 2f
    var baseAlpha: Float = 0.4f
    var swayAmplitudeDp: Float = 8f
    var swaySpeed: Float = 1f
    var swayPhase: Float = 0f
}

private fun resetSnowflake(target: SnowflakeState, random: Random, initialYFraction: Float) {
    // Depth tiers: 0=far/slow, 1=mid, 2=near/fast
    val tier = when (random.nextFloat()) {
        in 0f..0.45f -> 0
        in 0.45f..0.82f -> 1
        else -> 2
    }
    target.xFraction = random.nextFloat()
    target.yFraction = initialYFraction
    target.swaySpeed = random.nextFloat() * 1.1f + 0.7f
    target.swayPhase = random.nextFloat() * (2f * PI.toFloat())
    when (tier) {
        0 -> {
            target.speedPerSecond = random.nextFloat() * 0.035f + 0.045f
            target.radiusDp = random.nextFloat() * 0.7f + 1.4f
            target.baseAlpha = random.nextFloat() * 0.20f + 0.25f
            target.swayAmplitudeDp = random.nextFloat() * 6f + 6f
        }
        1 -> {
            target.speedPerSecond = random.nextFloat() * 0.045f + 0.075f
            target.radiusDp = random.nextFloat() * 0.9f + 2.1f
            target.baseAlpha = random.nextFloat() * 0.22f + 0.42f
            target.swayAmplitudeDp = random.nextFloat() * 8f + 10f
        }
        else -> {
            target.speedPerSecond = random.nextFloat() * 0.055f + 0.115f
            target.radiusDp = random.nextFloat() * 0.9f + 2.9f
            target.baseAlpha = random.nextFloat() * 0.20f + 0.62f
            target.swayAmplitudeDp = random.nextFloat() * 10f + 14f
        }
    }
}

@Composable
fun FallingSnowOverlay(
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    if (!enabled || rememberReducedMotion()) return

    val lifecycleOwner = LocalLifecycleOwner.current
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val flakeBaseColor = if (isDark) {
        androidx.compose.ui.graphics.Color(0xFFF3F8FC)
    } else {
        // Soft frosty slate-blue so snow reads like winter frost on warm ivory light surfaces
        androidx.compose.ui.graphics.Color(0xFF7A9BB0)
    }
    val glowTint = if (isDark) {
        androidx.compose.ui.graphics.Color(0xFFD6EEF8)
    } else {
        androidx.compose.ui.graphics.Color(0xFFBBD7E6)
    }

    val random = remember { Random(System.nanoTime()) }
    val snowflakes = remember {
        List(42) {
            // Stagger initial Y across viewport so frame 1 starts populated
            val staggeredY = (it.toFloat() / 42f + random.nextFloat() * (1f / 42f)) * 1.10f - 0.05f
            SnowflakeState().also { flake -> resetSnowflake(flake, random, staggeredY) }
        }
    }

    var frameTick by remember { mutableLongStateOf(0L) }
    val elapsedHolder = remember { FloatArray(1) }

    LaunchedEffect(enabled, lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var lastNanos = 0L
            while (true) {
                withFrameNanos { nowNanos ->
                    if (lastNanos != 0L) {
                        // Clamp dt so returning from background never teleports flakes
                        val dt = ((nowNanos - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                        elapsedHolder[0] += dt
                        for (flake in snowflakes) {
                            flake.yFraction += flake.speedPerSecond * dt
                            if (flake.yFraction > 1.06f) {
                                resetSnowflake(flake, random, -0.04f - random.nextFloat() * 0.08f)
                            }
                        }
                        frameTick = nowNanos
                    }
                    lastNanos = nowNanos
                }
            }
        }
    }

    Canvas(modifier = modifier.fillMaxSize()) {
        // Read frameTick to trigger draw invalidation every frame without recomposing
        @Suppress("UNUSED_EXPRESSION")
        frameTick

        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        val t = elapsedHolder[0]
        for (flake in snowflakes) {
            val yFrac = flake.yFraction
            // Gentle fade-in at top edge and fade-out at bottom edge so wrapping is invisible
            val edgeFade = when {
                yFrac < 0.08f -> ((yFrac + 0.05f) / 0.13f).coerceIn(0f, 1f)
                yFrac > 0.90f -> ((1.06f - yFrac) / 0.16f).coerceIn(0f, 1f)
                else -> 1f
            }
            val alpha = (flake.baseAlpha * edgeFade).coerceIn(0f, 1f)
            if (alpha <= 0.01f) continue

            val radiusPx = flake.radiusDp * density
            val swayPx = sin(t * flake.swaySpeed + flake.swayPhase) * (flake.swayAmplitudeDp * density)
            val cx = (flake.xFraction * w) + swayPx
            val cy = yFrac * h

            if (flake.radiusDp >= 2.8f) {
                drawCircle(
                    color = glowTint.copy(alpha = alpha * 0.25f),
                    radius = radiusPx * 1.9f,
                    center = Offset(cx, cy)
                )
            }
            drawCircle(
                color = flakeBaseColor.copy(alpha = alpha),
                radius = radiusPx,
                center = Offset(cx, cy)
            )
        }
    }
}
