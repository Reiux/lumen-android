package com.reiux.lumen.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StagingCleanupProtectionTest {

    private val protectedCanonical = setOf(
        "/data/user/0/com.thecloud/cache/staging/stg_needed/IMG_A.heic"
    )
    private val protectedAbsolute = setOf(
        "/data/user/0/com.thecloud/cache/staging/stg_needed/IMG_A.heic"
    )

    private fun isProtected(canonical: String, absolute: String = canonical) =
        MediaFileReader.isProtectedStagingEntry(
            entryCanonical = canonical,
            entryAbsolute = absolute,
            protectedCanonical = protectedCanonical,
            protectedAbsolute = protectedAbsolute
        )

    @Test
    fun `staging dir holding a queued source is protected`() {
        assertTrue(isProtected("/data/user/0/com.thecloud/cache/staging/stg_needed"))
    }

    @Test
    fun `the queued source itself is protected`() {
        assertTrue(isProtected("/data/user/0/com.thecloud/cache/staging/stg_needed/IMG_A.heic"))
    }

    @Test
    fun `unreferenced staging dir is swept`() {
        assertFalse(isProtected("/data/user/0/com.thecloud/cache/staging/stg_leftover"))
    }

    @Test
    fun `sibling with a shared name prefix is not protected`() {
        assertFalse(isProtected("/data/user/0/com.thecloud/cache/staging/stg_nee"))
        assertFalse(isProtected("/data/user/0/com.thecloud/cache/staging/stg_needed_old"))
    }

    @Test
    fun `absolute path match protects even when canonical differs`() {
        assertTrue(
            isProtected(
                canonical = "/mnt/user/0/emulated/0/../cache/staging/stg_needed",
                absolute = "/data/user/0/com.thecloud/cache/staging/stg_needed"
            )
        )
    }
}
