package com.reiux.lumen.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FlightTakeoff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.reiux.lumen.R
import com.reiux.lumen.data.model.ActiveAlbumOverride
import com.reiux.lumen.data.model.TripAlbumSheetState
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Composable
fun TripAlbumActiveBanner(
    override: ActiveAlbumOverride,
    onEdit: () -> Unit,
    onEndEarly: () -> Unit,
    modifier: Modifier = Modifier
) {
    val dateStr = SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(override.expiresAtEpochMs))
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.FlightTakeoff,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.size(20.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = override.albumTitle,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = stringResource(R.string.trip_album_active_until, dateStr),
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            ExpressiveTextButton(
                onClick = onEdit,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(stringResource(R.string.trip_album_edit))
            }
            ExpressiveTextButton(
                onClick = onEndEarly,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(stringResource(R.string.trip_album_end))
            }
        }
    }
}

@Composable
fun TripAlbumConfigSheet(
    state: TripAlbumSheetState,
    onSave: (ActiveAlbumOverride) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val foldPosture = LocalFoldPosture.current
    val maxHeight = if (foldPosture.isTabletop) foldPosture.tabletopBottomSheetMaxHeight(540.dp) else 540.dp

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier
    ) {
        DialogBlurEffect()
        TripAlbumConfigSheetBody(
            state = state,
            onSave = onSave,
            onClear = onClear,
            onDismiss = onDismiss,
            modifier = Modifier.heightIn(max = maxHeight)
        )
    }
}

@Composable
private fun TripAlbumConfigSheetBody(
    state: TripAlbumSheetState,
    onSave: (ActiveAlbumOverride) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    var albumName by rememberSaveable(state.currentOverride?.albumTitle) {
        mutableStateOf(state.currentOverride?.albumTitle ?: defaultHolidayAlbumName())
    }
    var selectedDays by rememberSaveable { mutableIntStateOf(7) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp)
            .padding(bottom = 24.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = stringResource(R.string.trip_album_title),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = stringResource(R.string.trip_album_desc),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        OutlinedTextField(
            value = albumName,
            onValueChange = { albumName = it.take(80) },
            label = { Text(stringResource(R.string.trip_album_name_label)) },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        )
        TripDurationChips(selectedDays = selectedDays, onSelectDays = { selectedDays = it })
        TripAlbumSheetActions(
            canSave = albumName.trim().isNotEmpty(),
            hasExisting = state.currentOverride?.isActive() == true,
            onSave = {
                val expiresAt = System.currentTimeMillis() + (selectedDays.toLong() * MILLIS_PER_DAY)
                onSave(ActiveAlbumOverride(albumName.trim(), expiresAt, state.accountEmail))
                onDismiss()
            },
            onClear = {
                onClear()
                onDismiss()
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TripDurationChips(
    selectedDays: Int,
    onSelectDays: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val options = listOf(3, 7, 14, 30)
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.trip_album_duration_label),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(8.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            options.forEach { days ->
                ExpressiveFilterChip(
                    selected = selectedDays == days,
                    onClick = { onSelectDays(days) },
                    label = { Text(stringResource(R.string.trip_album_days, days)) }
                )
            }
        }
    }
}

@Composable
private fun TripAlbumSheetActions(
    canSave: Boolean,
    hasExisting: Boolean,
    onSave: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (hasExisting) {
            ExpressiveTonalButton(
                onClick = onClear,
                modifier = Modifier.weight(1f)
            ) {
                Text(stringResource(R.string.trip_album_end))
            }
        }
        ExpressiveButton(
            onClick = onSave,
            enabled = canSave,
            modifier = Modifier.weight(1f)
        ) {
            Icon(Icons.Rounded.FlightTakeoff, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(stringResource(R.string.trip_album_activate))
        }
    }
}

private fun defaultHolidayAlbumName(): String {
    val year = Calendar.getInstance().get(Calendar.YEAR)
    return "Holidays $year"
}

private const val MILLIS_PER_DAY = 24L * 60L * 60L * 1000L
