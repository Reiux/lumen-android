package com.reiux.lumen.ui.demo

import android.content.Context
import android.content.ContextWrapper
import com.reiux.lumen.data.model.AuthFailureKind
import com.reiux.lumen.data.model.BackupFolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class DemoModeControllerTest {

    private lateinit var scope: CoroutineScope
    private lateinit var controller: DebugDemoModeController

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        controller = DebugDemoModeController(ContextWrapper(null), scope)
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun mockAndShowcaseModesAreMutuallyExclusiveAndPreservesUncommittedMockFolders() {
        assertTrue(controller.isSupported)
        assertFalse(controller.isMockMode.value)
        assertFalse(controller.isShowcaseMode.value)

        // Verify user's uncommitted per-account & deleteAfterBackup mock folders are preserved
        val folders = controller.settings.value.folders
        assertEquals(4, folders.size)
        assertEquals("alex.rivera@gmail.com", folders[0].accountEmail)
        assertTrue(folders[1].deleteAfterBackup)
        assertEquals("qa.tester@lumen.dev", folders[2].accountEmail)

        controller.setMockMode(true)
        assertTrue(controller.isMockMode.value)
        assertFalse(controller.isShowcaseMode.value)
        assertFalse(controller.settings.value.hasShownAccountSwipeNudge)

        controller.setShowcaseMode(true)
        assertTrue(controller.isShowcaseMode.value)
        assertFalse(controller.isMockMode.value)
        assertEquals(88, controller.completedCount.value)
        assertEquals("12.4 MB/s", controller.uploadSpeed.value)

        controller.onDeveloperModeChanged(false)
        assertFalse(controller.isMockMode.value)
        assertFalse(controller.isShowcaseMode.value)
    }

    @Test
    fun mockMutationsOnlyApplyWhileMockModeActive() {
        assertFalse(controller.handleUpdateSettings { it.copy(wifiOnly = false) })
        assertFalse(controller.handleToggleFolder("/sdcard/DCIM/Camera", "alex.rivera@gmail.com", false))
        assertFalse(controller.handleAddAccount())

        controller.setMockMode(true)
        assertTrue(controller.handleUpdateSettings { it.copy(wifiOnly = false) })
        assertFalse(controller.settings.value.wifiOnly)

        assertTrue(controller.handleAddAccount())
        assertEquals(3, controller.accounts.value.size)

        controller.simulateBlock(AuthFailureKind.RATE_LIMITED, "alex.rivera@gmail.com")
        assertNotNull(controller.accountBlock.value)
        controller.clearBlock()
        assertNull(controller.accountBlock.value)

        controller.setMockMode(false)
        assertFalse(controller.isUploading.value)
    }

    @Test
    fun folderAddAndRemoveWorkInMockMode() {
        controller.setMockMode(true)
        val extra = BackupFolder("/sdcard/Pictures/Raw", "Raw", enabled = true, accountEmail = "alex.rivera@gmail.com")
        assertTrue(controller.handleAddFolder(extra, previousAccountEmail = null, albumChangedOrSet = false))
        assertTrue(controller.settings.value.folders.any { it.path == "/sdcard/Pictures/Raw" })

        assertTrue(controller.handleRemoveFolder("/sdcard/Pictures/Raw", "alex.rivera@gmail.com"))
        assertFalse(controller.settings.value.folders.any { it.path == "/sdcard/Pictures/Raw" })
    }
}
