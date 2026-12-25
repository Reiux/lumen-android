package com.reiux.lumen.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.sin

internal val PrismRefractionRays: List<Color> = listOf(
    Color(0xFFFF4D6D), // Red-Rose (least refracted, top)
    Color(0xFFFFA94D), // Solar Amber
    Color(0xFFFFE066), // Gold-Yellow
    Color(0xFF4CE0B3), // Emerald-Mint
    Color(0xFF38BDF8), // Spectral Cyan-Blue
    Color(0xFFA78BFA)  // Iris Violet (most refracted, bottom)
)

internal data class PrismTriangleGeometry(
    val apex: Offset,
    val bottomLeft: Offset,
    val bottomRight: Offset,
    val strikeLeft: Offset,
    val exitTop: Offset,
    val exitBottom: Offset
)

internal fun computePrismGeometry(center: Offset, sidePx: Float): PrismTriangleGeometry {
    val heightPx = sidePx * 0.8660254f
    val apex = Offset(center.x, center.y - heightPx * 0.56f)
    val bottomLeft = Offset(center.x - sidePx * 0.5f, center.y + heightPx * 0.44f)
    val bottomRight = Offset(center.x + sidePx * 0.5f, center.y + heightPx * 0.44f)
    // Strike the left facet just above midpoint; fan across the right facet slightly lower
    val strikeLeft = lerpOffset(apex, bottomLeft, 0.54f)
    val exitTop = lerpOffset(apex, bottomRight, 0.48f)
    val exitBottom = lerpOffset(apex, bottomRight, 0.72f)
    return PrismTriangleGeometry(apex, bottomLeft, bottomRight, strikeLeft, exitTop, exitBottom)
}

internal fun DrawScope.drawDarkroomBackdropAndSpill(
    geom: PrismTriangleGeometry,
    veilAlpha: Float,
    dispersionProgress: Float
) {
    val maxDim = maxOf(size.width, size.height)
    drawRect(
        brush = Brush.radialGradient(
            colors = listOf(
                Color(0xFF090B12).copy(alpha = veilAlpha * 0.68f),
                Color(0xFF05060A).copy(alpha = veilAlpha * 0.88f)
            ),
            center = Offset(size.width * 0.5f, size.height * 0.44f),
            radius = maxDim * 0.75f
        )
    )
    if (dispersionProgress <= 0.01f) return
    val spillCenter = Offset(size.width * 0.78f, geom.exitBottom.y + size.height * 0.04f)
    val spillAlpha = dispersionProgress * 0.17f
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                Color(0xFF5CE1E6).copy(alpha = spillAlpha),
                Color(0xFFFF6B9D).copy(alpha = spillAlpha * 0.65f),
                Color(0xFF9B7BFF).copy(alpha = spillAlpha * 0.45f),
                Color.Transparent
            ),
            center = spillCenter,
            radius = maxDim * 0.52f
        ),
        radius = maxDim * 0.52f,
        center = spillCenter
    )
}

internal fun DrawScope.drawIncidentWhiteBeam(
    geom: PrismTriangleGeometry,
    beamProgress: Float,
    fadeAlpha: Float
) {
    if (beamProgress <= 0.01f || fadeAlpha <= 0.01f) return
    val entryStart = Offset(-24.dp.toPx(), geom.strikeLeft.y + size.width * 0.16f)
    val tip = lerpOffset(entryStart, geom.strikeLeft, beamProgress)
    val beamColors = listOf(
        Color.White.copy(alpha = 0.08f * fadeAlpha),
        Color.White.copy(alpha = 0.85f * fadeAlpha),
        Color.White.copy(alpha = 1f * fadeAlpha)
    )
    drawLine(
        brush = Brush.linearGradient(colors = beamColors, start = entryStart, end = tip),
        start = entryStart,
        end = tip,
        strokeWidth = 10.dp.toPx(),
        cap = StrokeCap.Round,
        alpha = 0.22f
    )
    drawLine(
        brush = Brush.linearGradient(colors = beamColors, start = entryStart, end = tip),
        start = entryStart,
        end = tip,
        strokeWidth = 3.2.dp.toPx(),
        cap = StrokeCap.Round
    )
    if (beamProgress >= 0.92f) {
        val flareAlpha = ((beamProgress - 0.92f) / 0.08f).coerceIn(0f, 1f) * fadeAlpha
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.95f * flareAlpha),
                    Color(0xFFDCEBFF).copy(alpha = 0.35f * flareAlpha),
                    Color.Transparent
                ),
                center = geom.strikeLeft,
                radius = 24.dp.toPx()
            ),
            radius = 24.dp.toPx(),
            center = geom.strikeLeft
        )
    }
}

internal fun DrawScope.drawInternalDispersionWedge(
    geom: PrismTriangleGeometry,
    internalProgress: Float,
    fadeAlpha: Float
) {
    if (internalProgress <= 0.01f || fadeAlpha <= 0.01f) return
    val topReached = lerpOffset(geom.strikeLeft, geom.exitTop, internalProgress)
    val botReached = lerpOffset(geom.strikeLeft, geom.exitBottom, internalProgress)
    val wedge = Path().apply {
        moveTo(geom.strikeLeft.x, geom.strikeLeft.y)
        lineTo(topReached.x, topReached.y)
        lineTo(botReached.x, botReached.y)
        close()
    }
    drawPath(
        path = wedge,
        brush = Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.58f * fadeAlpha),
                Color(0xFFE0F2FE).copy(alpha = 0.24f * fadeAlpha)
            ),
            start = geom.strikeLeft,
            end = lerpOffset(topReached, botReached, 0.5f)
        )
    )
}

private const val FAN_TOP_SLOPE = 0.14f
private const val FAN_BOTTOM_SLOPE = 0.44f

internal fun DrawScope.drawRefractedSpectrumFan(
    geom: PrismTriangleGeometry,
    fanProgress: Float,
    fadeAlpha: Float
) {
    if (fanProgress <= 0.01f || fadeAlpha <= 0.01f) return
    val rayCount = PrismRefractionRays.size
    val rightEdgeX = size.width + 36.dp.toPx()
    val dx = (rightEdgeX - geom.exitTop.x).coerceAtLeast(1f)

    for (i in 0 until rayCount) {
        val f0 = i.toFloat() / rayCount.toFloat()
        val f1 = (i + 1).toFloat() / rayCount.toFloat()
        val start0 = lerpOffset(geom.exitTop, geom.exitBottom, f0)
        val start1 = lerpOffset(geom.exitTop, geom.exitBottom, f1)
        val endFull0 = Offset(rightEdgeX, start0.y + dx * (FAN_TOP_SLOPE + (FAN_BOTTOM_SLOPE - FAN_TOP_SLOPE) * f0))
        val endFull1 = Offset(rightEdgeX, start1.y + dx * (FAN_TOP_SLOPE + (FAN_BOTTOM_SLOPE - FAN_TOP_SLOPE) * f1))
        val reach0 = lerpOffset(start0, endFull0, fanProgress)
        val reach1 = lerpOffset(start1, endFull1, fanProgress)
        val band = Path().apply {
            moveTo(start0.x, start0.y)
            lineTo(reach0.x, reach0.y)
            lineTo(reach1.x, reach1.y)
            lineTo(start1.x, start1.y)
            close()
        }
        val rayColor = PrismRefractionRays[i]
        drawPath(
            path = band,
            brush = Brush.linearGradient(
                colors = listOf(
                    rayColor.copy(alpha = 0.90f * fadeAlpha),
                    rayColor.copy(alpha = 0.62f * fadeAlpha),
                    rayColor.copy(alpha = 0.08f * fadeAlpha)
                ),
                start = lerpOffset(start0, start1, 0.5f),
                end = lerpOffset(reach0, reach1, 0.5f)
            )
        )
    }
    drawBeamDustMotes(geom, dx, fanProgress, fadeAlpha)
}

private fun DrawScope.drawBeamDustMotes(
    geom: PrismTriangleGeometry,
    dx: Float,
    fanProgress: Float,
    fadeAlpha: Float
) {
    if (fanProgress < 0.25f) return
    val moteEnvelope = ((fanProgress - 0.25f) / 0.75f).coerceIn(0f, 1f) * fadeAlpha
    for (i in 0 until 12) {
        val bandFrac = ((i * 37) % 100) / 100f
        val distFrac = (0.12f + ((i * 53) % 72) / 100f) * fanProgress
        val origin = lerpOffset(geom.exitTop, geom.exitBottom, bandFrac)
        val slope = FAN_TOP_SLOPE + (FAN_BOTTOM_SLOPE - FAN_TOP_SLOPE) * bandFrac
        val pos = Offset(origin.x + dx * distFrac, origin.y + dx * distFrac * slope)
        val shimmer = (0.45f + 0.55f * sin((fanProgress * 4f + i * 0.7f) * PI).toFloat()).coerceIn(0f, 1f)
        val color = PrismRefractionRays[i % PrismRefractionRays.size]
        drawCircle(color = color.copy(alpha = 0.7f * moteEnvelope * shimmer), radius = (1.6f + (i % 3) * 0.7f).dp.toPx(), center = pos)
        drawCircle(color = Color.White.copy(alpha = 0.85f * moteEnvelope * shimmer), radius = 0.9.dp.toPx(), center = pos)
    }
}

internal fun DrawScope.drawCrystalPrismBody(
    geom: PrismTriangleGeometry,
    prismAlpha: Float,
    dispersionProgress: Float
) {
    if (prismAlpha <= 0.01f) return
    val triangle = buildTrianglePath(geom.apex, geom.bottomRight, geom.bottomLeft)
    drawPath(
        path = triangle,
        brush = Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.22f * prismAlpha),
                Color(0xFFBAC8E8).copy(alpha = 0.08f * prismAlpha),
                Color(0xFF0E1320).copy(alpha = 0.36f * prismAlpha)
            ),
            start = geom.apex,
            end = geom.bottomRight
        )
    )
    val bevelPath = buildTrianglePath(
        lerpOffset(geom.apex, Offset(geom.apex.x, geom.bottomLeft.y), 0.14f),
        lerpOffset(geom.bottomRight, geom.apex, 0.14f),
        lerpOffset(geom.bottomLeft, geom.apex, 0.14f)
    )
    drawPath(bevelPath, Color.White.copy(alpha = 0.14f * prismAlpha), style = Stroke(1.dp.toPx(), join = StrokeJoin.Round))
    drawPath(
        path = triangle,
        brush = Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.92f * prismAlpha),
                Color(0xFFCDE7FF).copy(alpha = 0.58f * prismAlpha),
                Color.White.copy(alpha = 0.72f * prismAlpha)
            ),
            start = geom.apex,
            end = geom.bottomRight
        ),
        style = Stroke(width = 2.dp.toPx(), join = StrokeJoin.Round)
    )
    if (dispersionProgress > 0.05f) {
        drawLine(
            brush = Brush.linearGradient(PrismRefractionRays.map { it.copy(alpha = dispersionProgress * prismAlpha) }, geom.exitTop, geom.exitBottom),
            start = geom.exitTop,
            end = geom.exitBottom,
            strokeWidth = 2.8.dp.toPx(),
            cap = StrokeCap.Round
        )
    }
}

private fun buildTrianglePath(a: Offset, b: Offset, c: Offset): Path = Path().apply {
    moveTo(a.x, a.y)
    lineTo(b.x, b.y)
    lineTo(c.x, c.y)
    close()
}

private fun lerpOffset(a: Offset, b: Offset, t: Float): Offset =
    Offset(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t)
