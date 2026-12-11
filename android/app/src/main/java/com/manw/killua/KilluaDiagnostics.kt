package com.manw.killua

import android.content.Context
import android.content.Intent
import android.content.ComponentName
import android.provider.Settings
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import org.json.JSONArray
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object KilluaDiagnostics {
    private const val PREFS = "killua_diagnostics"
    private const val EVENTS = "events"
    private const val LAST_CRASH = "last_crash"
    private const val TAG = "KILLUA_DIAG"
    @Volatile private var crashHandlerInstalled = false

    @Synchronized
    fun record(context: Context, event: String, detail: String = "") {
        try {
            val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val now = System.currentTimeMillis()
            val safe = (event + if (detail.isBlank()) "" else ": " + detail)
                .replace(Regex("(?i)(bearer\\s+)[^\\s]+"), "$1[REDACTED]")
                .take(240)
            val old = prefs.getString(EVENTS, "[]") ?: "[]"
            val array = JSONArray(old)
            array.put(SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(now)) + " | " + safe)
            val trimmed = JSONArray()
            for (i in (array.length() - 80).coerceAtLeast(0) until array.length()) trimmed.put(array.getString(i))
            prefs.edit().putString(EVENTS, trimmed.toString()).apply()
            Log.i(TAG, safe)
        } catch (_: Exception) { }
    }

    @Synchronized
    fun installCrashHandler(context: Context) {
        if (crashHandlerInstalled) return
        crashHandlerInstalled = true
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                val frames = throwable.stackTrace.take(18).joinToString("\n") {
                    "  at ${it.className}.${it.methodName}(${it.fileName ?: "?"}:${it.lineNumber})"
                }
                val crash = "time=${Date()}\nthread=${thread.name}\nexception=${throwable.javaClass.name}\n$frames"
                app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(LAST_CRASH, crash.take(5000)).commit()
                record(app, "UNCAUGHT_CRASH", throwable.javaClass.name)
            } catch (_: Exception) { }
            previous?.uncaughtException(thread, throwable)
        }
    }

    fun buildReport(context: Context): String {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val enabledServices = Settings.Secure.getString(app.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
        val component = ComponentName(app, KilluaAccessibilityService::class.java).flattenToString()
        val accessibility = enabledServices.split(':').any { it.equals(component, ignoreCase = true) }
        val notifications = Build.VERSION.SDK_INT < 33 ||
            app.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        val events = try { JSONArray(prefs.getString(EVENTS, "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
        val eventLines = (0 until events.length()).mapNotNull { i -> events.optString(i).takeIf { it.isNotBlank() } }
        val version = try {
            app.packageManager.getPackageInfo(app.packageName, 0).versionName ?: "unknown"
        } catch (_: Exception) { "unknown" }
        return buildString {
            appendLine("KILLUA DIAGNOSTIC REPORT")
            appendLine("Generated: ${Date()}")
            appendLine("App: $version")
            appendLine("Android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("Accessibility enabled: $accessibility")
            appendLine("Notifications allowed: $notifications")
            appendLine("Paired locally: ${PairingApi.isPaired(app)}")
            appendLine()
            appendLine("LAST CRASH:")
            appendLine(prefs.getString(LAST_CRASH, "No saved crash detected.") ?: "No saved crash detected.")
            appendLine()
            appendLine("RECENT EVENTS:")
            if (eventLines.isEmpty()) appendLine("No events recorded.")
            else eventLines.forEach { appendLine(it) }
            appendLine()
            appendLine("Privacy: this report excludes screen images, camera, microphone, pairing codes and device tokens.")
        }
    }

    fun shareReport(context: Context) {
        val report = buildReport(context)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "KILLUA diagnostic report")
            putExtra(Intent.EXTRA_TEXT, report)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, "مشاركة تقرير كيلوا").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
