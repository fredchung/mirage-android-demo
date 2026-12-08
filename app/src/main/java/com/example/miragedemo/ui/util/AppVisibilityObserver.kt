package com.example.miragedemo.ui.util

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import android.view.View
import android.view.ViewTreeObserver
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

/**
 * Tracks whether the app is genuinely visible and interactive to the user so camera streaming
 * and Mirage inference immediately stop to save battery whenever:
 * 1. The Activity leaves `RESUMED` state (`ON_PAUSE` / `ON_STOP` — backgrounded, app switcher, lock screen).
 * 2. The device screen turns off (`PowerManager.isInteractive == false` or `ACTION_SCREEN_OFF`).
 * 3. The host Android `View` window becomes invisible (`View.VISIBLE` check).
 */
@Composable
fun rememberIsAppVisibleAndInteractive(): State<Boolean> {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val hostView = LocalView.current

    val powerManager = remember(context) {
        context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    }

    fun evaluateActiveState(
        lifecycleState: Lifecycle.State = lifecycleOwner.lifecycle.currentState,
        screenOverride: Boolean? = null
    ): Boolean {
        val isResumed = lifecycleState.isAtLeast(Lifecycle.State.RESUMED)
        val isScreenOn = screenOverride ?: (powerManager?.isInteractive ?: true)
        val isWindowVisible = hostView.windowVisibility == View.VISIBLE
        return isResumed && isScreenOn && isWindowVisible
    }

    val activeState = remember {
        mutableStateOf(evaluateActiveState())
    }

    DisposableEffect(context, lifecycleOwner, hostView) {
        val lifecycleObserver = LifecycleEventObserver { owner, event ->
            val forcedFalse = event == Lifecycle.Event.ON_PAUSE ||
                event == Lifecycle.Event.ON_STOP ||
                event == Lifecycle.Event.ON_DESTROY
            activeState.value = if (forcedFalse) {
                false
            } else {
                evaluateActiveState(lifecycleState = owner.lifecycle.currentState)
            }
        }
        lifecycleOwner.lifecycle.addObserver(lifecycleObserver)

        val screenReceiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                when (intent?.action) {
                    Intent.ACTION_SCREEN_OFF -> {
                        activeState.value = false
                    }
                    Intent.ACTION_SCREEN_ON,
                    Intent.ACTION_USER_PRESENT -> {
                        activeState.value = evaluateActiveState()
                    }
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        ContextCompat.registerReceiver(
            context,
            screenReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )

        val windowFocusListener = ViewTreeObserver.OnWindowFocusChangeListener {
            activeState.value = evaluateActiveState()
        }
        val globalLayoutListener = ViewTreeObserver.OnGlobalLayoutListener {
            val updated = evaluateActiveState()
            if (activeState.value != updated) {
                activeState.value = updated
            }
        }
        hostView.viewTreeObserver.addOnWindowFocusChangeListener(windowFocusListener)
        hostView.viewTreeObserver.addOnGlobalLayoutListener(globalLayoutListener)

        // Sync initial value on attach
        activeState.value = evaluateActiveState()

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(lifecycleObserver)
            runCatching { context.unregisterReceiver(screenReceiver) }
            if (hostView.viewTreeObserver.isAlive) {
                hostView.viewTreeObserver.removeOnWindowFocusChangeListener(windowFocusListener)
                hostView.viewTreeObserver.removeOnGlobalLayoutListener(globalLayoutListener)
            }
        }
    }

    return activeState
}
