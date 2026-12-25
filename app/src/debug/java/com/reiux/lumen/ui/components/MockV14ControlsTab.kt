package com.reiux.lumen.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Celebration
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.FlightTakeoff
import androidx.compose.material.icons.rounded.HourglassEmpty
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Immutable
data class MockV14Actions(
    val isTripAlbumActive: Boolean = false,
    val isNewYearSparkleActive: Boolean = false,
    val onPreviewYearInLumen: () -> Unit = {},
    val onPreviewFreeUpSpace: () -> Unit = {},
    val onToggleTripAlbum: () -> Unit = {},
    val onOpenTripAlbumConfig: () -> Unit = {},
    val onToggleNewYearSparkle: () -> Unit = {},
    val onCyclePolicyCondition: () -> Unit = {}
)

@Immutable
internal data class MockV14RowSpec(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val iconBg: Color,
    val iconTint: Color,
    val checked: Boolean? = null,
    val onClick: () -> Unit
)

val LocalMockV14Actions = staticCompositionLocalOf { MockV14Actions() }

@Composable
internal fun MockV14ControlsTab(
    onDismissSheet: () -> Unit,
    modifier: Modifier = Modifier,
    actions: MockV14Actions = LocalMockV14Actions.current
) {
    val rows = buildMockV14Rows(actions = actions, onDismissSheet = onDismissSheet)
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        rows.forEachIndexed { idx, spec ->
            MockV14RowItem(spec = spec, position = groupPositionOf(idx, rows.size))
        }
    }
}

@Composable
private fun buildMockV14Rows(
    actions: MockV14Actions,
    onDismissSheet: () -> Unit
): List<MockV14RowSpec> =
    buildMockV14PreviewRows(actions, onDismissSheet) + buildMockV14ToggleRows(actions)

@Composable
private fun buildMockV14PreviewRows(
    actions: MockV14Actions,
    onDismissSheet: () -> Unit
): List<MockV14RowSpec> {
    val cs = MaterialTheme.colorScheme
    return listOf(
        MockV14RowSpec(
            "Year in Lumen recap",
            "Open the yearly recap sheet with Demo, Empty, and Worst-case data",
            Icons.Rounded.AutoAwesome,
            cs.primaryContainer,
            cs.onPrimaryContainer
        ) {
            onDismissSheet()
            actions.onPreviewYearInLumen()
        },
        MockV14RowSpec(
            "Free up space sheet",
            "Preview the 30-day Trash flow with 148 sample backed-up files",
            Icons.Rounded.CleaningServices,
            cs.secondaryContainer,
            cs.onSecondaryContainer
        ) {
            onDismissSheet()
            actions.onPreviewFreeUpSpace()
        },
        MockV14RowSpec(
            "Event album picker",
            "Open the event album name and duration sheet",
            Icons.Rounded.Tune,
            cs.tertiaryContainer,
            cs.onTertiaryContainer
        ) {
            onDismissSheet()
            actions.onOpenTripAlbumConfig()
        }
    )
}

@Composable
private fun buildMockV14ToggleRows(actions: MockV14Actions): List<MockV14RowSpec> {
    val cs = MaterialTheme.colorScheme
    return listOf(
        MockV14RowSpec(
            "Event album banner",
            "Turn on Holidays 2026 on the Backup screen",
            Icons.Rounded.FlightTakeoff,
            cs.tertiaryContainer,
            cs.onTertiaryContainer,
            checked = actions.isTripAlbumActive,
            onClick = actions.onToggleTripAlbum
        ),
        MockV14RowSpec(
            "New Year sparkles",
            "Preview the golden New Year overlay and theme",
            Icons.Rounded.Celebration,
            cs.primaryContainer,
            cs.onPrimaryContainer,
            checked = actions.isNewYearSparkleActive,
            onClick = actions.onToggleNewYearSparkle
        ),
        MockV14RowSpec(
            "Cycle pause notice",
            "Step through Wi-Fi, hotspot, charger, battery, and quiet hours",
            Icons.Rounded.HourglassEmpty,
            cs.secondaryContainer,
            cs.onSecondaryContainer,
            onClick = actions.onCyclePolicyCondition
        )
    )
}

@Composable
private fun MockV14RowItem(
    spec: MockV14RowSpec,
    position: GroupPosition,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = spec.onClick),
        shape = groupedCardShape(position),
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                modifier = Modifier.size(36.dp),
                shape = RoundedCornerShape(10.dp),
                color = spec.iconBg
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = spec.icon,
                        contentDescription = null,
                        tint = spec.iconTint,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = spec.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = spec.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (spec.checked != null) {
                ExpressiveSwitch(checked = spec.checked, onCheckedChange = { spec.onClick() })
            }
        }
    }
}
