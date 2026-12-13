package com.naveen.mesh_link

import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator

object MeshAnimator {

    // 1. Flash vault card when a locked packet arrives or unlocks
    fun flashVaultCard(view: View) {

        ObjectAnimator.ofFloat(
            view,
            View.ALPHA,
            0.3f,
            1.0f
        ).apply {
            duration = 500L
            start()
        }
    }

    // 2. Pulse radio banner during high-power transmission
    fun pulseRadioBurst(view: View) {

        val scaleX = PropertyValuesHolder.ofFloat(
            View.SCALE_X,
            1.0f,
            1.06f
        )

        val scaleY = PropertyValuesHolder.ofFloat(
            View.SCALE_Y,
            1.0f,
            1.06f
        )

        ObjectAnimator.ofPropertyValuesHolder(
            view,
            scaleX,
            scaleY
        ).apply {
            duration = 200L
            repeatCount = 2
            repeatMode = ObjectAnimator.REVERSE
            interpolator = AccelerateDecelerateInterpolator()
            start()
        }
    }

    // 3. Shake PIN input box when the wrong decryption key is entered
    fun shakeOnWrongKey(view: View) {

        ObjectAnimator.ofFloat(
            view,
            View.TRANSLATION_X,
            0f,
            -16f,
            16f,
            -10f,
            10f,
            0f
        ).apply {
            duration = 400L
            start()
        }
    }
}