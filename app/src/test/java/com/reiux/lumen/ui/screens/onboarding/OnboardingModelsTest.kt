package com.reiux.lumen.ui.screens.onboarding

import com.reiux.lumen.data.model.BackupFolder
import com.reiux.lumen.data.model.GoogleAccount
import com.reiux.lumen.util.MediaPermissionState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OnboardingModelsTest {

    private val sampleAccount = GoogleAccount(
        email = "reiux@gmail.com",
        credentialString = "Email=reiux@gmail.com&Token=secret",
        displayName = "Rei"
    )

    @Test
    fun stepNavigationCoversAllFourEditorialStepsCleanly() {
        assertNull(previousOnboardingStep(OnboardingStep.WELCOME))
        assertEquals(OnboardingStep.PERMISSIONS, nextOnboardingStep(OnboardingStep.WELCOME))
        assertEquals(OnboardingStep.ACCOUNT_AND_FOLDERS, nextOnboardingStep(OnboardingStep.PERMISSIONS))
        assertEquals(OnboardingStep.READY, nextOnboardingStep(OnboardingStep.ACCOUNT_AND_FOLDERS))
        assertNull(nextOnboardingStep(OnboardingStep.READY))
        assertEquals(OnboardingStep.ACCOUNT_AND_FOLDERS, previousOnboardingStep(OnboardingStep.READY))
    }

    @Test
    fun primaryActionAdaptsToPermissionAndAccountReadiness() {
        assertEquals(
            OnboardingPrimaryAction.NEXT,
            resolveOnboardingPrimaryAction(OnboardingStep.WELCOME, MediaPermissionState.None, null)
        )
        assertEquals(
            OnboardingPrimaryAction.GRANT_PERMISSIONS,
            resolveOnboardingPrimaryAction(OnboardingStep.PERMISSIONS, MediaPermissionState.None, null)
        )
        assertEquals(
            OnboardingPrimaryAction.NEXT,
            resolveOnboardingPrimaryAction(OnboardingStep.PERMISSIONS, MediaPermissionState.PartialOnly, null)
        )
        assertEquals(
            OnboardingPrimaryAction.SET_ACCOUNT_LATER,
            resolveOnboardingPrimaryAction(OnboardingStep.ACCOUNT_AND_FOLDERS, MediaPermissionState.Full, null)
        )
        assertEquals(
            OnboardingPrimaryAction.NEXT,
            resolveOnboardingPrimaryAction(OnboardingStep.ACCOUNT_AND_FOLDERS, MediaPermissionState.Full, sampleAccount)
        )
        assertEquals(
            OnboardingPrimaryAction.FINISH,
            resolveOnboardingPrimaryAction(OnboardingStep.READY, MediaPermissionState.Full, sampleAccount)
        )
    }

    @Test
    fun accountFormattingMasksEmailInHardenedModeAndRoundTripsPendingFolders() {
        assertEquals("reiux@gmail.com", formatOnboardingAccountLabel(sampleAccount, hardenedMode = false))
        assertEquals("r•••x@gmail.com", formatOnboardingAccountLabel(sampleAccount, hardenedMode = true))
        assertEquals("Rei", resolveOnboardingAccountDisplayName(sampleAccount, hardenedMode = true))

        val folder = BackupFolder("/sdcard/DCIM/Camera", "Camera Roll", enabled = false)
        val encoded = encodePendingOnboardingFolder(folder, "reiux@gmail.com")
        val decoded = decodePendingOnboardingFolder(encoded)
        assertEquals("/sdcard/DCIM/Camera", decoded?.path)
        assertEquals("reiux@gmail.com", decoded?.email)
        assertEquals("Camera Roll", decoded?.displayName)
    }

    @Test
    fun resolveOnboardingFoldersMergesStarterDefaultsWithoutDuplicates() {
        val existing = listOf(BackupFolder("/sdcard/DCIM/Camera", "Camera Roll", enabled = true, accountEmail = "reiux@gmail.com"))
        val starters = listOf(
            BackupFolder("/sdcard/DCIM/Camera", "Camera Roll", enabled = false),
            BackupFolder("/sdcard/Pictures/Screenshots", "Screenshots", enabled = false)
        )
        val merged = resolveOnboardingFolders(existing, "reiux@gmail.com", starterDefaults = starters)
        assertEquals(2, merged.size)
        assertEquals(1, countEnabledOnboardingFolders(merged))
    }

    @Test
    fun resolveOnboardingFoldersHandlesWhitespaceEmailAndPrefersScopedEnabledOverUnscopedDisabled() {
        val starters = listOf(
            BackupFolder("/sdcard/Pictures/Screenshots", "Screenshots", enabled = false)
        )
        val blankEmailResolved = resolveOnboardingFolders(
            folders = emptyList(),
            selectedAccountEmail = "   ",
            starterDefaults = starters
        )
        assertEquals(1, blankEmailResolved.size)
        assertNull(blankEmailResolved.single().accountEmail)

        val unscopedDisabled = BackupFolder(
            path = "/sdcard/DCIM/Camera",
            displayName = "Camera Roll",
            enabled = false,
            accountEmail = null
        )
        val scopedEnabled = BackupFolder(
            path = "/sdcard/dcim/camera/",
            displayName = "Camera Roll",
            enabled = true,
            accountEmail = "reiux@gmail.com"
        )
        val deduplicated = resolveOnboardingFolders(
            folders = listOf(unscopedDisabled, scopedEnabled),
            selectedAccountEmail = "reiux@gmail.com",
            starterDefaults = emptyList()
        )
        assertEquals(1, deduplicated.size)
        assertTrue(deduplicated.single().enabled)
        assertEquals("reiux@gmail.com", deduplicated.single().accountEmail)
        assertEquals("/sdcard/dcim/camera/", deduplicated.single().path)
    }
}
