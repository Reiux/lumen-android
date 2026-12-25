package com.reiux.lumen.ui.screens.onboarding

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.reiux.lumen.R
import com.reiux.lumen.ui.components.DynamicLumenIcon
import com.reiux.lumen.ui.components.ExpressiveButton
import com.reiux.lumen.ui.components.LocalFoldPosture
import com.reiux.lumen.ui.components.TabletopSplitLayout
import com.reiux.lumen.ui.components.hardenedVaultBorder
import com.reiux.lumen.ui.components.rememberReducedMotion
import kotlinx.coroutines.launch

@Composable
fun OnboardingEditorialScaffold(
    state: OnboardingUiState,
    callbacks: OnboardingCallbacks,
    modifier: Modifier = Modifier,
    stepContent: @Composable (OnboardingStep) -> Unit
) {
    Surface(modifier = modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val foldPosture = LocalFoldPosture.current
            when {
                foldPosture.isTabletop && maxHeight >= 520.dp ->
                    OnboardingTabletopLayout(state, callbacks, stepContent = stepContent)
                maxWidth >= 700.dp ->
                    OnboardingTwoPaneLayout(state, callbacks, maxHeight >= 560.dp, stepContent = stepContent)
                else ->
                    OnboardingPortraitLayout(state, callbacks, stepContent = stepContent)
            }
        }
    }
}

@Composable
private fun OnboardingTabletopLayout(
    state: OnboardingUiState,
    callbacks: OnboardingCallbacks,
    modifier: Modifier = Modifier,
    stepContent: @Composable (OnboardingStep) -> Unit
) {
    TabletopSplitLayout(
        modifier = modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 24.dp, vertical = 12.dp),
        topContent = {
            Column(Modifier.align(Alignment.Center).fillMaxHeight().widthIn(max = 720.dp).fillMaxWidth()) {
                OnboardingHeaderBar(
                    canGoBack = state.currentStep != OnboardingStep.WELCOME,
                    onBack = callbacks.onBack
                )
                Column(
                    Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.Center
                ) {
                    OnboardingEditorialHeader(state.currentStep, state.hardenedMode, isCompactLayout = true)
                }
            }
        },
        bottomContent = {
            Column(Modifier.align(Alignment.Center).fillMaxHeight().widthIn(max = 720.dp).fillMaxWidth()) {
                Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
                    OnboardingStepTransition(state.currentStep, stepContent = stepContent)
                }
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OnboardingSegmentedRail(currentStep = state.currentStep, modifier = Modifier.weight(0.42f))
                    OnboardingBottomDock(state = state, onPrimaryAction = callbacks.onPrimaryAction, modifier = Modifier.weight(0.58f))
                }
            }
        }
    )
}

@Composable
private fun OnboardingTwoPaneLayout(
    state: OnboardingUiState,
    callbacks: OnboardingCallbacks,
    isTallViewport: Boolean,
    modifier: Modifier = Modifier,
    stepContent: @Composable (OnboardingStep) -> Unit
) {
    val paneGap = if (isTallViewport) 32.dp else 24.dp
    val leftWeight = if (isTallViewport) 0.44f else 0.42f
    val paneAlign = if (isTallViewport) Arrangement.Center else Arrangement.Top
    val outerVerticalPad = if (isTallViewport) 12.dp else 8.dp
    Column(
        modifier = modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .wrapContentWidth(Alignment.CenterHorizontally)
            .widthIn(max = 1080.dp)
            .padding(horizontal = 24.dp, vertical = outerVerticalPad)
    ) {
        OnboardingHeaderBar(
            canGoBack = state.currentStep != OnboardingStep.WELCOME,
            onBack = callbacks.onBack
        )
        Spacer(Modifier.height(if (isTallViewport) 8.dp else 4.dp))
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(paneGap)) {
            Column(
                Modifier.weight(leftWeight).fillMaxHeight().verticalScroll(rememberScrollState()),
                verticalArrangement = paneAlign
            ) {
                OnboardingEditorialHeader(state.currentStep, state.hardenedMode, isCompactLayout = !isTallViewport)
            }
            Column(
                Modifier.weight(1f - leftWeight).fillMaxHeight().verticalScroll(rememberScrollState()),
                verticalArrangement = paneAlign
            ) {
                OnboardingStepTransition(state.currentStep, stepContent = stepContent)
            }
        }
        Spacer(Modifier.height(if (isTallViewport) 12.dp else 8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(paneGap),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OnboardingSegmentedRail(currentStep = state.currentStep, modifier = Modifier.weight(leftWeight))
            OnboardingBottomDock(state = state, onPrimaryAction = callbacks.onPrimaryAction, modifier = Modifier.weight(1f - leftWeight))
        }
    }
}

@Composable
private fun OnboardingPortraitLayout(
    state: OnboardingUiState,
    callbacks: OnboardingCallbacks,
    modifier: Modifier = Modifier,
    stepContent: @Composable (OnboardingStep) -> Unit
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .wrapContentWidth(Alignment.CenterHorizontally)
            .widthIn(max = 600.dp)
    ) {
        OnboardingHeaderBar(
            canGoBack = state.currentStep != OnboardingStep.WELCOME,
            onBack = callbacks.onBack,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
        ) {
            OnboardingEditorialHeader(state.currentStep, state.hardenedMode, isCompactLayout = true)
            Spacer(Modifier.height(16.dp))
            OnboardingStepTransition(state.currentStep, stepContent = stepContent)
            Spacer(Modifier.height(16.dp))
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
            OnboardingSegmentedRail(currentStep = state.currentStep)
            Spacer(Modifier.height(12.dp))
            OnboardingBottomDock(state = state, onPrimaryAction = callbacks.onPrimaryAction)
        }
    }
}

@Composable
private fun OnboardingStepTransition(
    step: OnboardingStep,
    modifier: Modifier = Modifier,
    stepContent: @Composable (OnboardingStep) -> Unit
) {
    val reducedMotion = rememberReducedMotion()
    val defaultEffects = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    val fastEffects = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    val defaultSpatial = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    val offsetSpatial = MaterialTheme.motionScheme.defaultSpatialSpec<IntOffset>()

    AnimatedContent(
        targetState = step,
        modifier = modifier.fillMaxWidth(),
        transitionSpec = {
            if (reducedMotion) {
                fadeIn(animationSpec = fastEffects) togetherWith fadeOut(animationSpec = fastEffects)
            } else {
                val direction = if (targetState.ordinal >= initialState.ordinal) 1 else -1
                val enter = fadeIn(animationSpec = defaultEffects) +
                    scaleIn(initialScale = 0.95f, animationSpec = defaultSpatial) +
                    slideInHorizontally(animationSpec = offsetSpatial) { (it * 0.04f * direction).toInt() }
                enter togetherWith fadeOut(animationSpec = fastEffects)
            }
        },
        label = "onboardingStepContent"
    ) { targetStep ->
        stepContent(targetStep)
    }
}

@Composable
fun OnboardingHeaderBar(
    canGoBack: Boolean,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (!canGoBack) {
        Spacer(modifier = modifier.height(12.dp))
        return
    }
    Row(
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start
    ) {
        IconButton(onClick = onBack, modifier = Modifier.minimumInteractiveComponentSize()) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = stringResource(R.string.nav_back),
                tint = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun OnboardingEditorialHeader(
    step: OnboardingStep,
    hardenedMode: Boolean,
    isCompactLayout: Boolean,
    modifier: Modifier = Modifier
) {
    val isExtremeFontScale = LocalDensity.current.fontScale >= 1.5f
    val (titleRes, subtitleRes) = when (step) {
        OnboardingStep.WELCOME -> R.string.onboarding_welcome_title to R.string.onboarding_welcome_desc
        OnboardingStep.PERMISSIONS -> R.string.onboarding_permissions_title to R.string.onboarding_permissions_setup_desc
        OnboardingStep.ACCOUNT_AND_FOLDERS -> R.string.onboarding_account_folders_title to R.string.onboarding_account_folders_desc
        OnboardingStep.READY -> R.string.onboarding_ready_title to R.string.onboarding_ready_desc
    }
    val anchorSize = if (isCompactLayout) 56.dp else 68.dp
    val titleStyle = when {
        isCompactLayout && isExtremeFontScale -> MaterialTheme.typography.headlineSmallEmphasized
        isCompactLayout || isExtremeFontScale -> MaterialTheme.typography.headlineMediumEmphasized
        else -> MaterialTheme.typography.headlineLargeEmphasized
    }
    Column(modifier = modifier.fillMaxWidth(), horizontalAlignment = Alignment.Start) {
        OnboardingStepAnchor(step = step, hardenedMode = hardenedMode, size = anchorSize)
        Spacer(modifier = Modifier.height(if (isCompactLayout) 12.dp else 16.dp))
        Text(text = stringResource(titleRes), style = titleStyle, color = MaterialTheme.colorScheme.onSurface)
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(subtitleRes),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun OnboardingStepAnchor(
    step: OnboardingStep,
    hardenedMode: Boolean,
    size: Dp,
    modifier: Modifier = Modifier
) {
    val effectsSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    AnimatedContent(
        targetState = step,
        modifier = modifier,
        transitionSpec = { fadeIn(effectsSpec) togetherWith fadeOut(effectsSpec) },
        label = "onboardingStepAnchor"
    ) { targetStep ->
        if (targetStep == OnboardingStep.WELCOME) {
            AnimatedWelcomeLumenIcon(size = size)
        } else {
            val shape = when (targetStep) {
                OnboardingStep.PERMISSIONS -> MaterialShapes.SoftBurst.toShape()
                OnboardingStep.ACCOUNT_AND_FOLDERS -> MaterialShapes.Cookie9Sided.toShape()
                OnboardingStep.READY, OnboardingStep.WELCOME -> MaterialShapes.Sunny.toShape()
            }
            val (containerColor, contentColor, icon) = when (targetStep) {
                OnboardingStep.PERMISSIONS -> Triple(
                    MaterialTheme.colorScheme.secondaryContainer,
                    MaterialTheme.colorScheme.onSecondaryContainer,
                    Icons.Rounded.Security
                )
                OnboardingStep.ACCOUNT_AND_FOLDERS -> Triple(
                    MaterialTheme.colorScheme.tertiaryContainer,
                    MaterialTheme.colorScheme.onTertiaryContainer,
                    Icons.Rounded.AccountCircle
                )
                OnboardingStep.READY, OnboardingStep.WELCOME -> Triple(
                    MaterialTheme.colorScheme.primaryContainer,
                    MaterialTheme.colorScheme.onPrimaryContainer,
                    Icons.Rounded.CheckCircle
                )
            }
            Surface(
                modifier = Modifier.size(size).then(if (hardenedMode) Modifier.hardenedVaultBorder(shape) else Modifier),
                shape = shape,
                color = containerColor
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = null, modifier = Modifier.size(size * 0.5f), tint = contentColor)
                }
            }
        }
    }
}

@Composable
private fun AnimatedWelcomeLumenIcon(
    size: Dp,
    modifier: Modifier = Modifier
) {
    val reducedMotion = rememberReducedMotion()
    val scale = remember(reducedMotion) { Animatable(if (reducedMotion) 1f else 0.85f) }
    val rotation = remember(reducedMotion) { Animatable(if (reducedMotion) 0f else -18f) }
    val spatialSpec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()

    LaunchedEffect(reducedMotion) {
        if (reducedMotion) {
            scale.snapTo(1f)
            rotation.snapTo(0f)
        } else {
            launch { scale.animateTo(1f, animationSpec = spatialSpec) }
            launch { rotation.animateTo(0f, animationSpec = spatialSpec) }
        }
    }

    DynamicLumenIcon(
        modifier = modifier,
        size = size,
        rotationAngle = rotation.value,
        scaleFactor = scale.value
    )
}

@Composable
fun OnboardingSegmentedRail(
    currentStep: OnboardingStep,
    modifier: Modifier = Modifier
) {
    val reducedMotion = rememberReducedMotion()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clearAndSetSemantics {},
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        OnboardingStep.entries.forEach { step ->
            OnboardingRailSegment(
                isCurrent = step == currentStep,
                isReached = step.ordinal <= currentStep.ordinal,
                reducedMotion = reducedMotion,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun OnboardingRailSegment(
    isCurrent: Boolean,
    isReached: Boolean,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier
) {
    val targetHeight = if (isCurrent) 6.dp else 4.dp
    val animatedHeight by animateDpAsState(
        targetValue = targetHeight,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "railH"
    )
    val targetColor = if (isReached) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    }
    val color by animateColorAsState(
        targetValue = targetColor,
        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "railColor"
    )
    Box(
        modifier = modifier
            .height(if (reducedMotion) targetHeight else animatedHeight)
            .clip(CircleShape)
            .background(color)
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun OnboardingBottomDock(
    state: OnboardingUiState,
    onPrimaryAction: () -> Unit,
    modifier: Modifier = Modifier
) {
    val action = resolveOnboardingPrimaryAction(state.currentStep, state.mediaPermissionState, state.selectedAccount)
    val reducedMotion = rememberReducedMotion()
    val fastEffects = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    val fastSpatial = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
    val labelRes = when (action) {
        OnboardingPrimaryAction.GRANT_PERMISSIONS -> R.string.onboarding_btn_grant_permissions
        OnboardingPrimaryAction.SET_ACCOUNT_LATER -> R.string.onboarding_btn_set_account_later
        OnboardingPrimaryAction.FINISH -> R.string.onboarding_btn_finish
        OnboardingPrimaryAction.NEXT -> if (state.currentStep == OnboardingStep.WELCOME) {
            R.string.onboarding_btn_get_started
        } else {
            R.string.btn_continue
        }
    }
    AnimatedContent(
        targetState = action to labelRes,
        modifier = modifier.fillMaxWidth(),
        transitionSpec = {
            if (reducedMotion) {
                fadeIn(fastEffects) togetherWith fadeOut(fastEffects)
            } else {
                (fadeIn(fastEffects) + scaleIn(initialScale = 0.96f, animationSpec = fastSpatial)) togetherWith fadeOut(fastEffects)
            }
        },
        label = "onboardingBottomDock"
    ) { (targetAction, targetLabelRes) ->
        val buttonColors = if (targetAction == OnboardingPrimaryAction.SET_ACCOUNT_LATER) {
            ButtonDefaults.filledTonalButtonColors()
        } else {
            ButtonDefaults.buttonColors(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onPrimary)
        }
        ExpressiveButton(
            onClick = onPrimaryAction,
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
            colors = buttonColors
        ) {
            Text(
                text = stringResource(targetLabelRes),
                style = MaterialTheme.typography.titleMediumEmphasized,
                textAlign = TextAlign.Center,
                softWrap = true,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
