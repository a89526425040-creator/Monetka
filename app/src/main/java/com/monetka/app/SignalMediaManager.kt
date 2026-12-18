package com.monetka.app

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import java.io.ByteArrayOutputStream
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Encrypts image bytes locally before uploading them to the private chat-media bucket.
 * The file key and nonce are included only inside a Signal-encrypted message envelope.
 */
internal object SignalMediaManager {
    private const val BUCKET = "chat-media"
    private const val MAX_PLAINTEXT_BYTES = 50 * 1024 * 1024 - 16
    private const val GCM_TAG_BITS = 128
    private const val GCM_IV_BYTES = 12

    fun sendImage(context: Context, conversationId: String, uri: Uri): String {
        val resolver = context.contentResolver
        val mimeType = resolver.getType(uri)?.takeIf { it.startsWith("image/") }
            ?: throw IllegalArgumentException("Выбери файл изображения.")
        val plaintext = readImageBytes(context, uri)
        require(plaintext.isNotEmpty()) { "Изображение пустое." }

        val userId = ChatRepository.currentUserId()
        val messageId = UUID.randomUUID().toString()
        val path = "$conversationId/$userId/${UUID.randomUUID()}.bin"
        val key = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val iv = ByteArray(GCM_IV_BYTES).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.updateAAD(path.toByteArray(Charsets.UTF_8))
        val encryptedBytes = cipher.doFinal(plaintext)

        upload(context, path, encryptedBytes)
        try {
            val metadata = JSONObject()
                .put("kind", "image")
                .put("path", path)
                .put("key", Base64.encodeToString(key, Base64.NO_WRAP))
                .put("iv", Base64.encodeToString(iv, Base64.NO_WRAP))
                .put("mime_type", mimeType)
                .put("name", displayName(context, uri))
                .toString()
            val envelope = SignalSessionManager.encrypt(context, conversationId, messageId, metadata)
            val serverMessageId = ChatRepository.sendEncryptedMessage(
                conversationId = conversationId,
                clientMessageId = messageId,
                encryptedPayload = envelope,
                messageType = "media",
                attachmentPath = path
            )
            SignalSessionManager.cacheLocalCopy(context, serverMessageId, metadata)
        } catch (error: Exception) {
            runCatching { delete(context, path) }
            throw error
        }
        return messageId
    }

    fun decryptImage(
        context: Context,
        conversationId: String,
        message: MonetkaMessagePreview,
        encryptedMetadata: String
    ): ByteArray {
        val metadata = JSONObject(encryptedMetadata)
        require(metadata.optString("kind") == "image") { "Неизвестный тип вложения." }
        val path = metadata.getString("path")
        require(path.startsWith("$conversationId/")) { "Вложение не относится к этому диалогу." }
        require(message.attachmentPath == path) { "Путь вложения не совпадает с защищёнными данными." }

        val key = Base64.decode(metadata.getString("key"), Base64.NO_WRAP)
        val iv = Base64.decode(metadata.getString("iv"), Base64.NO_WRAP)
        require(key.size == 32 && iv.size == GCM_IV_BYTES) { "Некорректный ключ изображения." }

        val encryptedBytes = download(context, path)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.updateAAD(path.toByteArray(Charsets.UTF_8))
        return cipher.doFinal(encryptedBytes)
    }


    private fun readImageBytes(context: Context, uri: Uri): ByteArray {
        val output = ByteArrayOutputStream()
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("Не удалось прочитать изображение.")
        input.use { stream ->
            val buffer = ByteArray(8192)
            var total = 0
            while (true) {
                val count = stream.read(buffer)
                if (count < 0) break
                total += count
                require(total <= MAX_PLAINTEXT_BYTES) { "Изображение слишком большое. Максимум 50 МБ." }
                output.write(buffer, 0, count)
            }
        }
        return output.toByteArray()
    }

    private fun displayName(context: Context, uri: Uri): String {
        return runCatching {
            context.queryName(uri)
        }.getOrDefault("image")
    }

    private fun Context.queryName(uri: Uri): String {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0) return cursor.getString(index)
            }
        }
        return "image"
    }

    private fun upload(context: Context, path: String, bytes: ByteArray) {
        storageRequest(context, "POST", "/storage/v1/object/$BUCKET/${encodedPath(path)}", bytes)
    }

    private fun download(context: Context, path: String): ByteArray {
        return storageRequest(
            context,
            "GET",
            "/storage/v1/object/authenticated/$BUCKET/${encodedPath(path)}",
            null
        )
    }

    private fun delete(context: Context, path: String) {
        val body = JSONObject().put("prefixes", org.json.JSONArray().put(path))
            .toString().toByteArray(Charsets.UTF_8)
        storageRequest(context, "DELETE", "/storage/v1/object/$BUCKET", body)
    }

    private fun storageRequest(context: Context, method: String, path: String, body: ByteArray?): ByteArray {
        val token = SessionStore.accessToken()
            ?: throw IllegalStateException("Сессия истекла. Войди через Google ещё раз.")
        val connection = (URL(BuildConfig.SUPABASE_URL.trimEnd('/') + path)
            .openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 60000
            readTimeout = 60000
            setRequestProperty("apikey", BuildConfig.SUPABASE_PUBLISHABLE_KEY)
            setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                doOutput = true
                setFixedLengthStreamingMode(body.size)
                setRequestProperty("Content-Type", if (method == "DELETE") "application/json" else "application/octet-stream")
            }
        }
        try {
            if (body != null) connection.outputStream.use { it.write(body) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val response = stream?.use { it.readBytes() } ?: byteArrayOf()
            if (code !in 200..299) {
                val detail = runCatching { String(response, Charsets.UTF_8) }.getOrDefault("")
                throw IllegalStateException(detail.ifBlank { "Ошибка защищённого хранилища (HTTP $code)." })
            }
            return response
        } finally {
            connection.disconnect()
        }
    }

    private fun encodedPath(path: String): String = path.split("/")
        .joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
}
