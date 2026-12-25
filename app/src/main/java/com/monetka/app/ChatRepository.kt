package com.monetka.app

import org.json.JSONArray
import org.json.JSONObject
import android.util.Base64
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

internal data class MonetkaConversation(
    val id: String,
    val title: String,
    val subtitle: String,
    val updatedAt: String
)

internal data class MonetkaMessagePreview(
    val id: String,
    val senderId: String,
    val messageType: String,
    val encryptedPayload: String,
    val clientMessageId: String,
    val attachmentPath: String?,
    val createdAt: String
)

/**
 * Reads only encrypted message envelopes. Plaintext is never requested from Supabase.
 * Message sending/decryption stays disabled until the Signal session layer is complete.
 */
internal object ChatRepository {
    private fun request(path: String, method: String = "GET", payload: String? = null, prefer: String? = null): String {
        val token = SessionStore.accessToken()
            ?: throw IllegalStateException("Сессия истекла. Войди через Google ещё раз.")
        val connection = (URL(BuildConfig.SUPABASE_URL.trimEnd('/') + path)
            .openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15000
            readTimeout = 15000
            setRequestProperty("apikey", BuildConfig.SUPABASE_PUBLISHABLE_KEY)
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Accept", "application/json")
            if (payload != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }
            if (prefer != null) setRequestProperty("Prefer", prefer)
        }
        try {
            if (payload != null) connection.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val detail = runCatching { JSONObject(body).optString("message") }.getOrDefault("")
                throw IllegalStateException(detail.ifBlank { "Ошибка загрузки чатов (HTTP $code)" })
            }
            return body
        } finally {
            connection.disconnect()
        }
    }

    fun loadConversations(): List<MonetkaConversation> {
        val userId = JSONObject(request("/auth/v1/user")).getString("id")
        val memberships = JSONArray(request(
            "/rest/v1/conversation_members?select=conversation_id,conversations(id,kind,title,created_at)&user_id=eq.${enc(userId)}&order=joined_at.desc"
        ))
        val result = mutableListOf<MonetkaConversation>()
        for (index in 0 until memberships.length()) {
            val membership = memberships.getJSONObject(index)
            val conversationId = membership.getString("conversation_id")
            val conversation = membership.optJSONObject("conversations") ?: continue
            val otherMembers = JSONArray(request(
                "/rest/v1/conversation_members?select=user_id&conversation_id=eq.${enc(conversationId)}&user_id=neq.${enc(userId)}&limit=1"
            ))
            var title = conversation.optString("title").ifBlank {
                if (conversation.optString("kind") == "group") "Группа" else "Личный чат"
            }
            var subtitle = if (conversation.optString("kind") == "direct") "Личный диалог" else "Сообщество"
            if (otherMembers.length() > 0) {
                val otherId = otherMembers.getJSONObject(0).optString("user_id")
                if (otherId.isNotBlank()) {
                    val profiles = JSONArray(request(
                        "/rest/v1/profiles?select=display_name,username&id=eq.${enc(otherId)}&limit=1"
                    ))
                    if (profiles.length() > 0) {
                        val profile = profiles.getJSONObject(0)
                        title = profile.optString("display_name").ifBlank { profile.optString("username").ifBlank { title } }
                        subtitle = profile.optString("username").takeIf { it.isNotBlank() }?.let { "@$it" } ?: subtitle
                    }
                }
            }
            result.add(MonetkaConversation(
                id = conversationId,
                title = title,
                subtitle = subtitle,
                updatedAt = conversation.optString("created_at")
            ))
        }
        return result
    }

    fun loadMessagePreviews(conversationId: String): List<MonetkaMessagePreview> {
        val rows = JSONArray(request(
            "/rest/v1/messages?select=id,sender_id,client_message_id,message_type,encrypted_payload,attachment_path,created_at&conversation_id=eq.${enc(conversationId)}&order=created_at.desc&limit=100"
        ))
        return (0 until rows.length()).map { index ->
            val row = rows.getJSONObject(index)
            MonetkaMessagePreview(
                id = row.getString("id"),
                senderId = row.getString("sender_id"),
                messageType = row.optString("message_type", "text"),
                encryptedPayload = row.getString("encrypted_payload"),
                clientMessageId = row.getString("client_message_id"),
                attachmentPath = row.optString("attachment_path").takeIf { it.isNotBlank() && it != "null" },
                createdAt = row.optString("created_at")
            )
        }.reversed()
    }


    fun peerUserId(conversationId: String): String {
        val me = currentUserId()
        val rows = JSONArray(request(
            "/rest/v1/conversation_members?select=user_id&conversation_id=eq.${enc(conversationId)}&user_id=neq.${enc(me)}&limit=1"
        ))
        if (rows.length() == 0) throw IllegalStateException("Не найден собеседник в этом диалоге.")
        return rows.getJSONObject(0).getString("user_id")
    }

    fun sendEncryptedMessage(conversationId: String, clientMessageId: String, encryptedPayload: String, messageType: String = "text", attachmentPath: String? = null): String {
        val body = JSONArray().put(
            JSONObject()
                .put("conversation_id", conversationId)
                .put("sender_id", currentUserId())
                .put("client_message_id", clientMessageId)
                .put("message_type", messageType)
                .put("encrypted_payload", encryptedPayload)
                .apply { if (attachmentPath != null) put("attachment_path", attachmentPath) }
        )
        val inserted = JSONArray(request("/rest/v1/messages", "POST", body.toString(), "return=representation"))
        if (inserted.length() == 0) throw IllegalStateException("Сервер не вернул ID отправленного сообщения.")
        return inserted.getJSONObject(0).getString("id")
    }

    /**
     * The Supabase access token is a signed JWT. Its subject is the authenticated user ID.
     * Read it locally for device-key namespacing instead of making an extra /auth/v1/user
     * request during Signal startup; the actual REST calls still authenticate with the token.
     */
    fun currentUserId(): String {
        val token = SessionStore.accessToken()
            ?: throw IllegalStateException("Сессия отсутствует. Войди через Google ещё раз.")
        val parts = token.split('.')
        if (parts.size != 3) throw IllegalStateException("Токен авторизации имеет неверный формат.")
        val payload = try {
            String(
                Base64.decode(parts[1], Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING),
                Charsets.UTF_8
            )
        } catch (error: Exception) {
            throw IllegalStateException("Не удалось прочитать данные авторизованного аккаунта.", error)
        }
        val userId = JSONObject(payload).optString("sub")
        if (userId.isBlank()) throw IllegalStateException("В токене не найден ID аккаунта.")
        return userId
    }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")
}
