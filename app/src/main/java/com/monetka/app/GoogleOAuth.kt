package com.monetka.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import org.json.JSONObject

object GoogleOAuth {
    const val REDIRECT_SCHEME = "monetka"
    const val REDIRECT_HOST = "auth"
    private const val REDIRECT_URI = "monetka://auth/callback"

    fun start(context: Context) {
        val verifierBytes = ByteArray(64).also { SecureRandom().nextBytes(it) }
        val verifier = Base64.encodeToString(verifierBytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        val challengeBytes = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
        val challenge = Base64.encodeToString(challengeBytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        SessionStore.savePkceVerifier(verifier)
        val url = BuildConfig.SUPABASE_URL.trimEnd('/') +
            "/auth/v1/authorize?provider=google" +
            "&redirect_to=" + enc(REDIRECT_URI) +
            "&code_challenge=" + enc(challenge) +
            "&code_challenge_method=s256"
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }

    fun exchangeCode(code: String) {
        val verifier = SessionStore.takePkceVerifier()
            ?: throw IllegalStateException("Сеанс входа истёк. Нажми «Продолжить с Google» ещё раз.")
        val url = URL(BuildConfig.SUPABASE_URL.trimEnd('/') + "/auth/v1/token?grant_type=pkce")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 20000
            readTimeout = 20000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("apikey", BuildConfig.SUPABASE_PUBLISHABLE_KEY)
        }
        try {
            val body = JSONObject().put("auth_code", code).put("code_verifier", verifier)
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val responseCode = conn.responseCode
            val stream = if (responseCode in 200..299) conn.inputStream else conn.errorStream
            val response = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (responseCode !in 200..299) {
                val detail = runCatching {
                    val json = JSONObject(response)
                    json.optString("msg").ifBlank { json.optString("message") }
                        .ifBlank { json.optString("error_description") }
                        .ifBlank { json.optString("error") }
                }.getOrDefault("")
                throw IllegalStateException(detail.ifBlank { "Ошибка авторизации Google (HTTP $responseCode)" })
            }
            val json = JSONObject(response)
            val access = json.optString("access_token")
            val refresh = json.optString("refresh_token")
            if (access.isBlank() || refresh.isBlank()) throw IllegalStateException("Supabase не вернул токены сессии")
            SessionStore.save(access, refresh)
        } finally {
            conn.disconnect()
        }
    }

    private fun enc(value: String) = URLEncoder.encode(value, "UTF-8")
}
