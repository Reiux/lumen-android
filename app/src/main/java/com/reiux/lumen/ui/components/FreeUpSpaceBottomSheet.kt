package com.reiux.lumen.ui.components

import android.app.Activity
import android.os.Build
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.reiux.lumen.R
import com.reiux.lumen.data.repository.FreeUpSpaceUiState
import com.reiux.lumen.data.repository.ReclaimCandidate
import com.reiux.lumen.data.repository.ReclaimFolderSummary
import com.reiux.lumen.data.repository.ReclaimScanResult
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
fun FreeUpSpaceBottomSheet(
    state: FreeUpSpaceUiState,
    onDismiss: () -> Unit,
    onTrashComplete: (Set<String>, Long) -> Unit,
    modifier: Modifier = Modifier,
    onReverifyBatch: (suspend (List<ReclaimCandidate>) -> List<ReclaimCandidate>)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val foldPosture = LocalFoldPosture.current
    val maxSheetHeight = if (foldPosture.isTabletop) foldPosture.tabletopBottomSheetMaxHeight(620.dp) else 620.dp
    var pendingBatch by remember { mutableStateOf<List<ReclaimCandidate>>(emptyList()) }
    var isVerifyingBatch by remember { mutableStateOf(false) }

    val trashLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val batch = pendingBatch
        pendingBatch = emptyList()
        handleTrashActivityResult(context, result.resultCode, batch, state.scanResult, onTrashComplete, onDismiss)
    }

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
                .heightIn(max = maxSheetHeight)
                .navigationBarsPadding()
                .padding(horizontal = 24.dp)
                .padding(bottom = 24.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            FreeUpSpaceHeader()
            FreeUpSpaceBody(
                state = state,
                isVerifyingBatch = isVerifyingBatch,
                onDismiss = onDismiss,
                onLaunchTrash = { scan ->
                    if (isVerifyingBatch) return@FreeUpSpaceBody
                    scope.launch {
                        isVerifyingBatch = true
                        val batch = verifyTrashBatch(scan, onReverifyBatch)
                        isVerifyingBatch = false
                        if (batch.isEmpty()) {
                            Toast.makeText(context, context.getString(R.string.free_up_space_empty_title), Toast.LENGTH_SHORT).show()
                        } else {
                            pendingBatch = batch
                            launchRecoverableTrashRequest(context, batch) { trashLauncher.launch(it) }
                        }
                    }
                }
            )
        }
    }
}

private suspend fun verifyTrashBatch(
    scan: ReclaimScanResult,
    onReverifyBatch: (suspend (List<ReclaimCandidate>) -> List<ReclaimCandidate>)?
): List<ReclaimCandidate> {
    val initialBatch = scan.trashableCandidates.take(MAX_TRASH_BATCH)
    return if (onReverifyBatch != null) onReverifyBatch(initialBatch) else initialBatch
}

@Suppress("LongParameterList")
private fun handleTrashActivityResult(
    context: android.content.Context,
    resultCode: Int,
    batch: List<ReclaimCandidate>,
    scanResult: ReclaimScanResult?,
    onTrashComplete: (Set<String>, Long) -> Unit,
    onDismiss: () -> Unit
) {
    if (resultCode != Activity.RESULT_OK || batch.isEmpty()) return
    val bytes = batch.sumOf { it.fileSize }
    onTrashComplete(batch.map { it.filePath }.toSet(), bytes)
    Toast.makeText(
        context,
        context.getString(R.string.free_up_space_done, batch.size, formatReclaimBytes(bytes)),
        Toast.LENGTH_LONG
    ).show()
    val remainingCount = (scanResult?.trashableCandidates?.size ?: 0) - batch.size
    if (remainingCount <= 0) onDismiss()
}

@Composable
private fun FreeUpSpaceHeader(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.secondaryContainer,
            modifier = Modifier.size(44.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.CleaningServices,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.padding(10.dp)
            )
        }
        Text(
            text = stringResource(R.string.free_up_space_title),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun FreeUpSpaceBody(
    state: FreeUpSpaceUiState,
    isVerifyingBatch: Boolean,
    onDismiss: () -> Unit,
    onLaunchTrash: (ReclaimScanResult) -> Unit,
    modifier: Modifier = Modifier
) {
    val scan = state.scanResult
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        when {
            !state.hasAccount -> Text(
                text = stringResource(R.string.free_up_space_no_account),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            state.isScanning || scan == null -> FreeUpSpaceScanningCard()

            scan.candidates.isEmpty() -> FreeUpSpaceEmptyCard(onDismiss = onDismiss)

            else -> FreeUpSpaceResultsSection(
                scan = scan,
                isVerifyingBatch = isVerifyingBatch,
                onLaunchTrash = { onLaunchTrash(scan) },
                onDismiss = onDismiss
            )
        }
    }
}

@Composable
private fun FreeUpSpaceScanningCard(modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ExpressiveLoadingIndicator(size = 44.dp)
            Text(
                text = stringResource(R.string.free_up_space_scanning),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun FreeUpSpaceEmptyCard(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = stringResource(R.string.free_up_space_empty_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = stringResource(R.string.free_up_space_empty_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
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
private fun FreeUpSpaceResultsSection(
    scan: ReclaimScanResult,
    isVerifyingBatch: Boolean,
    onLaunchTrash: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val trashableCount = scan.trashableCandidates.size
    val batchCount = minOf(trashableCount, MAX_TRASH_BATCH)
    val displayCount = if (trashableCount > 0) trashableCount else scan.candidates.size
    val displayBytes = if (trashableCount > 0) scan.trashableTotalBytes else scan.totalBytes
    val ctaLabel = if (trashableCount > MAX_TRASH_BATCH) {
        stringResource(R.string.free_up_space_move_batch_to_trash, batchCount, trashableCount)
    } else {
        stringResource(R.string.free_up_space_move_to_trash, batchCount)
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        FreeUpSpaceSummaryBanner(itemCount = displayCount, totalBytes = displayBytes)

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            scan.folderSummaries.forEachIndexed { idx, summary ->
                ReclaimFolderSummaryRow(
                    summary = summary,
                    position = groupPositionOf(idx, scan.folderSummaries.size)
                )
            }
        }

        Spacer(modifier = Modifier.height(4.dp))
        ExpressiveButton(
            onClick = onLaunchTrash,
            enabled = !isVerifyingBatch && trashableCount > 0 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R,
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(ctaLabel)
        }
        ExpressiveTextButton(
            onClick = onDismiss,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(stringResource(R.string.btn_cancel))
        }
    }
}

@Composable
private fun FreeUpSpaceSummaryBanner(
    itemCount: Int,
    totalBytes: Long,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.primaryContainer
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = stringResource(
                    R.string.free_up_space_summary,
                    itemCount,
                    formatReclaimBytes(totalBytes)
                ),
                style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
            Text(
                text = stringResource(R.string.free_up_space_trash_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
            )
        }
    }
}

@Composable
private fun ReclaimFolderSummaryRow(
    summary: ReclaimFolderSummary,
    position: GroupPosition,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = groupedCardShape(position),
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Folder,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = summary.folderDisplayName,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = "${summary.itemCount} · ${formatReclaimBytes(summary.totalBytes)}",
                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun launchRecoverableTrashRequest(
    context: android.content.Context,
    batch: List<ReclaimCandidate>,
    onLaunch: (IntentSenderRequest) -> Unit
) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
    val uris = batch.mapNotNull { it.mediaStoreUri }
    if (uris.isEmpty()) return
    try {
        val pending = MediaStore.createTrashRequest(context.contentResolver, uris, true)
        onLaunch(IntentSenderRequest.Builder(pending.intentSender).build())
    } catch (e: Exception) {
        Toast.makeText(context, e.message ?: "Unable to request Trash access", Toast.LENGTH_SHORT).show()
    }
}

internal fun formatReclaimBytes(bytes: Long): String {
    val kb = bytes / 1024.0
    val mb = kb / 1024.0
    val gb = mb / 1024.0
    return when {
        gb >= 1.0 -> String.format(Locale.US, "%.2f GB", gb)
        mb >= 1.0 -> String.format(Locale.US, "%.1f MB", mb)
        kb >= 1.0 -> String.format(Locale.US, "%.0f KB", kb)
        else -> "$bytes B"
    }
}

private const val MAX_TRASH_BATCH = 200
