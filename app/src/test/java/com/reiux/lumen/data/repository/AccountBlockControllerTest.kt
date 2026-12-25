package com.reiux.lumen.data.repository

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import com.reiux.lumen.data.model.AuthFailureKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class AccountBlockControllerTest {

    private class FakeContext : ContextWrapper(null) {
        private val prefs = mutableMapOf<String, FakeSharedPreferences>()
        override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences =
            prefs.getOrPut(name ?: "default") { FakeSharedPreferences() }
        override fun getApplicationContext(): Context = this
        override fun getSystemService(name: String): Any? = null
    }

    @Test
    fun recordPeekGetAndClearBlockRoundTrip() {
        val ctx = FakeContext()
        val settings = SettingsRepository(ctx, ctx.getSharedPreferences("settings", Context.MODE_PRIVATE))
        val controller = AccountBlockController(ctx, settings)

        assertNull(controller.peekAccountBlock("user@example.com"))

        controller.recordBlockAndNotify("user@example.com", AuthFailureKind.SIGN_IN_REQUIRED, "401")
        assertNotNull(controller.peekAccountBlock("USER@example.com"))
        assertEquals(AuthFailureKind.SIGN_IN_REQUIRED, controller.getAccountBlock("user@example.com")?.kind)
        assertEquals(AuthFailureKind.SIGN_IN_REQUIRED, controller.accountBlock.value?.kind)

        controller.clearAccountBlock("user@example.com")
        assertNull(controller.peekAccountBlock("user@example.com"))
        assertNull(controller.accountBlock.value)
    }

    @Test
    fun expiredRateLimitClearsOnGet() {
        val ctx = FakeContext()
        val settings = SettingsRepository(ctx, ctx.getSharedPreferences("settings", Context.MODE_PRIVATE))
        val controller = AccountBlockController(ctx, settings)

        controller.recordBlockAndNotify("user@example.com", AuthFailureKind.RATE_LIMITED, retryAfterSec = -1L)
        assertNull(controller.peekAccountBlock("user@example.com"))
        assertNull(controller.getAccountBlock("user@example.com"))
        assertNull(controller.accountBlock.value)
    }
}
