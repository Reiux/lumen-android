package com.reiux.lumen.ui.components

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.reiux.lumen.R

@Composable
fun AddAccountDialog(
    onDismiss: () -> Unit,
    onSubmitToken: (String) -> Unit,
    onSubmitCredential: (String) -> Unit,
    onClearError: () -> Unit = {},
    isLoading: Boolean,
    errorMessage: String?,
    hasAcknowledgedAccountRisk: Boolean = false,
    onAcknowledgeRisk: () -> Unit = {},
    isManualOnly: Boolean = false
) {
    val hardenedActive = com.reiux.lumen.util.HardenedModePolicy.isEnabled
    val effectiveManualOnly = isManualOnly || hardenedActive
    var showWebView by rememberSaveable { mutableStateOf(false) }
    var input by remember { mutableStateOf("") }
    var revealSecretInput by remember { mutableStateOf(false) }
    val maskTokenInput = hardenedActive && !revealSecretInput
    var isRawCredential by rememberSaveable { mutableStateOf(false) }
    var showManualInput by rememberSaveable(effectiveManualOnly) { mutableStateOf(effectiveManualOnly) }
    var localAcknowledged by rememberSaveable(hasAcknowledgedAccountRisk) { mutableStateOf(hasAcknowledgedAccountRisk) }

    val configuration = LocalConfiguration.current
    val isWideLayout = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE || configuration.screenWidthDp >= 600
    val foldPosture = LocalFoldPosture.current

    if (showWebView && !effectiveManualOnly) {
        GoogleSignInWebViewDialog(
            onDismiss = { showWebView = false },
            onTokenCaptured = { token ->
                showWebView = false
                onSubmitToken(token)
            }
        )
    }

    PredictiveAlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = !isLoading,
            dismissOnClickOutside = !isLoading
        ),
        tabletopPlacement = TabletopDialogPlacement.TOP_HALF,
        fillTabletopHalf = true,
        modifier = if (foldPosture.isTabletop) {
            Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                .padding(horizontal = 4.dp)
        } else {
            Modifier
                .widthIn(min = 280.dp, max = if (isWideLayout) 560.dp else 500.dp)
                .padding(horizontal = 16.dp)
        },
        title = {
            Text(
                text = stringResource(R.string.account_add_dialog_title),
                style = MaterialTheme.typography.headlineSmallEmphasized,
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        text = {
            val scrollState = rememberScrollState()

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(scrollState)
            ) {
                AccountRiskCard(
                    hasAcknowledged = localAcknowledged,
                    onAcknowledge = {
                        localAcknowledged = true
                        onAcknowledgeRisk()
                    }
                )

                Spacer(modifier = Modifier.height(14.dp))

                if (errorMessage != null) {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 16.dp),
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.Error,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.size(24.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = stringResource(R.string.auth_error_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }

                            Spacer(modifier = Modifier.height(6.dp))

                            Text(
                                text = errorMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )

                            Spacer(modifier = Modifier.height(12.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                ExpressiveTonalButton(
                                    onClick = onClearError,
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                                ) {
                                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(stringResource(R.string.btn_try_again))
                                }
                            }
                        }
                    }
                }

                if (!effectiveManualOnly) {
                    ExpressiveButton(
                        onClick = {
                            onClearError()
                            showWebView = true
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp),
                        enabled = !isLoading && localAcknowledged
                    ) {
                        if (isLoading && !showManualInput) {
                            ExpressiveLoadingIndicator(
                                size = 20.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.AccountCircle,
                                contentDescription = null,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                        }
                        Text(
                            text = stringResource(R.string.btn_sign_in_google),
                            style = MaterialTheme.typography.titleMedium
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        HorizontalDivider(modifier = Modifier.weight(1f))
                        Text(
                            text = "  ${stringResource(R.string.divider_or)}  ",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.outline
                        )
                        HorizontalDivider(modifier = Modifier.weight(1f))
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    if (!showManualInput) {
                        ExpressiveTonalButton(
                            onClick = { showManualInput = true },
                            enabled = !isLoading && localAcknowledged,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.Key, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.btn_paste_token_manual))
                        }
                    }
                }

                if (showManualInput) {
                    if (hardenedActive) {
                        HardenedTokenGuideCard()
                        Spacer(modifier = Modifier.height(12.dp))
                    }
                    val trimmedInput = input.trim()
                    val isFormatValid = if (isRawCredential) {
                        com.reiux.lumen.data.repository.AccountRepository.isValidCredentialFormat(trimmedInput)
                    } else {
                        com.reiux.lumen.data.repository.AccountRepository.isValidOAuthTokenFormat(trimmedInput)
                    }
                    val showInlineFormatError = trimmedInput.isNotEmpty() && !isFormatValid
                    Text(
                        text = if (isRawCredential)
                            stringResource(R.string.account_paste_credential_hint)
                        else
                            stringResource(R.string.account_paste_token_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    OutlinedTextField(
                        value = input,
                        onValueChange = {
                            input = it
                            if ((it.contains("androidId=") || it.contains("Token=")) && it.contains("Email=")) {
                                isRawCredential = true
                            } else if (it.trim().removePrefix("oauth_token=").startsWith("oauth2_4/")) {
                                isRawCredential = false
                            }
                        },
                        label = { Text(if (isRawCredential) stringResource(R.string.account_field_credential) else stringResource(R.string.account_field_oauth)) },
                        placeholder = {
                            Text(if (isRawCredential) "Email=...&Token=aas_et/..." else "oauth2_4/...")
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        maxLines = 3,
                        visualTransformation = if (maskTokenInput) PasswordVisualTransformation() else VisualTransformation.None,
                        trailingIcon = if (hardenedActive) {
                            {
                                IconButton(onClick = { revealSecretInput = !revealSecretInput }) {
                                    Icon(
                                        imageVector = if (revealSecretInput) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                        contentDescription = stringResource(
                                            if (revealSecretInput) R.string.cd_hide_token else R.string.cd_show_token
                                        )
                                    )
                                }
                            }
                        } else null,
                        supportingText = if (showInlineFormatError) {
                            {
                                Text(
                                    text = stringResource(
                                        if (isRawCredential) R.string.account_invalid_credential_format
                                        else R.string.account_invalid_oauth_format
                                    )
                                )
                            }
                        } else null,
                        isError = errorMessage != null || showInlineFormatError,
                        enabled = localAcknowledged
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    ExpressiveTextButton(
                        onClick = { isRawCredential = !isRawCredential },
                        modifier = Modifier.align(Alignment.End)
                    ) {
                        Text(
                            text = if (isRawCredential) stringResource(R.string.account_switch_to_oauth) else stringResource(R.string.account_switch_to_credential),
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (showManualInput) {
                val trimmedInput = input.trim()
                val canSubmit = if (isRawCredential) {
                    com.reiux.lumen.data.repository.AccountRepository.isValidCredentialFormat(trimmedInput)
                } else {
                    com.reiux.lumen.data.repository.AccountRepository.isValidOAuthTokenFormat(trimmedInput)
                }
                ExpressiveButton(
                    onClick = {
                        if (isRawCredential) {
                            onSubmitCredential(trimmedInput)
                        } else {
                            onSubmitToken(trimmedInput)
                        }
                    },
                    enabled = canSubmit && !isLoading && localAcknowledged
                ) {
                    if (isLoading) {
                        ExpressiveLoadingIndicator(
                            size = 20.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text(stringResource(R.string.account_btn_connect))
                }
            }
        },
        dismissButton = {
            ExpressiveTextButton(
                onClick = onDismiss,
                enabled = !isLoading
            ) {
                Text(stringResource(R.string.btn_cancel))
            }
        },
        shape = RoundedCornerShape(28.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
    )
}
