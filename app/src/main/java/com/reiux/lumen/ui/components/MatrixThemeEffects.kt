package com.reiux.lumen.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.reiux.lumen.R
import com.reiux.lumen.ui.theme.MatrixDark
import com.reiux.lumen.ui.theme.MatrixLight
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.pow

// Authentic half-width katakana + numerals + terminal glyphs (drawn horizontally mirrored like Simon Whiteley's Matrix rain)
private const val MATRIX_GLYPHS =
    "ｱｲｳｴｵｶｷｸｹｺｻｼｽｾｿﾀﾁﾂﾃﾄﾅﾆﾇﾈﾉﾊﾋﾌﾍﾎﾏﾐﾑﾒﾓﾔﾕﾖﾗﾘﾙﾚﾛﾜﾝ012345789:=*+-<>¦"
private const val RAIN_TICK_INTERVAL_MS = 48L // ~21 fps authentic CRT cadence

@Composable
internal fun isMatrixThemeActive(): Boolean {
    val primary = MaterialTheme.colorScheme.primary
    return primary == MatrixDark.primary || primary == MatrixLight.primary
}

@Composable
internal fun isMatrixDarkThemeActive(): Boolean =
    MaterialTheme.colorScheme.primary == MatrixDark.primary

/** Crisp 1dp phosphor-green console hairline active only when the Matrix theme is applied. */
@Composable
internal fun Modifier.matrixTerminalBorder(
    shape: Shape,
    emphasized: Boolean = false
): Modifier {
    if (!isMatrixThemeActive()) return this
    val primary = MaterialTheme.colorScheme.primary
    val alpha = if (emphasized) 0.48f else 0.28f
    return this.border(BorderStroke(1.dp, primary.copy(alpha = alpha)), shape)
}

/**
 * Full-screen authentic Matrix digital rain backdrop rendered at ~21fps with mirrored katakana,
 * two depth parallax planes, glowing phosphor-white heads, exponential emerald tails, and
 * in-place glyph mutation. Comfortable low opacity for all-app use; automatically off under
 * reduced motion or non-Matrix themes.
 */
@Composable
internal fun MatrixDigitalRainBackdrop(
    modifier: Modifier = Modifier,
    darkAlpha: Float = 0.14f,
    lightAlpha: Float = 0.09f
) {
    if (!isMatrixThemeActive() || rememberReducedMotion()) return
    val isDark = isMatrixDarkThemeActive()
    val glyphColor = MaterialTheme.colorScheme.primary
    val headColor = if (isDark) Color(0xFFE8FFF0) else Color(0xFF003B18)
    val peakAlpha = if (isDark) darkAlpha else lightAlpha
    var tick by remember { mutableLongStateOf(0L) }

    LaunchedEffect(Unit) {
        while (true) {
            delay(RAIN_TICK_INTERVAL_MS)
            tick++
        }
    }

    val farPaint = remember { createRainPaint() }
    val nearPaint = remember { createRainPaint() }

    Canvas(modifier = modifier) {
        farPaint.textSize = 11.dp.toPx()
        nearPaint.textSize = 14.dp.toPx()
        drawMatrixRainLayer(
            spec = MatrixRainLayerSpec(
                tick = tick,
                columnCount = 20,
                cellHeightPx = 15.dp.toPx(),
                speedScale = 0.45f,
                trailLength = 14,
                seedOffset = 101,
                baseColor = glyphColor,
                headColor = headColor,
                maxAlpha = peakAlpha * 0.50f,
                drawHeadGlow = false
            ),
            paint = farPaint
        )
        drawMatrixRainLayer(
            spec = MatrixRainLayerSpec(
                tick = tick,
                columnCount = 14,
                cellHeightPx = 19.dp.toPx(),
                speedScale = 0.85f,
                trailLength = 12,
                seedOffset = 37,
                baseColor = glyphColor,
                headColor = headColor,
                maxAlpha = peakAlpha,
                drawHeadGlow = isDark
            ),
            paint = nearPaint
        )
    }
}

private data class MatrixAnimState(
    val progress: Float,
    val cardAlpha: Float,
    val cardScale: Float,
    val veilAlpha: Float
)

@Composable
private fun rememberMatrixUnlockAnimState(
    reducedMotion: Boolean,
    onFinish: () -> Unit
): MatrixAnimState {
    val haptic = LocalHapticFeedback.current
    val currentOnFinish by rememberUpdatedState(onFinish)
    val progress = remember { Animatable(0f) }
    val cardAlpha = remember { Animatable(0f) }
    val cardScale = remember { Animatable(if (reducedMotion) 1f else 0.94f) }
    val spatialSpec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()

    LaunchedEffect(reducedMotion) {
        try { haptic.performHapticFeedback(HapticFeedbackType.LongPress) } catch (_: Exception) {}
        if (reducedMotion) {
            cardAlpha.animateTo(1f, tween(200))
            delay(1600L)
            cardAlpha.animateTo(0f, tween(220))
            currentOnFinish()
            return@LaunchedEffect
        }
        val cardJob = launch {
            delay(220L)
            launch { cardAlpha.animateTo(1f, tween(200)) }
            cardScale.animateTo(1f, spatialSpec)
            delay(1650L)
            launch { cardScale.animateTo(0.96f, tween(240)) }
            cardAlpha.animateTo(0f, tween(240))
        }
        progress.animateTo(1f, tween(durationMillis = 2400, easing = LinearEasing))
        cardJob.join()
        currentOnFinish()
    }

    val p = progress.value
    val veilAlpha = computeMatrixVeil(p, reducedMotion, cardAlpha.value)
    return MatrixAnimState(p, cardAlpha.value, cardScale.value, veilAlpha)
}

private fun computeMatrixVeil(p: Float, reducedMotion: Boolean, cardAlpha: Float): Float {
    if (reducedMotion) return cardAlpha
    return when {
        p < 0.10f -> (p / 0.10f).coerceIn(0f, 1f)
        p < 0.84f -> 1f
        else -> (1f - (p - 0.84f) / 0.16f).coerceIn(0f, 1f)
    }
}

@Composable
fun MatrixUnlockOverlay(
    onFinish: () -> Unit,
    modifier: Modifier = Modifier
) {
    val reducedMotion = rememberReducedMotion()
    val currentOnFinish by rememberUpdatedState(onFinish)
    val anim = rememberMatrixUnlockAnimState(reducedMotion = reducedMotion, onFinish = currentOnFinish)

    Dialog(
        onDismissRequest = { currentOnFinish() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = false
        )
    ) {
        ApplyDialogFrostedBlur(blurRadiusPx = (48f * anim.veilAlpha).toInt())
        Box(
            modifier = modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { currentOnFinish() }
                ),
            contentAlignment = Alignment.Center
        ) {
            MatrixUnlockCanvas(progress = anim.progress, veilAlpha = anim.veilAlpha, reducedMotion = reducedMotion)
            MatrixUnlockTerminalCard(
                progress = if (reducedMotion) 1f else anim.progress,
                alpha = anim.cardAlpha,
                scale = anim.cardScale
            )
        }
    }
}

@Composable
private fun MatrixUnlockCanvas(
    progress: Float,
    veilAlpha: Float,
    reducedMotion: Boolean
) {
    val paint = remember { createRainPaint() }
    Canvas(modifier = Modifier.fillMaxSize()) {
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0xFF040B06).copy(alpha = veilAlpha * 0.72f),
                    Color(0xFF020503).copy(alpha = veilAlpha * 0.90f)
                ),
                center = Offset(size.width / 2f, size.height / 2f),
                radius = maxOf(size.width, size.height) * 0.75f
            )
        )
        if (!reducedMotion && veilAlpha > 0.02f) {
            paint.textSize = 15.dp.toPx()
            drawMatrixRainLayer(
                spec = MatrixRainLayerSpec(
                    tick = (progress * 72f).toLong(),
                    columnCount = 18,
                    cellHeightPx = 19.dp.toPx(),
                    speedScale = 1.1f,
                    trailLength = 14,
                    seedOffset = 19,
                    baseColor = Color(0xFF00FF66),
                    headColor = Color(0xFFE8FFF0),
                    maxAlpha = 0.62f * veilAlpha,
                    drawHeadGlow = true
                ),
                paint = paint
            )
        }
    }
}

@Composable
private fun MatrixUnlockTerminalCard(
    progress: Float,
    alpha: Float,
    scale: Float
) {
    if (alpha <= 0.01f) return
    val fullTitle = stringResource(R.string.matrix_unlock_title)
    val subtitle = stringResource(R.string.matrix_unlock_subtitle)
    val typeProgress = ((progress - 0.12f) / 0.34f).coerceIn(0f, 1f)
    val visibleTitle = fullTitle.take((fullTitle.length * typeProgress).toInt().coerceAtLeast(1))
    val showCursor = ((progress * 10f).toInt() % 2) == 0

    Surface(
        modifier = Modifier
            .padding(horizontal = 28.dp)
            .fillMaxWidth()
            .graphicsLayer {
                this.alpha = alpha
                scaleX = scale
                scaleY = scale
            },
        shape = RoundedCornerShape(14.dp),
        color = Color(0xFF07110A).copy(alpha = 0.94f),
        border = BorderStroke(1.25.dp, Color(0xFF00FF66).copy(alpha = 0.85f)),
        shadowElevation = 16.dp
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = if (showCursor) "${visibleTitle}_" else visibleTitle,
                style = MaterialTheme.typography.titleSmall,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                color = Color(0xFF00FF66)
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                color = Color(0xFFA8F5C4)
            )
        }
    }
}

private data class MatrixRainLayerSpec(
    val tick: Long,
    val columnCount: Int,
    val cellHeightPx: Float,
    val speedScale: Float,
    val trailLength: Int,
    val seedOffset: Int,
    val baseColor: Color,
    val headColor: Color,
    val maxAlpha: Float,
    val drawHeadGlow: Boolean
)

private fun createRainPaint(): android.graphics.Paint = android.graphics.Paint().apply {
    isAntiAlias = true
    typeface = android.graphics.Typeface.MONOSPACE
    textAlign = android.graphics.Paint.Align.CENTER
}

private fun DrawScope.drawMatrixRainLayer(
    spec: MatrixRainLayerSpec,
    paint: android.graphics.Paint
) {
    if (spec.columnCount <= 0 || size.width <= 0f || size.height <= 0f) return
    val colWidth = size.width / spec.columnCount.toFloat()
    val rows = (size.height / spec.cellHeightPx).toInt().coerceAtLeast(8)
    val cycleRows = (rows * 2.15f).toInt().coerceAtLeast(spec.trailLength + 10)
    val native = drawContext.canvas.nativeCanvas

    for (col in 0 until spec.columnCount) {
        val seed = col * 31 + spec.seedOffset
        val colSpeed = spec.speedScale * (0.65f + (seed % 5) * 0.18f)
        val colStartOffset = (seed * 17) % cycleRows
        val colTrail = (spec.trailLength - (seed % 5)).coerceAtLeast(6)
        val headRow = (((spec.tick * colSpeed).toInt() + colStartOffset) % cycleRows)
        val x = colWidth * (col + 0.5f)
        drawRainColumn(native, paint, spec, col, x, headRow, rows, colTrail)
    }
}

@Suppress("LongParameterList")
private fun DrawScope.drawRainColumn(
    native: android.graphics.Canvas,
    paint: android.graphics.Paint,
    spec: MatrixRainLayerSpec,
    col: Int,
    x: Float,
    headRow: Int,
    rows: Int,
    trailLen: Int
) {
    for (step in 0 until trailLen) {
        val row = headRow - step
        if (row < 0 || row > rows) continue
        val y = row * spec.cellHeightPx + spec.cellHeightPx * 0.82f
        val isHead = step == 0
        if (isHead && spec.drawHeadGlow) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(spec.baseColor.copy(alpha = spec.maxAlpha * 0.48f), Color.Transparent),
                    center = Offset(x, y - spec.cellHeightPx * 0.3f),
                    radius = spec.cellHeightPx * 0.95f
                ),
                radius = spec.cellHeightPx * 0.95f,
                center = Offset(x, y - spec.cellHeightPx * 0.3f)
            )
        }
        val decay = (1f - step.toFloat() / trailLen.toFloat()).coerceIn(0f, 1f).pow(1.85f)
        val glyphColor = if (isHead) spec.headColor.copy(alpha = spec.maxAlpha) else spec.baseColor.copy(alpha = spec.maxAlpha * decay * 0.85f)
        paint.color = glyphColor.toArgb()
        // In-place glyph mutation on ~15% of active cells every few ticks
        val mutateSlot = if ((col * 13 + row * 7) % 7 == 0) (spec.tick / 5L).toInt() else 0
        val glyphIdx = ((col * 29 + row * 11 + mutateSlot * 5 + spec.seedOffset) and 0x7FFFFFFF) % MATRIX_GLYPHS.length
        native.save()
        native.scale(-1f, 1f, x, y)
        native.drawText(MATRIX_GLYPHS[glyphIdx].toString(), x, y, paint)
        native.restore()
    }
}
