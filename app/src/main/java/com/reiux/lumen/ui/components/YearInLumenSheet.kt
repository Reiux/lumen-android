package com.reiux.lumen.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.reiux.lumen.R
import com.reiux.lumen.data.repository.BackupStatsSummary
import kotlinx.coroutines.launch
import java.text.DateFormatSymbols
import java.text.NumberFormat
import java.util.Locale

@Composable
fun YearInLumenSheet(
    stats: BackupStatsSummary,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    debugFixtureBar: (@Composable () -> Unit)? = null
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val foldPosture = LocalFoldPosture.current
    val maxHeight = if (foldPosture.isTabletop) foldPosture.tabletopBottomSheetMaxHeight(680.dp) else 680.dp

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier
    ) {
        DialogBlurEffect()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = maxHeight)
                .navigationBarsPadding()
                .padding(horizontal = 24.dp)
                .padding(bottom = 24.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            debugFixtureBar?.invoke()
            if (stats.totalItems <= 0) {
                YearInLumenEmptyState(year = stats.year, onDismiss = onDismiss)
            } else {
                YearInLumenPopulatedContent(stats = stats, onDismiss = onDismiss)
            }
        }
    }
}

@Composable
private fun YearInLumenPopulatedContent(
    stats: BackupStatsSummary,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        YearInLumenHeroCard(stats = stats)
        YearInLumenMetricPair(stats = stats)
        if (stats.accountBreakdown.isNotEmpty()) {
            YearInLumenAccountsList(stats = stats)
        }
        if (stats.legacyVerifiedCount > 0) {
            Text(
                text = stringResource(R.string.year_in_lumen_legacy_note, formatCount(stats.legacyVerifiedCount)),
                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        ExpressiveTonalButton(
            onClick = onDismiss,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(stringResource(R.string.btn_got_it))
        }
    }
}

@Composable
private fun YearInLumenHeroCard(
    stats: BackupStatsSummary,
    modifier: Modifier = Modifier
) {
    val reducedMotion = rememberReducedMotion()
    val enterScale = remember { Animatable(if (reducedMotion) 1f else 0.94f) }
    val enterAlpha = remember { Animatable(if (reducedMotion) 1f else 0f) }
    val spatialSpec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    val effectsSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()

    LaunchedEffect(stats.year, stats.totalItems, reducedMotion) {
        if (reducedMotion) {
            enterScale.snapTo(1f)
            enterAlpha.snapTo(1f)
            return@LaunchedEffect
        }
        launch { enterScale.animateTo(1f, spatialSpec) }
        launch { enterAlpha.animateTo(1f, effectsSpec) }
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = enterScale.value
                scaleY = enterScale.value
                alpha = enterAlpha.value
            },
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.primaryContainer
    ) {
        YearInLumenHeroBody(stats = stats)
    }
}

@Composable
private fun YearInLumenHeroBody(
    stats: BackupStatsSummary,
    modifier: Modifier = Modifier
) {
    val heroCount = if (stats.yearItems > 0) stats.yearItems else stats.totalItems
    val heroBytes = if (stats.yearItems > 0) stats.yearBytes else stats.totalBytes
    val busiestMonthName = stats.busiestMonthIndex?.let { idx ->
        DateFormatSymbols.getInstance(Locale.getDefault()).months.getOrNull(idx)?.takeIf { it.isNotBlank() }
    }
    val itemLabel = if (heroCount == 1) {
        stringResource(R.string.year_in_lumen_item_singular, formatReclaimBytes(heroBytes))
    } else {
        stringResource(R.string.year_in_lumen_item_plural, formatReclaimBytes(heroBytes))
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        YearInLumenHeroTitleRow(year = stats.year)
        Text(
            text = formatCount(heroCount),
            style = MaterialTheme.typography.displayMedium.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = itemLabel,
            style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
        )
        if (busiestMonthName != null && stats.busiestMonthCount > 0) {
            Text(
                text = stringResource(
                    R.string.year_in_lumen_busiest_month,
                    busiestMonthName,
                    formatCount(stats.busiestMonthCount)
                ),
                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.80f)
            )
        }
    }
}

@Composable
private fun YearInLumenHeroTitleRow(year: Int, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = stringResource(R.string.year_in_lumen_title, year),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onPrimaryContainer
        )
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(MaterialShapes.SoftBurst.toShape())
                .background(MaterialTheme.colorScheme.primary),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.AutoAwesome,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@Composable
private fun YearInLumenMetricPair(
    stats: BackupStatsSummary,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        StatTileCard(
            label = stringResource(R.string.year_in_lumen_media_split_label),
            figure = "${formatCount(stats.photoCount)} / ${formatCount(stats.videoCount)}",
            caption = stringResource(R.string.year_in_lumen_media_split_caption),
            modifier = Modifier.weight(1f)
        )
        StatTileCard(
            label = stringResource(R.string.year_in_lumen_dedup_label),
            figure = formatReclaimBytes(stats.dedupSavedBytes),
            caption = stringResource(R.string.year_in_lumen_dedup_caption, formatCount(stats.dedupSavedCount)),
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun StatTileCard(
    label: String,
    figure: String,
    caption: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = figure,
                style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = caption,
                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun YearInLumenAccountsList(
    stats: BackupStatsSummary,
    modifier: Modifier = Modifier
) {
    val accounts = stats.accountBreakdown
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = stringResource(R.string.year_in_lumen_accounts_header),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 6.dp)
        )
        accounts.forEachIndexed { idx, entry ->
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = groupedCardShape(groupPositionOf(idx, accounts.size)),
                color = MaterialTheme.colorScheme.surfaceContainerLow
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = entry.accountEmail,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "${formatCount(entry.itemCount)} · ${formatReclaimBytes(entry.totalBytes)}",
                        style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun YearInLumenEmptyState(
    year: Int,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(MaterialShapes.Clover8Leaf.toShape())
                .background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.CloudDone,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(28.dp)
            )
        }
        Text(
            text = stringResource(R.string.year_in_lumen_title, year),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = stringResource(R.string.year_in_lumen_empty),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(4.dp))
        ExpressiveTonalButton(
            onClick = onDismiss,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(stringResource(R.string.btn_got_it))
        }
    }
}

private fun formatCount(count: Int): String = NumberFormat.getIntegerInstance(Locale.getDefault()).format(count)
