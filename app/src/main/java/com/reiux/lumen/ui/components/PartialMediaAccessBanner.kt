package com.reiux.lumen.ui.components

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.reiux.lumen.R
import com.reiux.lumen.util.openAllFilesAccessSettings
import com.reiux.lumen.util.openAppPermissionsSettings

/**
 * Non-blocking inline warning banner shown when Android 14+ has granted only
 * [com.reiux.lumen.util.MediaPermissionState.PartialOnly] ("Allow limited access").
 *
 * Guides the user to App Settings (to switch to "Allow all") or All Files Access (API 30+)
 * without firing a modal dialog on `ON_RESUME`.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PartialMediaAccessBanner(
    modifier: Modifier = Modifier,
    onOpenAppSettings: (() -> Unit)? = null,
    onOpenAllFilesSettings: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val containerColor = MaterialTheme.colorScheme.tertiaryContainer
    val contentColor = MaterialTheme.colorScheme.onTertiaryContainer

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor)
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Warning,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = stringResource(R.string.partial_media_access_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = contentColor
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = stringResource(R.string.partial_media_access_desc),
                style = MaterialTheme.typography.bodyMedium,
                color = contentColor
            )

            Spacer(modifier = Modifier.height(14.dp))

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ExpressiveButton(
                    onClick = {
                        if (onOpenAppSettings != null) {
                            onOpenAppSettings()
                        } else {
                            context.openAppPermissionsSettings()
                        }
                    },
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Text(stringResource(R.string.partial_media_access_btn_settings))
                }

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    ExpressiveTonalButton(
                        onClick = {
                            if (onOpenAllFilesSettings != null) {
                                onOpenAllFilesSettings()
                            } else {
                                context.openAllFilesAccessSettings()
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Text(stringResource(R.string.partial_media_access_btn_all_files))
                    }
                }
            }
        }
    }
}
