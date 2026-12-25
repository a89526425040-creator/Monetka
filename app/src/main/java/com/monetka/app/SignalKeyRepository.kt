package com.monetka.app

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import org.signal.libsignal.protocol.IdentityKey
import org.signal.libsignal.protocol.ecc.ECPublicKey
import org.signal.libsignal.protocol.kem.KEMPublicKey
import org.signal.libsignal.protocol.state.PreKeyBundle

internal data class SignalActiveDevice(
    val deviceId: String,
    val signedPreKeyId: Int
)

internal data class SignalPublicBundle(
    val deviceId: String,
    val userId: String,
    val registrationId: Int,
    val identityPublicKey: String,
    val signedPreKeyId: Int,
    val signedPreKeyPublic: String,
    val signedPreKeySignature: String,
    val kyberPreKeyId: Int?,
    val kyberPreKeyPublic: String?,
    val kyberPreKeySignature: String?,
    val oneTimePreKeyId: Int?,
    val oneTimePreKeyPublic: String?
)

/**
 * Supabase transport for public Signal key material only.
 * Callers must generate and persist private key records locally before publishing.
 */
internal object SignalKeyRepository {
    private fun request(
        path: String,
        method: String = "GET",
        body: String? = null,
        prefer: String? = null,
        retryNetworkFailures: Boolean = false
    ): String {
        val token = SessionStore.accessToken()
            ?: throw IllegalStateException("Сессия истекла. Войди через Google ещё раз.")
        val attempts = if (retryNetworkFailures) 3 else 1
        var lastNetworkError: java.io.IOException? = null

        for (attempt in 1..attempts) {
            val connection = (URL(BuildConfig.SUPABASE_URL.trimEnd('/') + path)
                .openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = 45000
                readTimeout = 45000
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
                if (body != null) connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                val code = connection.responseCode
                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                val response = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (code !in 200..299) {
                    val detail = runCatching {
                        val error = JSONObject(response)
                        error.optString("message").ifBlank { error.optString("hint") }
                    }.getOrDefault("")
                    throw IllegalStateException(detail.ifBlank { "Ошибка ключевого сервера (HTTP $code)" })
                }
                return response
            } catch (error: java.io.IOException) {
                lastNetworkError = error
                if (attempt == attempts) {
                    throw java.io.IOException(
                        "Сетевой сбой при обращении к серверу ключей после $attempt попыток: ${error.message ?: error.javaClass.simpleName}",
                        error
                    )
                }
                try {
                    Thread.sleep(750L * attempt)
                } catch (interrupted: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw java.io.IOException("Ожидание повторного подключения прервано.", interrupted)
                }
            } finally {
                connection.disconnect()
            }
        }
        throw java.io.IOException("Не удалось связаться с сервером ключей.", lastNetworkError)
    }

    fun loadDeviceRegistration(deviceId: String): JSONObject? {
        val rows = JSONArray(request(
            "/rest/v1/user_devices?select=id,user_id,identity_public_key,signed_prekey_id,signed_prekey_public,kyber_prekey_id,kyber_prekey_public&id=eq.${enc(deviceId)}&limit=1",
            retryNetworkFailures = true
        ))
        return rows.optJSONObject(0)
    }

    fun revokeDevice(deviceId: String) {
        request(
            "/rest/v1/user_devices?id=eq.${enc(deviceId)}",
            "PATCH",
            JSONObject().put("revoked_at", java.time.Instant.now().toString()).toString(),
            "return=minimal"
        )
    }

    fun publishDevice(
        deviceId: String,
        registrationId: Int,
        identityPublicKey: String,
        signedPreKeyId: Int,
        signedPreKeyPublic: String,
        signedPreKeySignature: String,
        kyberPreKeyId: Int?,
        kyberPreKeyPublic: String?,
        kyberPreKeySignature: String?
    ): String {
        require(registrationId in 1..16380) { "Некорректный Signal registration ID." }
        require(identityPublicKey.isNotBlank() && signedPreKeyPublic.isNotBlank() && signedPreKeySignature.isNotBlank()) {
            "Не хватает публичных ключей устройства."
        }
        val userId = ChatRepository.currentUserId()
        val payload = JSONObject()
            .put("id", deviceId)
            .put("user_id", userId)
            .put("device_label", "Android device")
            .put("last_seen_at", java.time.Instant.now().toString())
            .put("revoked_at", JSONObject.NULL)
            .put("registration_id", registrationId)
            .put("identity_public_key", identityPublicKey)
            .put("signed_prekey_id", signedPreKeyId)
            .put("signed_prekey_public", signedPreKeyPublic)
            .put("signed_prekey_signature", signedPreKeySignature)
        if (kyberPreKeyId != null) payload.put("kyber_prekey_id", kyberPreKeyId)
        if (kyberPreKeyPublic != null) payload.put("kyber_prekey_public", kyberPreKeyPublic)
        if (kyberPreKeySignature != null) payload.put("kyber_prekey_signature", kyberPreKeySignature)

        val rows = JSONArray(request("/rest/v1/user_devices?on_conflict=id", "POST", payload.toString(), "resolution=merge-duplicates,return=representation", retryNetworkFailures = true))
        if (rows.length() == 0) throw IllegalStateException("Сервер не вернул ID устройства.")
        return rows.getJSONObject(0).getString("id")
    }

    fun publishOneTimePreKeys(deviceId: String, keys: List<Pair<Int, String>>) {
        if (keys.isEmpty()) return
        require(keys.size <= 100) { "За один раз можно загрузить не более 100 ключей." }
        val payload = JSONArray()
        keys.forEach { (id, publicKey) ->
            require(id >= 0 && publicKey.isNotBlank()) { "Некорректный одноразовый ключ." }
            payload.put(JSONObject()
                .put("device_id", deviceId)
                .put("key_id", id)
                .put("public_key", publicKey))
        }
        request(
            "/rest/v1/device_one_time_prekeys?on_conflict=device_id,key_id",
            "POST",
            payload.toString(),
            "resolution=merge-duplicates,return=minimal",
            retryNetworkFailures = true
        )
    }

    fun claimPeerBundle(deviceId: String): SignalPublicBundle {
        val result = JSONObject(request(
            "/rest/v1/rpc/claim_signal_prekey",
            "POST",
            JSONObject().put("target_device_id", deviceId).toString()
        ))
        return SignalPublicBundle(
            deviceId = result.getString("device_id"),
            userId = result.getString("user_id"),
            registrationId = result.getInt("registration_id"),
            identityPublicKey = result.getString("identity_public_key"),
            signedPreKeyId = result.getInt("signed_prekey_id"),
            signedPreKeyPublic = result.getString("signed_prekey_public"),
            signedPreKeySignature = result.getString("signed_prekey_signature"),
            kyberPreKeyId = result.optInt("kyber_prekey_id").takeIf { result.has("kyber_prekey_id") && !result.isNull("kyber_prekey_id") },
            kyberPreKeyPublic = result.optString("kyber_prekey_public").takeIf { it.isNotBlank() },
            kyberPreKeySignature = result.optString("kyber_prekey_signature").takeIf { it.isNotBlank() },
            oneTimePreKeyId = result.optInt("one_time_prekey_id").takeIf { result.has("one_time_prekey_id") && !result.isNull("one_time_prekey_id") },
            oneTimePreKeyPublic = result.optString("one_time_prekey_public").takeIf { it.isNotBlank() }
        )
    }


    fun findActiveDevice(userId: String): SignalActiveDevice {
        val rows = JSONArray(request(
            "/rest/v1/user_devices?select=id,signed_prekey_id&user_id=eq.${enc(userId)}&revoked_at=is.null&order=last_seen_at.desc&limit=1"
        ))
        if (rows.length() == 0) {
            throw IllegalStateException("У собеседника ещё нет зарегистрированного устройства Monetka с Signal-ключами.")
        }
        val row = rows.getJSONObject(0)
        return SignalActiveDevice(
            deviceId = row.getString("id"),
            signedPreKeyId = row.getInt("signed_prekey_id")
        )
    }

    fun toPreKeyBundle(bundle: SignalPublicBundle): PreKeyBundle {
        val kyberId = bundle.kyberPreKeyId
            ?: throw IllegalStateException("Устройство собеседника не опубликовало Kyber-ключ.")
        val kyberPublic = bundle.kyberPreKeyPublic
            ?: throw IllegalStateException("Не найден публичный Kyber-ключ собеседника.")
        val kyberSignature = bundle.kyberPreKeySignature
            ?: throw IllegalStateException("Не найдена подпись Kyber-ключа собеседника.")
        val oneTimePublic = bundle.oneTimePreKeyPublic?.let {
            ECPublicKey(Base64.decode(it, Base64.NO_WRAP))
        }
        return PreKeyBundle(
            bundle.registrationId,
            1,
            bundle.oneTimePreKeyId ?: PreKeyBundle.NULL_PRE_KEY_ID,
            oneTimePublic,
            bundle.signedPreKeyId,
            ECPublicKey(Base64.decode(bundle.signedPreKeyPublic, Base64.NO_WRAP)),
            Base64.decode(bundle.signedPreKeySignature, Base64.NO_WRAP),
            IdentityKey(Base64.decode(bundle.identityPublicKey, Base64.NO_WRAP)),
            kyberId,
            KEMPublicKey(Base64.decode(kyberPublic, Base64.NO_WRAP)),
            Base64.decode(kyberSignature, Base64.NO_WRAP)
        )
    }

    private fun enc(value: String) = URLEncoder.encode(value, "UTF-8")
}
