package com.reiux.lumen.ui.demo

import android.content.Context
import kotlinx.coroutines.CoroutineScope

fun createDemoModeController(appContext: Context, scope: CoroutineScope): DemoModeController =
    DebugDemoModeController(appContext, scope)
