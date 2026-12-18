package com.monetka.app

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object SupabaseAuth {
    fun requestSms(phone: String) {
        request("/auth/v1/otp", JSONObject().put("phone", phone).put("create_user", true))
    }

    fun verifySms(phone: String, code: String) {
        val result = request(
            "/auth/v1/verify",
            JSONObject().put("phone", phone).put("token", code).put("type", "sms")
        )
        val access = result.optString("access_token")
        val refresh = result.optString("refresh_token")
        if (access.isBlank() || refresh.isBlank()) {
            throw IllegalStateException("Сервер не вернул токены сессии")
        }
        SessionStore.save(access, refresh)
    }

    private fun request(path: String, body: JSONObject): JSONObject {
        val url = URL(BuildConfig.SUPABASE_URL.trimEnd('/') + path)
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15000
            readTimeout = 15000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("apikey", BuildConfig.SUPABASE_PUBLISHABLE_KEY)
            setRequestProperty("Authorization", "Bearer ${BuildConfig.SUPABASE_PUBLISHABLE_KEY}")
        }
        try {
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
            val response = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (conn.responseCode !in 200..299) {
                val message = runCatching {
                    val json = JSONObject(response)
                    json.optString("msg").ifBlank { json.optString("message") }
                        .ifBlank { json.optString("error_description") }
                        .ifBlank { json.optString("error") }
                }.getOrDefault("")
                throw IllegalStateException(message.ifBlank { "HTTP ${conn.responseCode}" })
            }
            return JSONObject(response)
        } finally {
            conn.disconnect()
        }
    }
}
