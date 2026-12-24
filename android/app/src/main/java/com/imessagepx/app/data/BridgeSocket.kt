package com.imessagepx.app.data

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

sealed class SocketEvent {
    data object Connected : SocketEvent()
    data class Disconnected(val reason: String) : SocketEvent()
    data class NewMessage(val chatId: Long, val message: MessageItem) : SocketEvent()
    data class MessageUpdated(
        val chatId: Long,
        val messageId: Long,
        val isRead: Boolean,
        val isDelivered: Boolean,
        val error: Int,
    ) : SocketEvent()
    data class ChatUpdated(val chat: ChatSummary) : SocketEvent()
    data class ReactionsUpdated(val chatId: Long) : SocketEvent()
}

class BridgeSocket(
    private val onEvent: (SocketEvent) -> Unit,
) {
    private val client = OkHttpClient.Builder()
        .pingInterval(20, TimeUnit.SECONDS)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    private var socket: WebSocket? = null

    fun connect(config: BridgeConfig) {
        disconnect()
        if (!config.isConfigured) return
        val base = config.normalizedBaseUrl()
            .replaceFirst("https://", "wss://")
            .replaceFirst("http://", "ws://")
        val encoded = URLEncoder.encode(config.token, "UTF-8")
        val req = Request.Builder().url("$base/ws?token=$encoded").build()

        socket = client.newWebSocket(
            req,
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    onEvent(SocketEvent.Connected)
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    runCatching {
                        val json = JSONObject(text)
                        when (json.optString("type")) {
                            "message" -> {
                                val msgObj = json.getJSONObject("message")
                                val msg = BridgeApi.parseMessage(msgObj)
                                onEvent(SocketEvent.NewMessage(msg.chatId, msg))
                            }
                            "message_updated" -> {
                                val cid = json.optLong("chatId", -1L)
                                val mid = json.optLong("messageId", -1L)
                                if (cid > 0L && mid > 0L) {
                                    onEvent(
                                        SocketEvent.MessageUpdated(
                                            chatId = cid,
                                            messageId = mid,
                                            isRead = json.optBoolean("isRead", false),
                                            isDelivered = json.optBoolean("isDelivered", false),
                                            error = json.optInt("error", 0),
                                        )
                                    )
                                }
                            }
                            "chat_updated" -> {
                                val chatObj = json.getJSONObject("chat")
                                onEvent(SocketEvent.ChatUpdated(BridgeApi.parseChat(chatObj)))
                            }
                            "reactions_updated" -> {
                                val cid = json.optLong("chatId", -1L)
                                if (cid > 0L) onEvent(SocketEvent.ReactionsUpdated(cid))
                            }
                        }
                    }
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(1000, null)
                    onEvent(SocketEvent.Disconnected(reason.ifBlank { "Closed ($code)" }))
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    onEvent(SocketEvent.Disconnected(t.message ?: "Connection failed"))
                }
            }
        )
    }

    fun disconnect() {
        socket?.close(1000, "disconnect")
        socket = null
    }
}
