package com.monetka.app

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class MonetkaProfile(
    val id: String,
    val username: String?,
    val displayName: String
)

object SocialRepository {
    private fun request(path: String, method: String = "GET", body: JSONObject? = null, prefer: String? = null): String {
        val token = SessionStore.accessToken() ?: throw IllegalStateException("Сессия истекла. Войди через Google ещё раз.")
        val endpoint = URL(BuildConfig.SUPABASE_URL.trimEnd('/') + path)
        val conn = (endpoint.openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15000
            readTimeout = 15000
            setRequestProperty("apikey", BuildConfig.SUPABASE_PUBLISHABLE_KEY)
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Accept", "application/json")
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }
            if (prefer != null) setRequestProperty("Prefer", prefer)
        }
        try {
            if (body != null) conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val response = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val detail = runCatching { JSONObject(response).optString("message").ifBlank { JSONObject(response).optString("hint") } }.getOrDefault("")
                throw IllegalStateException(detail.ifBlank { "Ошибка сервера (HTTP $code)" })
            }
            return response
        } finally { conn.disconnect() }
    }

    fun loadMyProfile(): MonetkaProfile {
        val user = JSONObject(request("/auth/v1/user"))
        val id = user.getString("id")
        val rows = JSONArray(request("/rest/v1/profiles?id=eq.${enc(id)}&select=id,username,display_name"))
        if (rows.length() == 0) {
            val meta = user.optJSONObject("user_metadata") ?: JSONObject()
            val name = meta.optString("full_name").ifBlank { meta.optString("name") }
            request("/rest/v1/profiles", "POST", JSONObject().put("id", id).put("display_name", name), "return=minimal")
            return MonetkaProfile(id, null, name)
        }
        return rows.getJSONObject(0).toProfile()
    }

    fun saveMyProfile(displayName: String, username: String) {
        val cleanName = displayName.trim()
        val cleanUsername = username.trim().removePrefix("@").lowercase()
        require(cleanName.length in 2..60) { "Укажи имя и фамилию (от 2 до 60 символов)." }
        require(cleanUsername.matches(Regex("^[a-z0-9_]{3,24}$"))) { "Никнейм: 3–24 символа, латинские буквы, цифры или _." }
        val user = JSONObject(request("/auth/v1/user"))
        val body = JSONObject().put("id", user.getString("id"))
            .put("display_name", cleanName).put("username", cleanUsername)
        request("/rest/v1/profiles?id=eq.${enc(user.getString("id"))}", "PATCH", body, "return=minimal")
    }

    fun searchUsers(query: String): List<MonetkaProfile> {
        val term = query.trim()
        if (term.length < 2) return emptyList()
        val filter = "(username.ilike.*$term*,display_name.ilike.*$term*)"
        val path = "/rest/v1/profiles?select=id,username,display_name&or=${enc(filter)}&limit=30"
        val rows = JSONArray(request(path))
        return (0 until rows.length()).map { rows.getJSONObject(it).toProfile() }
            .filter { it.id != currentUserId() }
    }

    fun createDirectConversation(otherUserId: String): String {
        val result = JSONObject(request(
            "/rest/v1/rpc/create_direct_conversation",
            "POST",
            JSONObject().put("target_user_id", otherUserId)
        ))
        return result.optString("conversation_id").ifBlank { result.optString("id") }
    }

    private fun currentUserId(): String = JSONObject(request("/auth/v1/user")).getString("id")
    private fun JSONObject.toProfile() = MonetkaProfile(getString("id"), optString("username").ifBlank { null }, optString("display_name"))
    private fun enc(value: String) = URLEncoder.encode(value, "UTF-8")
}
