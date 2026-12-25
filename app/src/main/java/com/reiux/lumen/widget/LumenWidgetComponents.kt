package com.reiux.lumen.widget

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.Action
import androidx.glance.action.clickable
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.reiux.lumen.R

internal data class WidgetColors(
    val containerBg: ColorProvider,
    val panelBg: ColorProvider,
    val statCardBg: ColorProvider,
    val statActiveBg: ColorProvider,
    val statActiveFg: ColorProvider,
    val badgeBg: ColorProvider,
    val badgeIcon: ColorProvider,
    val titleColor: ColorProvider,
    val subtitleColor: ColorProvider,
    val panelTitleColor: ColorProvider,
    val panelSubtitleColor: ColorProvider,
    val chipBg: ColorProvider,
    val chipFg: ColorProvider,
    val ctaBg: ColorProvider,
    val ctaFg: ColorProvider,
    val secondaryBg: ColorProvider,
    val secondaryFg: ColorProvider,
    val trackColor: ColorProvider
)

internal data class StatPillStyle(
    val bgColor: ColorProvider,
    val valueColor: ColorProvider,
    val labelColor: ColorProvider
)

@Composable
internal fun resolveWidgetColors(tone: WidgetTone): WidgetColors {
    val c = GlanceTheme.colors
    return when (tone) {
        WidgetTone.ACTIVE -> WidgetColors(
            c.primaryContainer, c.surface, c.surface, c.tertiaryContainer, c.onTertiaryContainer,
            c.primary, c.onPrimary, c.onPrimaryContainer, c.onPrimaryContainer,
            c.onSurface, c.onSurfaceVariant, c.primary, c.onPrimary,
            c.primary, c.onPrimary, c.surface, c.onSurface, c.primaryContainer
        )
        WidgetTone.ATTENTION -> WidgetColors(
            c.errorContainer, c.surface, c.surface, c.tertiaryContainer, c.onTertiaryContainer,
            c.error, c.onError, c.onErrorContainer, c.onErrorContainer,
            c.onSurface, c.onSurfaceVariant, c.error, c.onError,
            c.error, c.onError, c.surface, c.onSurface, c.errorContainer
        )
        WidgetTone.NEUTRAL -> WidgetColors(
            c.widgetBackground, c.secondaryContainer, c.secondaryContainer, c.primaryContainer, c.onPrimaryContainer,
            c.primaryContainer, c.onPrimaryContainer, c.onSurface, c.onSurfaceVariant,
            c.onSecondaryContainer, c.onSecondaryContainer, c.secondaryContainer, c.onSecondaryContainer,
            c.primary, c.onPrimary, c.secondaryContainer, c.onSecondaryContainer, c.surface
        )
    }
}

@Composable
internal fun WidgetStatPill(
    value: String,
    label: String,
    style: StatPillStyle,
    modifier: GlanceModifier = GlanceModifier
) {
    Column(
        modifier = modifier
            .cornerRadius(14.dp)
            .background(style.bgColor)
            .padding(horizontal = 10.dp, vertical = 7.dp)
    ) {
        Text(
            text = value,
            maxLines = 1,
            style = TextStyle(color = style.valueColor, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        )
        Text(
            text = label,
            maxLines = 1,
            style = TextStyle(color = style.labelColor, fontSize = 10.sp)
        )
    }
}

@Composable
internal fun WidgetStatusChip(label: String, colors: WidgetColors) {
    Box(
        modifier = GlanceModifier
            .cornerRadius(12.dp)
            .background(colors.chipBg)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            maxLines = 1,
            style = TextStyle(color = colors.chipFg, fontSize = 11.sp, fontWeight = FontWeight.Medium)
        )
    }
}

@Composable
internal fun WidgetBrandBadge(colors: WidgetColors, sizeDp: Int) {
    val iconDp = (sizeDp * 0.6f).toInt()
    Box(
        modifier = GlanceModifier
            .size(sizeDp.dp)
            .cornerRadius((sizeDp / 2).dp)
            .background(colors.badgeBg),
        contentAlignment = Alignment.Center
    ) {
        Image(
            provider = ImageProvider(R.drawable.ic_lumen_glyph),
            contentDescription = null,
            colorFilter = ColorFilter.tint(colors.badgeIcon),
            modifier = GlanceModifier.size(iconDp.dp)
        )
    }
}

@Composable
internal fun WidgetProgressTrack(model: WidgetUiModel, colors: WidgetColors) {
    val barModifier = GlanceModifier.fillMaxWidth().height(6.dp)
    if (model.progressFraction != null) {
        LinearProgressIndicator(
            progress = model.progressFraction,
            modifier = barModifier,
            color = colors.ctaBg,
            backgroundColor = colors.trackColor
        )
    } else {
        LinearProgressIndicator(
            modifier = barModifier,
            color = colors.ctaBg,
            backgroundColor = colors.trackColor
        )
    }
}

@Composable
internal fun WidgetPillButton(
    iconRes: Int,
    label: String,
    colors: WidgetColors,
    onClick: Action,
    modifier: GlanceModifier = GlanceModifier
) {
    Row(
        modifier = modifier
            .cornerRadius(18.dp)
            .background(colors.ctaBg)
            .clickable(onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Image(
            provider = ImageProvider(iconRes),
            contentDescription = null,
            colorFilter = ColorFilter.tint(colors.ctaFg),
            modifier = GlanceModifier.size(15.dp)
        )
        Spacer(modifier = GlanceModifier.width(5.dp))
        Text(
            text = label,
            maxLines = 1,
            style = TextStyle(color = colors.ctaFg, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        )
    }
}

@Composable
internal fun WidgetSecondaryPillButton(
    iconRes: Int,
    label: String,
    colors: WidgetColors,
    onClick: Action,
    modifier: GlanceModifier = GlanceModifier
) {
    Row(
        modifier = modifier
            .cornerRadius(18.dp)
            .background(colors.secondaryBg)
            .clickable(onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Image(
            provider = ImageProvider(iconRes),
            contentDescription = null,
            colorFilter = ColorFilter.tint(colors.secondaryFg),
            modifier = GlanceModifier.size(15.dp)
        )
        Spacer(modifier = GlanceModifier.width(5.dp))
        Text(
            text = label,
            maxLines = 1,
            style = TextStyle(color = colors.secondaryFg, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        )
    }
}

@Composable
internal fun WidgetIconButton(
    iconRes: Int,
    contentDescription: String,
    bgColor: ColorProvider,
    fgColor: ColorProvider,
    onClick: Action
) {
    Box(
        modifier = GlanceModifier
            .size(34.dp)
            .cornerRadius(17.dp)
            .background(bgColor)
            .clickable(onClick),
        contentAlignment = Alignment.Center
    ) {
        Image(
            provider = ImageProvider(iconRes),
            contentDescription = contentDescription,
            colorFilter = ColorFilter.tint(fgColor),
            modifier = GlanceModifier.size(17.dp)
        )
    }
}
