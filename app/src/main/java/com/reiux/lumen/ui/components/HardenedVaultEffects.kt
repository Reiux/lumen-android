package com.reiux.lumen.ui.components

import android.app.Activity
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.reiux.lumen.R
import com.reiux.lumen.ui.theme.HardenedDark
import com.reiux.lumen.ui.theme.HardenedLight
import com.reiux.lumen.util.HardenedAuthGate

private const val GOOGLE_EMBEDDED_SETUP_URL = "https://accounts.google.com/EmbeddedSetup"

@Composable
internal fun isHardenedThemeActive(): Boolean {
    val primary = MaterialTheme.colorScheme.primary
    return primary == HardenedDark.primary || primary == HardenedLight.primary
}

/** Crisp 1dp matte-steel vault hairline active only when Hardened Mode is enabled. */
@Composable
internal fun Modifier.hardenedVaultBorder(
    shape: Shape,
    emphasized: Boolean = false
): Modifier {
    if (!isHardenedThemeActive()) return this
    val alpha = if (emphasized) 0.50f else 0.30f
    return this.border(BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = alpha)), shape)
}

@Composable
internal fun HardenedAccountsGateHost(
    activity: Activity,
    hardenedMode: Boolean,
    content: @Composable () -> Unit
) {
    var unlocked by remember(hardenedMode) { mutableStateOf(false) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, hardenedMode) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) unlocked = false
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    if (!hardenedMode || unlocked) {
        content()
    } else {
        val promptTitle = stringResource(R.string.hardened_auth_accounts_title)
        val promptSubtitle = stringResource(R.string.hardened_auth_accounts_subtitle)
        HardenedAccountsLockedScreen(
            onUnlockClick = {
                HardenedAuthGate.authenticate(
                    activity = activity,
                    title = promptTitle,
                    subtitle = promptSubtitle,
                    onAuthenticated = { unlocked = true }
                )
            }
        )
    }
}

@Composable
internal fun HardenedAccountsLockedScreen(
    onUnlockClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Surface(
            modifier = Modifier
                .widthIn(max = 400.dp)
                .hardenedVaultBorder(RoundedCornerShape(28.dp), emphasized = true),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 28.dp, vertical = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(30.dp))
                }
                Spacer(modifier = Modifier.height(18.dp))
                Text(
                    text = stringResource(R.string.hardened_accounts_locked_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.hardened_accounts_locked_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(22.dp))
                ExpressiveButton(onClick = onUnlockClick) {
                    Icon(Icons.Rounded.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.hardened_accounts_unlock_btn))
                }
            }
        }
    }
}

@Composable
internal fun HardenedTokenGuideCard(modifier: Modifier = Modifier) {
    var expanded by remember { mutableStateOf(true) }
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .hardenedVaultBorder(RoundedCornerShape(18.dp)),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.HelpOutline, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.hardened_token_guide_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
            AnimatedVisibility(visible = expanded) {
                HardenedTokenGuideBody()
            }
        }
    }
}

@Composable
private fun HardenedTokenGuideBody() {
    val context = LocalContext.current
    val copiedToast = stringResource(R.string.hardened_token_guide_link_copied)
    Column(
        modifier = Modifier.padding(top = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = stringResource(R.string.hardened_token_guide_webview_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = stringResource(R.string.hardened_token_guide_steps),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface
        )
        ExpressiveTonalButton(
            onClick = {
                HardenedAuthGate.copySensitiveToClipboard(context, "Google EmbeddedSetup URL", GOOGLE_EMBEDDED_SETUP_URL)
                Toast.makeText(context, copiedToast, Toast.LENGTH_SHORT).show()
            },
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(text = stringResource(R.string.hardened_token_guide_copy_link), style = MaterialTheme.typography.labelMedium)
        }
    }
}

