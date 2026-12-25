package com.monetka.app

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.coroutineScope
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Supabase Realtime listener for INSERT events in one conversation.
 * The socket carries only change notifications; encrypted rows are reloaded
 * through the authenticated REST API and decrypted by SignalSessionManager.
 */
internal object RealtimeMessageWatcher {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(25, TimeUnit.SECONDS)
        .build()

    suspend fun watch(conversationId: String, onNewMessage: () -> Unit) {
        var retryDelay = 1_000L
        while (currentCoroutineContext().isActive) {
            val token = SessionStore.accessToken()
                ?: throw IllegalStateException("Сессия истекла. Войди через Google ещё раз.")
            val joined = CompletableDeferred<Boolean>()
            val closed = CompletableDeferred<Unit>()
            val encodedKey = URLEncoder.encode(BuildConfig.SUPABASE_PUBLISHABLE_KEY, "UTF-8")
            val wsUrl = BuildConfig.SUPABASE_URL.trimEnd('/')
                .replaceFirst("https://", "wss://")
                .replaceFirst("http://", "ws://") +
                "/realtime/v1/websocket?apikey=$encodedKey&vsn=1.0.0"
            val request = Request.Builder()
                .url(wsUrl)
                .addHeader("Authorization", "Bearer $token")
                .build()

            val topic = "realtime:monetka:$conversationId"
            val joinFrame = JSONObject()
                .put("topic", topic)
                .put("event", "phx_join")
                .put("payload", JSONObject()
                    .put("config", JSONObject()
                        .put("broadcast", JSONObject().put("ack", false).put("self", false))
                        .put("presence", JSONObject().put("key", ""))
                        .put("postgres_changes", JSONArray().put(
                            JSONObject()
                                .put("event", "INSERT")
                                .put("schema", "public")
                                .put("table", "messages")
                                .put("filter", "conversation_id=eq.$conversationId")
                        ))
                    )
                    .put("access_token", token)
                )
                .put("ref", "1")
                .put("join_ref", "1")
                .toString()

            val socket = client.newWebSocket(request, object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    webSocket.send(joinFrame)
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    val frame = runCatching { JSONObject(text) }.getOrNull() ?: return
                    when (frame.optString("event")) {
                        "phx_reply" -> {
                            val payload = frame.optJSONObject("payload")
                            if (payload?.optString("status") == "ok") joined.complete(true)
                            else if (payload?.optString("status") == "error") joined.complete(false)
                        }
                        "postgres_changes" -> onNewMessage()
                    }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    joined.complete(false)
                    closed.complete(Unit)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    closed.complete(Unit)
                }
            })

            try {
                val isJoined = withTimeoutOrNull(15_000) { joined.await() } ?: false
                if (isJoined) {
                    retryDelay = 1_000L
                    // Close the race between the initial history query and subscription.
                    onNewMessage()
                    coroutineScope {
                        val heartbeat = launch {
                            var ref = 2
                            while (isActive) {
                                delay(25_000)
                                socket.send(
                                    JSONObject()
                                        .put("topic", "phoenix")
                                        .put("event", "heartbeat")
                                        .put("payload", JSONObject())
                                        .put("ref", (ref++).toString())
                                        .put("join_ref", JSONObject.NULL)
                                        .toString()
                                )
                            }
                        }
                        try {
                            closed.await()
                        } finally {
                            heartbeat.cancel()
                        }
                    }
                }
            } finally {
                socket.close(1000, "chat screen closed or reconnecting")
                socket.cancel()
            }

            if (currentCoroutineContext().isActive) {
                delay(retryDelay)
                retryDelay = (retryDelay * 2).coerceAtMost(30_000L)
            }
        }
    }
}
