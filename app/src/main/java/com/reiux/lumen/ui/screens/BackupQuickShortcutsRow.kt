package com.reiux.lumen.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.reiux.lumen.R
import com.reiux.lumen.util.EasterEggsManager

@Composable
internal fun rememberIsYearRecapEligible(isMockMode: Boolean): Boolean {
    if (com.reiux.lumen.util.HardenedModePolicy.isEnabled) return false
    val context = androidx.compose.ui.platform.LocalContext.current
    val verifiedEpochMs by com.reiux.lumen.util.TrustedClock.verifiedEpochMs.collectAsState()
    val inWindow = remember(verifiedEpochMs) { EasterEggsManager.isHolidayRecapWindow() }
    val recapYear = remember(verifiedEpochMs) { EasterEggsManager.recapYearForCalendar() }
    var hasPreDecemberBackup by remember(recapYear) { mutableStateOf(false) }

    LaunchedEffect(inWindow, recapYear, isMockMode) {
        if (isMockMode || !inWindow) return@LaunchedEffect
        val app = context.applicationContext as? com.reiux.lumen.LumenApplication ?: return@LaunchedEffect
        hasPreDecemberBackup = app.uploadRepository.hasBackupBeforeRecapCutoff(recapYear)
    }
    return isMockMode || (inWindow && hasPreDecemberBackup)
}

@Composable
internal fun YearInLumenBannerCard(
    isMockMode: Boolean,
    onOpenYearInLumen: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val settingsRepo = remember(context) {
        (context.applicationContext as? com.reiux.lumen.LumenApplication)?.settingsRepository
    }
    val verifiedEpochMs by com.reiux.lumen.util.TrustedClock.verifiedEpochMs.collectAsState()
    val recapYear = remember(verifiedEpochMs) { EasterEggsManager.recapYearForCalendar() }
    var dismissed by rememberSaveable(recapYear, isMockMode) {
        mutableStateOf(!isMockMode && settingsRepo?.getDismissedYearInLumenYear() == recapYear)
    }
    val visible = rememberIsYearRecapEligible(isMockMode = isMockMode)
    if (!visible || dismissed) return

    Surface(
        onClick = onOpenYearInLumen,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, top = 14.dp, end = 8.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            YearInLumenBannerHeader(
                recapYear = recapYear,
                onDismiss = {
                    dismissed = true
                    if (!isMockMode) settingsRepo?.setDismissedYearInLumenYear(recapYear)
                }
            )
            FilledTonalButton(
                onClick = onOpenYearInLumen,
                shapes = ButtonDefaults.shapes(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 8.dp)
            ) {
                Text(
                    text = stringResource(R.string.year_in_lumen_banner_cta, recapYear),
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.width(6.dp))
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun YearInLumenBannerHeader(
    recapYear: Int,
    onDismiss: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(MaterialShapes.SoftBurst.toShape())
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.AutoAwesome,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(20.dp)
            )
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(top = 2.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = stringResource(R.string.year_in_lumen_banner_title, recapYear),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = stringResource(R.string.year_in_lumen_banner_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        IconButton(
            onClick = onDismiss,
            colors = IconButtonDefaults.iconButtonColors(
                containerColor = Color.Transparent,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant
            ),
            modifier = Modifier.size(36.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = stringResource(R.string.btn_cancel),
                modifier = Modifier.size(18.dp)
            )
        }
    }
}
