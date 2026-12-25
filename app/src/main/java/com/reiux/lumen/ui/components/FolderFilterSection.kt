package com.reiux.lumen.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.reiux.lumen.R
import com.reiux.lumen.data.model.FolderMediaFilter

@Composable
internal fun FolderFilterSection(
    mediaFilter: FolderMediaFilter,
    maxFileSizeMb: Int,
    onMediaFilterChange: (FolderMediaFilter) -> Unit,
    onMaxFileSizeMbChange: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            MediaFilterChipsRow(mediaFilter = mediaFilter, onMediaFilterChange = onMediaFilterChange)
            MaxSizeChipsRow(maxFileSizeMb = maxFileSizeMb, onMaxFileSizeMbChange = onMaxFileSizeMbChange)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MediaFilterChipsRow(
    mediaFilter: FolderMediaFilter,
    onMediaFilterChange: (FolderMediaFilter) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.folder_filter_label),
            fontWeight = FontWeight.SemiBold,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.height(8.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ExpressiveFilterChip(
                selected = mediaFilter == FolderMediaFilter.ALL,
                onClick = { onMediaFilterChange(FolderMediaFilter.ALL) },
                label = { Text(stringResource(R.string.folder_filter_all)) }
            )
            ExpressiveFilterChip(
                selected = mediaFilter == FolderMediaFilter.PHOTOS_ONLY,
                onClick = { onMediaFilterChange(FolderMediaFilter.PHOTOS_ONLY) },
                label = { Text(stringResource(R.string.folder_filter_photos)) }
            )
            ExpressiveFilterChip(
                selected = mediaFilter == FolderMediaFilter.VIDEOS_ONLY,
                onClick = { onMediaFilterChange(FolderMediaFilter.VIDEOS_ONLY) },
                label = { Text(stringResource(R.string.folder_filter_videos)) }
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MaxSizeChipsRow(
    maxFileSizeMb: Int,
    onMaxFileSizeMbChange: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val sizeOptions = listOf(0, 25, 100, 500)
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.folder_max_size_label),
            fontWeight = FontWeight.SemiBold,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.height(8.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            sizeOptions.forEach { limitMb ->
                ExpressiveFilterChip(
                    selected = maxFileSizeMb == limitMb,
                    onClick = { onMaxFileSizeMbChange(limitMb) },
                    label = {
                        val text = if (limitMb == 0) {
                            stringResource(R.string.folder_max_size_unlimited)
                        } else {
                            stringResource(R.string.folder_max_size_mb, limitMb)
                        }
                        Text(text)
                    }
                )
            }
        }
    }
}
