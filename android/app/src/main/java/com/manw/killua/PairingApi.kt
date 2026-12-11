package com.manw.killua

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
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
import android.util.Base64

private const val PAIRING_ENDPOINT = "https://jxfddexgywjnivghndpj.supabase.co/functions/v1/device-pairing"
private const val KEY_ALIAS = "killua_device_token_key"

object PairingApi {
    private fun prefs(context: Context) = context.getSharedPreferences("killua_pairing", Context.MODE_PRIVATE)

    private fun installId(context: Context): String {
        val p = prefs(context)
        val old = p.getString("install_id", null)
        if (old != null) return old
        val fresh = UUID.randomUUID().toString().replace("-", "")
        p.edit().putString("install_id", fresh).apply()
        return fresh
    }

    private fun secretKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    private fun saveDeviceToken(context: Context, token: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val encrypted = cipher.doFinal(token.toByteArray(Charsets.UTF_8))
        prefs(context).edit()
            .putString("device_token_enc", Base64.encodeToString(encrypted, Base64.NO_WRAP))
            .putString("device_token_iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .apply()
    }

    fun isPaired(context: Context): Boolean =
        prefs(context).contains("device_token_enc") && prefs(context).contains("device_id")

    suspend fun claim(context: Context, code: String): String = withContext(Dispatchers.IO) {
        val connection = (URL(PAIRING_ENDPOINT).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15000
            readTimeout = 15000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("apikey", BuildConfig.SUPABASE_ANON_KEY)
        }
        try {
            val payload = JSONObject()
                .put("action", "claim_code")
                .put("code", code)
                .put("install_id", installId(context))
                .put("device_name", "${Build.MANUFACTURER} ${Build.MODEL}".take(80))
            connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            val result = JSONObject(body.ifBlank { "{}" })
            if (status !in 200..299 || result.optBoolean("ok").not()) {
                throw IllegalStateException(result.optString("error").ifBlank { "تعذر الاتصال بخدمة الربط ($status)" })
            }
            val token = result.optString("device_token")
            val deviceId = result.optString("device_id")
            if (token.isBlank() || deviceId.isBlank()) throw IllegalStateException("استجابة الخادم غير مكتملة")
            saveDeviceToken(context, token)
            prefs(context).edit().putString("device_id", deviceId).apply()
            "تم إرسال طلب الربط بنجاح. افتح لوحة كيلوا ووافق على هذا الجهاز."
        } finally {
            connection.disconnect()
        }
    }
}
