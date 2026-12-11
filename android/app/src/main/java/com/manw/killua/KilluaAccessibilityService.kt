package com.manw.killua

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.view.accessibility.AccessibilityEvent

class KilluaAccessibilityService : AccessibilityService() {
    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        KilluaDiagnostics.record(this, "ACCESSIBILITY_CONNECTED")
    }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}
    override fun onDestroy() {
        KilluaDiagnostics.record(this, "ACCESSIBILITY_DISCONNECTED")
        if (instance === this) instance = null
        super.onDestroy()
    }

    fun dispatchRemoteGesture(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long) {
        try {
            val keyguard = getSystemService(KEYGUARD_SERVICE) as KeyguardManager
            if (keyguard.isKeyguardLocked) return
            val metrics = resources.displayMetrics
            val maxX = (metrics.widthPixels - 1).coerceAtLeast(1).toFloat()
            val maxY = (metrics.heightPixels - 1).coerceAtLeast(1).toFloat()
            val sx = (x1.coerceIn(0f, 1f) * metrics.widthPixels).coerceIn(0f, maxX)
            val sy = (y1.coerceIn(0f, 1f) * metrics.heightPixels).coerceIn(0f, maxY)
            val ex = (x2.coerceIn(0f, 1f) * metrics.widthPixels).coerceIn(0f, maxX)
            val ey = (y2.coerceIn(0f, 1f) * metrics.heightPixels).coerceIn(0f, maxY)
            val path = Path().apply { moveTo(sx, sy); lineTo(ex, ey) }
            val stroke = GestureDescription.StrokeDescription(path, 0, durationMs.coerceIn(60L, 1500L))
            val gesture = GestureDescription.Builder().addStroke(stroke).build()
            dispatchGesture(gesture, null, null)
        } catch (e: SecurityException) {
            KilluaDiagnostics.record(this, "GESTURE_SECURITY_EXCEPTION")
        } catch (e: RuntimeException) {
            KilluaDiagnostics.record(this, "GESTURE_RUNTIME_EXCEPTION", e.javaClass.simpleName)
        }
    }

    companion object {
        @Volatile var instance: KilluaAccessibilityService? = null
            private set
    }
}
