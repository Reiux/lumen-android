package com.reiux.lumen.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaPermissionStateTest {

    @Test
    fun `api 26 to 29 ignores allFiles and modern media flags`() {
        for (sdk in listOf(26, 28, 29)) {
            assertEquals(
                MediaPermissionState.None,
                MediaPermissionState.classify(
                    sdkInt = sdk,
                    hasAllFiles = true,
                    hasReadExternal = false,
                    hasReadImages = true,
                    hasReadVideo = true,
                    hasUserSelected = true
                )
            )
            assertEquals(
                MediaPermissionState.Full,
                MediaPermissionState.classify(
                    sdkInt = sdk,
                    hasAllFiles = false,
                    hasReadExternal = true,
                    hasReadImages = false,
                    hasReadVideo = false,
                    hasUserSelected = false
                )
            )
        }
    }

    @Test
    fun `api 30 to 32 grants Full on hasAllFiles or hasReadExternal`() {
        for (sdk in listOf(30, 31, 32)) {
            assertEquals(
                MediaPermissionState.Full,
                MediaPermissionState.classify(
                    sdkInt = sdk,
                    hasAllFiles = true,
                    hasReadExternal = false,
                    hasReadImages = false,
                    hasReadVideo = false,
                    hasUserSelected = false
                )
            )
            assertEquals(
                MediaPermissionState.Full,
                MediaPermissionState.classify(
                    sdkInt = sdk,
                    hasAllFiles = false,
                    hasReadExternal = true,
                    hasReadImages = false,
                    hasReadVideo = false,
                    hasUserSelected = false
                )
            )
            assertEquals(
                MediaPermissionState.None,
                MediaPermissionState.classify(
                    sdkInt = sdk,
                    hasAllFiles = false,
                    hasReadExternal = false,
                    hasReadImages = true,
                    hasReadVideo = true,
                    hasUserSelected = true
                )
            )
        }
    }

    @Test
    fun `api 33 requires images or video or allFiles and ignores readExternal and userSelected`() {
        assertEquals(
            MediaPermissionState.Full,
            MediaPermissionState.classify(
                sdkInt = 33,
                hasAllFiles = true,
                hasReadExternal = false,
                hasReadImages = false,
                hasReadVideo = false,
                hasUserSelected = false
            )
        )
        assertEquals(
            MediaPermissionState.Full,
            MediaPermissionState.classify(
                sdkInt = 33,
                hasAllFiles = false,
                hasReadExternal = false,
                hasReadImages = true,
                hasReadVideo = false,
                hasUserSelected = false
            )
        )
        assertEquals(
            MediaPermissionState.Full,
            MediaPermissionState.classify(
                sdkInt = 33,
                hasAllFiles = false,
                hasReadExternal = false,
                hasReadImages = false,
                hasReadVideo = true,
                hasUserSelected = false
            )
        )
        assertEquals(
            MediaPermissionState.None,
            MediaPermissionState.classify(
                sdkInt = 33,
                hasAllFiles = false,
                hasReadExternal = true,
                hasReadImages = false,
                hasReadVideo = false,
                hasUserSelected = true
            )
        )
    }

    @Test
    fun `api 34 to 37 distinguishes Full PartialOnly and None`() {
        for (sdk in listOf(34, 35, 36, 37)) {
            assertEquals(
                MediaPermissionState.Full,
                MediaPermissionState.classify(
                    sdkInt = sdk,
                    hasAllFiles = true,
                    hasReadExternal = false,
                    hasReadImages = false,
                    hasReadVideo = false,
                    hasUserSelected = false
                )
            )
            assertEquals(
                MediaPermissionState.Full,
                MediaPermissionState.classify(
                    sdkInt = sdk,
                    hasAllFiles = false,
                    hasReadExternal = false,
                    hasReadImages = true,
                    hasReadVideo = false,
                    hasUserSelected = true
                )
            )
            assertEquals(
                MediaPermissionState.Full,
                MediaPermissionState.classify(
                    sdkInt = sdk,
                    hasAllFiles = false,
                    hasReadExternal = false,
                    hasReadImages = false,
                    hasReadVideo = true,
                    hasUserSelected = false
                )
            )
            assertEquals(
                MediaPermissionState.PartialOnly,
                MediaPermissionState.classify(
                    sdkInt = sdk,
                    hasAllFiles = false,
                    hasReadExternal = true,
                    hasReadImages = false,
                    hasReadVideo = false,
                    hasUserSelected = true
                )
            )
            assertEquals(
                MediaPermissionState.None,
                MediaPermissionState.classify(
                    sdkInt = sdk,
                    hasAllFiles = false,
                    hasReadExternal = true,
                    hasReadImages = false,
                    hasReadVideo = false,
                    hasUserSelected = false
                )
            )
        }
    }

    @Test
    fun `state helper properties match enum values`() {
        assertTrue(MediaPermissionState.Full.isFull)
        assertTrue(MediaPermissionState.Full.hasAnyAccess)
        assertFalse(MediaPermissionState.Full.isPartialOnly)

        assertFalse(MediaPermissionState.PartialOnly.isFull)
        assertTrue(MediaPermissionState.PartialOnly.hasAnyAccess)
        assertTrue(MediaPermissionState.PartialOnly.isPartialOnly)

        assertFalse(MediaPermissionState.None.isFull)
        assertFalse(MediaPermissionState.None.hasAnyAccess)
        assertFalse(MediaPermissionState.None.isPartialOnly)
    }
}
