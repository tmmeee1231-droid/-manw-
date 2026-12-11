package com.manw.killua

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private const val PAIRING_ENDPOINT = "https://jxfddexgywjnivghndpj.supabase.co/functions/v1/device-pairing"
private const val KEY_ALIAS = "killua_device_token_key"

object PairingApi {
    private fun prefs(context: Context) = context.getSharedPreferences("killua_pairing", Context.MODE_PRIVATE)
    private fun installId(context: Context): String {
        val p = prefs(context)
        p.getString("install_id", null)?.let { return it }
        val fresh = UUID.randomUUID().toString().replace("-", "")
        p.edit().putString("install_id", fresh).apply()
        return fresh
    }
    private fun secretKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        try {
            (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        } catch (_: Exception) {
            try { store.deleteEntry(KEY_ALIAS) } catch (_: Exception) { }
        }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true).build())
        return generator.generateKey()
    }
    private fun saveDeviceCredentials(context: Context, token: String, deviceId: String) {
        var lastError: Exception? = null
        repeat(2) { attempt ->
            try {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.ENCRYPT_MODE, secretKey())
                val encrypted = cipher.doFinal(token.toByteArray(Charsets.UTF_8))
                val saved = prefs(context).edit()
                    .putString("device_token_enc", Base64.encodeToString(encrypted, Base64.NO_WRAP))
                    .putString("device_token_iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
                    .putString("device_id", deviceId)
                    .commit()
                if (!saved) error("تعذر حفظ بيانات الربط على الهاتف")
                KilluaDiagnostics.record(context, "PAIRING_CREDENTIALS_SAVED")
                return
            } catch (e: Exception) {
                lastError = e
                KilluaDiagnostics.record(context, "PAIRING_CREDENTIALS_SAVE_FAILED", "attempt=${attempt + 1};type=${e.javaClass.simpleName}")
                if (attempt == 0) {
                    try { KeyStore.getInstance("AndroidKeyStore").apply { load(null); deleteEntry(KEY_ALIAS) } }
                    catch (_: Exception) { }
                }
            }
        }
        throw IllegalStateException("وصل طلب الربط للخادم لكن تعذر حفظ بياناته على الهاتف. أعد المحاولة بعد تحديث التطبيق.", lastError)
    }
    private fun readDeviceToken(context: Context): String {
        val p = prefs(context)
        val encrypted = p.getString("device_token_enc", null) ?: error("لا توجد بيانات ربط محفوظة")
        val iv = p.getString("device_token_iv", null) ?: error("بيانات الربط غير مكتملة")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)))
        return String(cipher.doFinal(Base64.decode(encrypted, Base64.NO_WRAP)), Charsets.UTF_8)
    }
    fun isPaired(context: Context): Boolean = prefs(context).contains("device_token_enc") && prefs(context).contains("device_id")
    fun clearPairing(context: Context) {
        prefs(context).edit().remove("device_token_enc").remove("device_token_iv").remove("device_id").apply()
    }
    private suspend fun post(payload: JSONObject): JSONObject = withContext(Dispatchers.IO) {
        val connection = (URL(PAIRING_ENDPOINT).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"; connectTimeout = 15000; readTimeout = 15000; doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("apikey", BuildConfig.SUPABASE_ANON_KEY)
        }
        try {
            connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            val result = JSONObject(body.ifBlank { "{}" })
            if (status !in 200..299 || !result.optBoolean("ok")) {
                throw IllegalStateException(result.optString("error").ifBlank { "تعذر الاتصال بخدمة كيلوا ($status)" })
            }
            result
        } finally { connection.disconnect() }
    }
    suspend fun claim(context: Context, code: String): String {
        KilluaDiagnostics.record(context, "PAIRING_CLAIM_STARTED")
        val result = post(JSONObject().put("action", "claim_code").put("code", code)
            .put("install_id", installId(context)).put("device_name", "${Build.MANUFACTURER} ${Build.MODEL}".take(80)))
        KilluaDiagnostics.record(context, "PAIRING_SERVER_ACCEPTED")
        val token = result.optString("device_token")
        val deviceId = result.optString("device_id")
        if (token.isBlank() || deviceId.isBlank()) {
            KilluaDiagnostics.record(context, "PAIRING_RESPONSE_INCOMPLETE")
            error("استجابة الخادم غير مكتملة")
        }
        saveDeviceCredentials(context, token, deviceId)
        return "تم إرسال طلب الربط. افتح لوحة كيلوا ووافق على الجهاز."
    }
    private fun deviceCredentials(context: Context): Pair<String, String> {
        val p = prefs(context)
        return (p.getString("device_id", null) ?: error("لا يوجد جهاز مرتبط")) to readDeviceToken(context)
    }

    suspend fun requestedSessions(context: Context): List<JSONObject> {
        val (id, token) = deviceCredentials(context)
        val result = post(JSONObject().put("action", "device_sessions").put("device_id", id).put("device_token", token))
        val array = result.optJSONArray("sessions") ?: org.json.JSONArray()
        return (0 until array.length()).mapNotNull { array.optJSONObject(it) }
    }

    suspend fun pollDeviceSignals(context: Context, sessionId: String): List<JSONObject> {
        val (id, token) = deviceCredentials(context)
        val result = post(JSONObject().put("action", "device_poll_signals").put("device_id", id)
            .put("device_token", token).put("session_id", sessionId))
        val array = result.optJSONArray("signals") ?: org.json.JSONArray()
        return (0 until array.length()).mapNotNull { array.optJSONObject(it) }
    }

    suspend fun sendDeviceSignal(context: Context, sessionId: String, payload: JSONObject) {
        val (id, token) = deviceCredentials(context)
        post(JSONObject().put("action", "device_send_signal").put("device_id", id)
            .put("device_token", token).put("session_id", sessionId).put("payload", payload))
    }

    suspend fun endDeviceSession(context: Context, sessionId: String) {
        val (id, token) = deviceCredentials(context)
        post(JSONObject().put("action", "device_end_session").put("device_id", id)
            .put("device_token", token).put("session_id", sessionId))
    }

    suspend fun checkStatus(context: Context): String {
        val deviceId = prefs(context).getString("device_id", null) ?: error("لا يوجد جهاز مرتبط")
        val result = post(JSONObject().put("action", "check_device_status").put("device_id", deviceId)
            .put("device_token", readDeviceToken(context)))
        return result.optString("status", "unknown")
    }
}
