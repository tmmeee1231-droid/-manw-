package com.manw.killua

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.view.accessibility.AccessibilityEvent

class KilluaAccessibilityService : AccessibilityService() {
    override fun onServiceConnected() { instance = this }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}
    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    fun dispatchRemoteGesture(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long) {
        val keyguard = getSystemService(KEYGUARD_SERVICE) as KeyguardManager
        if (keyguard.isKeyguardLocked) return
        val metrics = resources.displayMetrics
        val sx = (x1.coerceIn(0f, 1f) * metrics.widthPixels).coerceIn(0f, metrics.widthPixels.toFloat() - 1f)
        val sy = (y1.coerceIn(0f, 1f) * metrics.heightPixels).coerceIn(0f, metrics.heightPixels.toFloat() - 1f)
        val ex = (x2.coerceIn(0f, 1f) * metrics.widthPixels).coerceIn(0f, metrics.widthPixels.toFloat() - 1f)
        val ey = (y2.coerceIn(0f, 1f) * metrics.heightPixels).coerceIn(0f, metrics.heightPixels.toFloat() - 1f)
        val path = Path().apply { moveTo(sx, sy); lineTo(ex, ey) }
        val stroke = GestureDescription.StrokeDescription(path, 0, durationMs.coerceIn(60L, 1500L))
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        dispatchGesture(gesture, null, null)
    }

    companion object {
        @Volatile var instance: KilluaAccessibilityService? = null
            private set
    }
}
