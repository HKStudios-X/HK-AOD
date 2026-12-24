package com.hktamizhan.hkaod

import android.app.Activity
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

class AODActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setupLockscreen()
        setupWindowFlagsEarly()
        overridePendingTransition(0, 0)
        setContent {
            AODActivityScreen()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        hideSystemBars()
    }

    override fun onResume() {
        super.onResume()
        hideSystemBars()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }


    private fun setupWindowFlagsEarly() {
        @Suppress("DEPRECATION")
        window.addFlags(
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON   or
                    WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON   or
                    WindowManager.LayoutParams.FLAG_FULLSCREEN       or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        )
        window.attributes = window.attributes.apply {
            screenBrightness = settings().aodBrightness()
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        window.statusBarColor = android.graphics.Color.BLACK
        window.navigationBarColor = android.graphics.Color.BLACK
    }

    private fun setupLockscreen() {
        setShowWhenLocked(true)
        setTurnScreenOn(true)
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        // BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE: shows briefly then auto-hides
        // This is the correct behavior for Android 13 — BEHAVIOR_DEFAULT
        // does NOT block gesture nav on API 33
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.isAppearanceLightStatusBars    = false
        controller.isAppearanceLightNavigationBars = false
    }
}

@Composable
fun AODActivityScreen() {
    val context  = LocalContext.current
    val activity = context as? Activity
    val view     = LocalView.current
    LaunchedEffect(Unit) {
        val window = (context as ComponentActivity).window
        WindowInsetsControllerCompat(window, view).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    BackHandler(enabled = true) {}
    AODOverlayScreen(
        isAlwaysOn = context.settings().getBoolean("ambient_enabled", false),
        onDismiss = { activity?.finish() },
        onTimeout = {
            AODService.getService()?.onAODTimeout()
            activity?.finish()
        }
    )
}
