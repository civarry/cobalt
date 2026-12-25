package com.imessagepx.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

class BridgeApi {
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private fun authRequest(config: BridgeConfig, path: String): Request.Builder {
        val url = "${config.normalizedBaseUrl()}$path"
        return Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer ${config.token}")
    }

    fun attachmentUrl(config: BridgeConfig, attachment: AttachmentItem): String {
        val encoded = URLEncoder.encode(config.token, "UTF-8")
        return "${config.normalizedBaseUrl()}${attachment.url}?token=$encoded"
    }

    suspend fun checkStatus(config: BridgeConfig): Result<BridgeStatus> = withContext(Dispatchers.IO) {
        runCatching {
            val req = authRequest(config, "/api/status").get().build()
            client.newCall(req).execute().use { res ->
                val body = res.body?.string().orEmpty()
                if (!res.isSuccessful) {
                    val msg = runCatching { JSONObject(body).optString("error") }.getOrNull()
                    error(msg?.ifBlank { null } ?: "HTTP ${res.code}")
                }
                val json = JSONObject(body)
                BridgeStatus(
                    ok = json.optBoolean("ok", false),
                    macName = json.optString("macName", "Mac"),
                    messageCount = json.optInt("messageCount", 0),
                    contactsCount = json.optInt("contactsCount", 0),
                    tailscaleIp = json.optString("tailscaleIp").ifBlank { null },
                    apiVersion = json.optInt("apiVersion", 1),
                    minAndroidApiVersion = json.optInt("minAndroidApiVersion", 1),
                    androidVersionCode = json.optInt("androidVersionCode", 0),
                    androidVersionName = json.optString("androidVersionName", ""),
                )
            }
        }
    }

    suspend fun getChats(
        config: BridgeConfig,
        search: String = "",
        limit: Int = 80,
    ): Result<List<ChatSummary>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val query = if (search.isNotBlank()) {
                    "?limit=$limit&search=${URLEncoder.encode(search.trim(), "UTF-8")}"
                } else {
                    "?limit=$limit"
                }
                val req = authRequest(config, "/api/chats$query").get().build()
                client.newCall(req).execute().use { res ->
                    val body = res.body?.string().orEmpty()
                    if (!res.isSuccessful) error("HTTP ${res.code}: $body")
                    val arr = JSONObject(body).optJSONArray("chats") ?: JSONArray()
                    List(arr.length()) { idx -> parseChat(arr.getJSONObject(idx)) }
                }
            }
        }

    suspend fun getMessages(
        config: BridgeConfig,
        chatId: Long,
        limit: Int = 60,
        before: Long = 0,
    ): Result<Pair<List<MessageItem>, Boolean>> = withContext(Dispatchers.IO) {
        runCatching {
            val beforePart = if (before > 0) "&before=$before" else ""
            val req = authRequest(config, "/api/chats/$chatId/messages?limit=$limit$beforePart")
                .get()
                .build()
            client.newCall(req).execute().use { res ->
                val body = res.body?.string().orEmpty()
                if (!res.isSuccessful) error("HTTP ${res.code}: $body")
                val json = JSONObject(body)
                val arr = json.optJSONArray("messages") ?: JSONArray()
                val items = List(arr.length()) { idx -> parseMessage(arr.getJSONObject(idx)) }
                items to json.optBoolean("hasMore", false)
            }
        }
    }

    suspend fun sendText(config: BridgeConfig, chatId: Long, text: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val payload = JSONObject().put("text", text).toString()
                val req = authRequest(config, "/api/chats/$chatId/send")
                    .post(payload.toRequestBody(jsonMedia))
                    .build()
                client.newCall(req).execute().use { res ->
                    if (!res.isSuccessful) {
                        val body = res.body?.string().orEmpty()
                        error("Send failed (${res.code}): $body")
                    }
                }
            }
        }

    suspend fun markChatRead(config: BridgeConfig, chatId: Long, lastMessageId: Long): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val payload = JSONObject().put("lastMessageId", lastMessageId).toString()
                val req = authRequest(config, "/api/chats/$chatId/read")
                    .post(payload.toRequestBody(jsonMedia))
                    .build()
                client.newCall(req).execute().use { res ->
                    if (!res.isSuccessful) error("HTTP ${res.code}")
                }
            }
        }

    suspend fun getContacts(config: BridgeConfig): Result<List<ContactEntry>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val req = authRequest(config, "/api/contacts").get().build()
                client.newCall(req).execute().use { res ->
                    val body = res.body?.string().orEmpty()
                    if (!res.isSuccessful) error("HTTP ${res.code}: $body")
                    val arr = JSONObject(body).optJSONArray("contacts") ?: JSONArray()
                    List(arr.length()) { i ->
                        val c = arr.getJSONObject(i)
                        ContactEntry(
                            handle = c.optString("handle"),
                            displayName = c.optString("displayName", c.optString("handle")),
                        )
                    }
                }
            }
        }

    suspend fun saveContactAlias(config: BridgeConfig, handle: String, name: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val payload = JSONObject()
                    .put("handle", handle.trim())
                    .put("name", name.trim())
                    .toString()
                val req = authRequest(config, "/api/contacts/alias")
                    .post(payload.toRequestBody(jsonMedia))
                    .build()
                client.newCall(req).execute().use { res ->
                    if (!res.isSuccessful) {
                        val body = res.body?.string().orEmpty()
                        error("Save contact failed (${res.code}): $body")
                    }
                }
            }
        }

    suspend fun sendToHandle(config: BridgeConfig, to: String, text: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val payload = JSONObject()
                    .put("to", to.trim())
                    .put("text", text)
                    .put("service", "iMessage")
                    .toString()
                val req = authRequest(config, "/api/send")
                    .post(payload.toRequestBody(jsonMedia))
                    .build()
                client.newCall(req).execute().use { res ->
                    if (!res.isSuccessful) {
                        val body = res.body?.string().orEmpty()
                        error("Send failed (${res.code}): $body")
                    }
                }
            }
        }

    suspend fun sendAttachment(
        config: BridgeConfig,
        chatId: Long,
        filename: String,
        mimeType: String,
        dataBase64: String,
        caption: String,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = JSONObject()
                .put("filename", filename)
                .put("mimeType", mimeType)
                .put("dataBase64", dataBase64)
                .put("text", caption)
                .toString()
            val req = authRequest(config, "/api/chats/$chatId/send-attachment")
                .post(payload.toRequestBody(jsonMedia))
                .build()
            client.newCall(req).execute().use { res ->
                if (!res.isSuccessful) {
                    val body = res.body?.string().orEmpty()
                    error("Upload failed (${res.code}): $body")
                }
            }
        }
    }

    companion object {
        const val API_VERSION = 1

        fun parseChat(j: JSONObject): ChatSummary {
            val pArr = j.optJSONArray("participants") ?: JSONArray()
            val participants = List(pArr.length()) { i ->
                val p = pArr.getJSONObject(i)
                Participant(
                    handle = p.optString("handle"),
                    displayName = p.optString("displayName", p.optString("handle")),
                    service = p.optString("service", "iMessage"),
                )
            }
            return ChatSummary(
                id = j.optLong("id"),
                guid = j.optString("guid"),
                identifier = j.optString("identifier"),
                displayName = j.optString("displayName", j.optString("identifier")),
                isGroup = j.optBoolean("isGroup", false),
                participants = participants,
                service = j.optString("service", "iMessage"),
                lastMessageId = j.optLong("lastMessageId"),
                lastMessageText = j.optString("lastMessageText"),
                lastMessageDate = j.optLong("lastMessageDate"),
                lastMessageIsFromMe = j.optBoolean("lastMessageIsFromMe", false),
                lastMessageHasAttachment = j.optBoolean("lastMessageHasAttachment", false),
                unreadCount = j.optInt("unreadCount", 0),
            )
        }

        fun parseMessage(j: JSONObject): MessageItem {
            val aArr = j.optJSONArray("attachments") ?: JSONArray()
            val attachments = List(aArr.length()) { i ->
                val a = aArr.getJSONObject(i)
                AttachmentItem(
                    id = a.optLong("id"),
                    guid = a.optString("guid"),
                    filename = a.optString("filename", "attachment"),
                    mimeType = a.optString("mimeType", "application/octet-stream"),
                    totalBytes = a.optLong("totalBytes"),
                    isImage = a.optBoolean("isImage", false),
                    url = a.optString("url"),
                )
            }
            val rArr = j.optJSONArray("reactions") ?: JSONArray()
            val reactions = List(rArr.length()) { i ->
                val r = rArr.getJSONObject(i)
                ReactionItem(
                    type = r.optString("type"),
                    isFromMe = r.optBoolean("isFromMe", false),
                    senderName = r.optString("senderName", "Unknown"),
                )
            }
            return MessageItem(
                id = j.optLong("id"),
                guid = j.optString("guid"),
                chatId = j.optLong("chatId"),
                chatGuid = j.optString("chatGuid").ifBlank { null },
                text = j.optString("text"),
                date = j.optLong("date"),
                isFromMe = j.optBoolean("isFromMe", false),
                senderHandle = j.optString("senderHandle").ifBlank { null },
                senderName = j.optString("senderName", "Unknown"),
                service = j.optString("service", "iMessage"),
                isRead = j.optBoolean("isRead", false),
                isDelivered = j.optBoolean("isDelivered", false),
                error = j.optInt("error", 0),
                attachments = attachments,
                reactions = reactions,
            )
        }
    }
}
