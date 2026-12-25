package com.reiux.lumen.widget

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.reiux.lumen.R

@Composable
internal fun LumenWidgetContent(model: WidgetUiModel) {
    val size = LocalSize.current
    val colors = resolveWidgetColors(model.tone)
    val rootModifier = GlanceModifier
        .fillMaxSize()
        .cornerRadius(24.dp)
        .background(colors.containerBg)
        .clickable(model.openAppAction)

    when {
        size.height < 110.dp && size.width < 220.dp ->
            LumenWidgetCompactPill(model = model, colors = colors, modifier = rootModifier)
        size.height < 110.dp ->
            LumenWidgetWideBar(
                model = model,
                colors = colors,
                useIconOnlyPrimary = size.width < 310.dp,
                modifier = rootModifier
            )
        size.height < 195.dp ->
            LumenWidgetTwoRowCard(
                model = model,
                colors = colors,
                isNarrow = size.width < 215.dp,
                modifier = rootModifier
            )
        else ->
            LumenWidgetDashboardCard(
                model = model,
                colors = colors,
                showFoldersSection = size.height >= 265.dp,
                isNarrow = size.width < 215.dp,
                modifier = rootModifier
            )
    }
}

@Composable
private fun LumenWidgetCompactPill(
    model: WidgetUiModel,
    colors: WidgetColors,
    modifier: GlanceModifier = GlanceModifier
) {
    Row(
        modifier = modifier.padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = GlanceModifier.defaultWeight()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(
                    provider = ImageProvider(R.drawable.ic_lumen_glyph),
                    contentDescription = null,
                    colorFilter = ColorFilter.tint(colors.ctaBg),
                    modifier = GlanceModifier.size(14.dp)
                )
                Spacer(modifier = GlanceModifier.width(5.dp))
                Text(
                    text = model.compactTitle,
                    maxLines = 1,
                    style = TextStyle(color = colors.titleColor, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                )
            }
            Spacer(modifier = GlanceModifier.height(2.dp))
            Text(
                text = model.compactSubtitle,
                maxLines = 1,
                style = TextStyle(color = colors.subtitleColor, fontSize = 11.sp)
            )
        }
        Spacer(modifier = GlanceModifier.width(6.dp))
        WidgetIconButton(
            iconRes = model.actionIconRes,
            contentDescription = model.compactActionLabel,
            bgColor = colors.ctaBg,
            fgColor = colors.ctaFg,
            onClick = model.primaryAction
        )
    }
}

@Composable
private fun LumenWidgetWideBar(
    model: WidgetUiModel,
    colors: WidgetColors,
    useIconOnlyPrimary: Boolean,
    modifier: GlanceModifier = GlanceModifier
) {
    Row(
        modifier = modifier.padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        WidgetBrandBadge(colors = colors, sizeDp = if (useIconOnlyPrimary) 30 else 34)
        Spacer(modifier = GlanceModifier.width(8.dp))
        Column(modifier = GlanceModifier.defaultWeight()) {
            Text(
                text = model.headline,
                maxLines = 1,
                style = TextStyle(color = colors.titleColor, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            )
            Text(
                text = model.subtitle,
                maxLines = 1,
                style = TextStyle(color = colors.subtitleColor, fontSize = 11.sp)
            )
            if (model.showProgressBar) {
                Spacer(modifier = GlanceModifier.height(4.dp))
                WidgetProgressTrack(model = model, colors = colors)
            }
        }
        if (model.showPickAction) {
            Spacer(modifier = GlanceModifier.width(6.dp))
            WidgetIconButton(
                iconRes = R.drawable.ic_widget_pick,
                contentDescription = model.pickLabel,
                bgColor = colors.secondaryBg,
                fgColor = colors.secondaryFg,
                onClick = model.pickMediaAction
            )
        }
        Spacer(modifier = GlanceModifier.width(6.dp))
        if (useIconOnlyPrimary) {
            WidgetIconButton(
                iconRes = model.actionIconRes,
                contentDescription = model.compactActionLabel,
                bgColor = colors.ctaBg,
                fgColor = colors.ctaFg,
                onClick = model.primaryAction
            )
        } else {
            WidgetPillButton(
                iconRes = model.actionIconRes,
                label = model.compactActionLabel,
                colors = colors,
                onClick = model.primaryAction
            )
        }
    }
}

@Composable
private fun LumenWidgetTwoRowCard(
    model: WidgetUiModel,
    colors: WidgetColors,
    isNarrow: Boolean,
    modifier: GlanceModifier = GlanceModifier
) {
    Column(modifier = modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            WidgetBrandBadge(colors = colors, sizeDp = 28)
            if (!isNarrow) {
                Spacer(modifier = GlanceModifier.width(8.dp))
                Text(
                    text = model.appTitle,
                    maxLines = 1,
                    modifier = GlanceModifier.defaultWeight(),
                    style = TextStyle(color = colors.titleColor, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                )
            } else {
                Spacer(modifier = GlanceModifier.defaultWeight())
            }
            WidgetStatusChip(label = model.chipLabel, colors = colors)
        }
        Spacer(modifier = GlanceModifier.defaultWeight())
        Text(
            text = model.headline,
            maxLines = 1,
            style = TextStyle(
                color = colors.titleColor,
                fontSize = if (isNarrow) 14.sp else 16.sp,
                fontWeight = FontWeight.Bold
            )
        )
        Text(
            text = model.eventBadgeText ?: model.subtitle,
            maxLines = 1,
            style = TextStyle(color = colors.subtitleColor, fontSize = 11.sp)
        )
        if (model.showProgressBar) {
            Spacer(modifier = GlanceModifier.height(5.dp))
            WidgetProgressTrack(model = model, colors = colors)
        }
        Spacer(modifier = GlanceModifier.defaultWeight())
        WidgetCardActionsRow(model = model, colors = colors, isNarrow = isNarrow)
    }
}

@Composable
private fun LumenWidgetDashboardCard(
    model: WidgetUiModel,
    colors: WidgetColors,
    showFoldersSection: Boolean,
    isNarrow: Boolean,
    modifier: GlanceModifier = GlanceModifier
) {
    Column(modifier = modifier.padding(if (isNarrow) 11.dp else 14.dp)) {
        WidgetCardHeader(model = model, colors = colors, showAccount = !isNarrow)
        Spacer(modifier = GlanceModifier.height(if (isNarrow) 7.dp else 10.dp))
        WidgetHeroPanel(model = model, colors = colors, isNarrow = isNarrow)
        Spacer(modifier = GlanceModifier.height(if (isNarrow) 6.dp else 8.dp))
        WidgetStatsStrip(model = model, colors = colors)
        if (showFoldersSection) {
            Spacer(modifier = GlanceModifier.height(8.dp))
            WidgetFoldersPanel(
                model = model,
                colors = colors,
                modifier = GlanceModifier.fillMaxWidth().defaultWeight()
            )
        } else {
            Spacer(modifier = GlanceModifier.defaultWeight())
        }
        Spacer(modifier = GlanceModifier.height(if (isNarrow) 7.dp else 10.dp))
        WidgetCardActionsRow(model = model, colors = colors, isNarrow = isNarrow)
    }
}

@Composable
private fun WidgetHeroPanel(
    model: WidgetUiModel,
    colors: WidgetColors,
    isNarrow: Boolean
) {
    Column(
        modifier = GlanceModifier
            .fillMaxWidth()
            .cornerRadius(16.dp)
            .background(colors.panelBg)
            .padding(horizontal = 11.dp, vertical = if (isNarrow) 8.dp else 11.dp)
    ) {
        if (!model.eventBadgeText.isNullOrBlank()) {
            Text(
                text = model.eventBadgeText,
                maxLines = 1,
                style = TextStyle(color = colors.panelTitleColor, fontSize = 11.sp, fontWeight = FontWeight.Medium)
            )
            Spacer(modifier = GlanceModifier.height(2.dp))
        }
        Text(
            text = model.headline,
            maxLines = 1,
            style = TextStyle(
                color = colors.panelTitleColor,
                fontSize = if (isNarrow) 14.sp else 17.sp,
                fontWeight = FontWeight.Bold
            )
        )
        Spacer(modifier = GlanceModifier.height(2.dp))
        Text(
            text = model.subtitle,
            maxLines = if (isNarrow) 1 else 2,
            style = TextStyle(color = colors.panelSubtitleColor, fontSize = 11.sp)
        )
        if (model.showProgressBar) {
            Spacer(modifier = GlanceModifier.height(6.dp))
            WidgetProgressTrack(model = model, colors = colors)
        }
    }
}

@Composable
private fun WidgetFoldersPanel(
    model: WidgetUiModel,
    colors: WidgetColors,
    modifier: GlanceModifier = GlanceModifier
) {
    Column(
        modifier = modifier
            .cornerRadius(18.dp)
            .background(colors.statCardBg)
            .padding(12.dp)
    ) {
        Text(
            text = model.foldersSectionTitle,
            maxLines = 1,
            style = TextStyle(color = colors.panelSubtitleColor, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        )
        Spacer(modifier = GlanceModifier.height(6.dp))
        if (model.folders.isEmpty()) {
            Column(
                modifier = GlanceModifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = model.foldersEmptyBody,
                    maxLines = 3,
                    style = TextStyle(color = colors.panelTitleColor, fontSize = 12.sp)
                )
            }
        } else {
            LazyColumn(modifier = GlanceModifier.fillMaxSize()) {
                items(model.folders) { folder ->
                    WidgetFolderRow(folder = folder, model = model, colors = colors)
                }
            }
        }
    }
}

@Composable
private fun WidgetFolderRow(
    folder: WidgetFolderItem,
    model: WidgetUiModel,
    colors: WidgetColors
) {
    Row(
        modifier = GlanceModifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clickable(model.openAppAction),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = folder.displayName,
            maxLines = 1,
            modifier = GlanceModifier.defaultWeight(),
            style = TextStyle(color = colors.panelTitleColor, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        )
        Text(
            text = if (folder.isEnabled) model.folderActiveLabel else model.folderOffLabel,
            maxLines = 1,
            style = TextStyle(
                color = if (folder.isEnabled) colors.ctaBg else colors.panelSubtitleColor,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )
        )
    }
}

@Composable
private fun WidgetCardHeader(model: WidgetUiModel, colors: WidgetColors, showAccount: Boolean) {
    Row(
        modifier = GlanceModifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        WidgetBrandBadge(colors = colors, sizeDp = if (showAccount) 34 else 28)
        Spacer(modifier = GlanceModifier.width(8.dp))
        Column(modifier = GlanceModifier.defaultWeight()) {
            Text(
                text = model.appTitle,
                maxLines = 1,
                style = TextStyle(color = colors.titleColor, fontSize = if (showAccount) 15.sp else 14.sp, fontWeight = FontWeight.Bold)
            )
            if (showAccount && !model.accountLabel.isNullOrBlank()) {
                Text(
                    text = model.accountLabel,
                    maxLines = 1,
                    style = TextStyle(color = colors.subtitleColor, fontSize = 11.sp)
                )
            }
        }
        WidgetStatusChip(label = model.chipLabel, colors = colors)
    }
}

@Composable
private fun WidgetStatsStrip(model: WidgetUiModel, colors: WidgetColors) {
    val backedUpStyle = StatPillStyle(colors.statCardBg, colors.panelTitleColor, colors.panelSubtitleColor)
    val autoStyle = if (model.autoBackupEnabled) {
        StatPillStyle(colors.statActiveBg, colors.statActiveFg, colors.statActiveFg)
    } else {
        StatPillStyle(colors.statCardBg, colors.panelTitleColor, colors.panelSubtitleColor)
    }
    Row(modifier = GlanceModifier.fillMaxWidth()) {
        WidgetStatPill(model.backedUpValue, model.backedUpLabel, backedUpStyle, GlanceModifier.defaultWeight())
        Spacer(modifier = GlanceModifier.width(6.dp))
        WidgetStatPill(
            model.autoStatusValue,
            model.autoStatusLabel,
            autoStyle,
            GlanceModifier.defaultWeight().clickable(model.toggleAutoBackupAction)
        )
    }
}

@Composable
private fun WidgetCardActionsRow(model: WidgetUiModel, colors: WidgetColors, isNarrow: Boolean) {
    Row(
        modifier = GlanceModifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        WidgetPillButton(
            iconRes = model.actionIconRes,
            label = if (isNarrow) model.compactActionLabel else model.cardActionLabel,
            colors = colors,
            onClick = model.primaryAction,
            modifier = GlanceModifier.defaultWeight()
        )
        if (model.showPickAction) {
            Spacer(modifier = GlanceModifier.width(8.dp))
            if (isNarrow) {
                WidgetIconButton(
                    iconRes = R.drawable.ic_widget_pick,
                    contentDescription = model.pickLabel,
                    bgColor = colors.secondaryBg,
                    fgColor = colors.secondaryFg,
                    onClick = model.pickMediaAction
                )
            } else {
                WidgetSecondaryPillButton(
                    iconRes = R.drawable.ic_widget_pick,
                    label = model.pickLabel,
                    colors = colors,
                    onClick = model.pickMediaAction,
                    modifier = GlanceModifier.defaultWeight()
                )
            }
        }
    }
}
