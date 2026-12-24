package com.hktamizhan.hkaod

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.airbnb.lottie.LottieAnimationView

class SplashActivity : AppCompatActivity() {
    private lateinit var intro: LottieAnimationView
    private var navigated = false
    private val timeout = Runnable { goToMain() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Launching from the home screen again should resume an existing task.
        if (!isTaskRoot && intent.action == Intent.ACTION_MAIN &&
            intent.hasCategory(Intent.CATEGORY_LAUNCHER)
        ) {
            finish()
            return
        }
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_splash)
        intro = findViewById(R.id.introAnimation)
        WindowCompat.getInsetsController(window, intro).hide(WindowInsetsCompat.Type.systemBars())
        intro.setFailureListener { goToMain() }
        intro.addAnimatorListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) = goToMain()
        })
        intro.postDelayed(timeout, 10_000L)
        intro.setAnimation(R.raw.hk_aod_jjk)
        intro.repeatCount = 0
        intro.playAnimation()
    }

    private fun goToMain() {
        if (navigated || isFinishing || isDestroyed) return
        navigated = true
        intro.removeCallbacks(timeout)
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }

    override fun onDestroy() {
        if (::intro.isInitialized) {
            intro.removeCallbacks(timeout)
            intro.removeAllAnimatorListeners()
            intro.cancelAnimation()
        }
        super.onDestroy()
    }
}
