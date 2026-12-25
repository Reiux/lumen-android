package com.reiux.lumen.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.reiux.lumen.ui.theme.HardenedDark
import com.reiux.lumen.ui.theme.HardenedLight
import com.reiux.lumen.ui.theme.MatrixDark
import com.reiux.lumen.ui.theme.MatrixLight
import com.reiux.lumen.ui.theme.NewYrDark
import com.reiux.lumen.ui.theme.NewYrLight
import com.reiux.lumen.ui.theme.PrismDark
import com.reiux.lumen.ui.theme.PrismLight
import com.reiux.lumen.ui.theme.SpookyDark
import com.reiux.lumen.ui.theme.SpookyLight
import com.reiux.lumen.ui.theme.XmasDark
import com.reiux.lumen.ui.theme.XmasLight
import com.reiux.lumen.util.Season

@Composable
fun DynamicLumenIcon(
    modifier: Modifier = Modifier,
    size: Dp = 38.dp,
    rotationAngle: Float = 0f,
    scaleFactor: Float = 1f,
    activeSeason: Season = Season.NONE,
    blade1Color: Color? = null,
    blade2Color: Color? = null,
    blade3Color: Color? = null,
    blade4Color: Color? = null,
    centerColor: Color? = null
) {
    val blades = resolveAppliedThemeBlades(MaterialTheme.colorScheme, activeSeason)

    val b1 = blade1Color ?: blades.b1
    val b2 = blade2Color ?: blades.b2
    val b3 = blade3Color ?: blades.b3
    val b4 = blade4Color ?: blades.b4
    val center = centerColor ?: blades.center

    val bladePath = androidx.compose.runtime.remember { Path() }

    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val scale = w / 108f

        scale(scaleFactor, pivot = this.center) {
            rotate(rotationAngle, pivot = this.center) {
                val bladeColors = listOf(b1, b2, b3, b4)

                bladePath.reset()
                bladePath.apply {
                    moveTo(54f * scale, 26f * scale)
                    cubicTo(
                        65f * scale, 26f * scale,
                        76f * scale, 36f * scale,
                        76f * scale, 47f * scale
                    )
                    cubicTo(
                        76f * scale, 52f * scale,
                        70f * scale, 54f * scale,
                        63f * scale, 54f * scale
                    )
                    cubicTo(
                        59f * scale, 44f * scale,
                        54f * scale, 35f * scale,
                        54f * scale, 26f * scale
                    )
                    close()
                }

                bladeColors.forEachIndexed { index, color ->
                    rotate(degrees = index * 90f, pivot = this.center) {
                        drawPath(path = bladePath, color = color)
                    }
                }

                drawCircle(
                    color = center,
                    radius = 7f * scale,
                    center = this.center
                )
            }
        }
    }
}

private data class LogoBladePalette(
    val b1: Color,
    val b2: Color,
    val b3: Color,
    val b4: Color,
    val center: Color
)

private val APPLIED_THEME_BLADES: Map<Color, LogoBladePalette> = mapOf(
    PrismDark.primary to LogoBladePalette(
        Color(0xFFFF7EB6), Color(0xFF5CE1E6), Color(0xFFFFC857), Color(0xFFB49BFF), Color(0xFFF8FAFF)
    ),
    PrismLight.primary to LogoBladePalette(
        Color(0xFFD62B70), Color(0xFF00839B), Color(0xFFD97706), Color(0xFF7C3AED), Color(0xFF1A1525)
    ),
    MatrixDark.primary to LogoBladePalette(
        Color(0xFF00FF66), Color(0xFF00C853), Color(0xFF008F3B), Color(0xFF005724), Color(0xFFD8FFE6)
    ),
    MatrixLight.primary to LogoBladePalette(
        Color(0xFF006B2E), Color(0xFF008F3B), Color(0xFF1E5E3A), Color(0xFF4CAF76), Color(0xFF00210B)
    ),
    XmasDark.primary to LogoBladePalette(
        Color(0xFFFF8A9B), Color(0xFF7FD1AE), Color(0xFFE7C87B), Color(0xFFD7EBF2), Color(0xFFFFF8EB)
    ),
    XmasLight.primary to LogoBladePalette(
        Color(0xFFA62639), Color(0xFF1F5D43), Color(0xFF8C6A24), Color(0xFF4C7280), Color(0xFF1F1614)
    ),
    SpookyDark.primary to LogoBladePalette(
        Color(0xFFFF9B4A), Color(0xFFCBB2F2), Color(0xFF7EDBBF), Color(0xFF7D6CA8), Color(0xFFFFF0D8)
    ),
    SpookyLight.primary to LogoBladePalette(
        Color(0xFFB35312), Color(0xFF6B4E8E), Color(0xFF2E6F5E), Color(0xFF493366), Color(0xFF1E1326)
    ),
    NewYrDark.primary to LogoBladePalette(
        Color(0xFFEBD084), Color(0xFFB5CCE8), Color(0xFFF0A6BF), Color(0xFFE3E8F2), Color(0xFFFFFAEC)
    ),
    NewYrLight.primary to LogoBladePalette(
        Color(0xFF8A671F), Color(0xFF47607E), Color(0xFF9E4768), Color(0xFF738299), Color(0xFF161D2B)
    ),
    HardenedDark.primary to LogoBladePalette(
        Color(0xFF8AB4D6), Color(0xFF6ED2A0), Color(0xFFA6B4C4), Color(0xFF4A5B6E), Color(0xFFEAF1F8)
    ),
    HardenedLight.primary to LogoBladePalette(
        Color(0xFF2C5270), Color(0xFF1E6B4B), Color(0xFF566575), Color(0xFF8896A6), Color(0xFF0E161E)
    )
)

@Suppress("UNUSED_PARAMETER")
private fun resolveAppliedThemeBlades(scheme: ColorScheme, activeSeason: Season): LogoBladePalette =
    APPLIED_THEME_BLADES[scheme.primary] ?: LogoBladePalette(
        scheme.primary,
        scheme.secondary,
        scheme.tertiary,
        scheme.primaryContainer,
        scheme.onSurface
    )
