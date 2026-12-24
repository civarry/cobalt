package com.imessagepx.app.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class LocalCache(context: Context) {
    private val dir = File(context.filesDir, "cobalt_cache").apply { mkdirs() }
    private val chatsFile = File(dir, "chats.json")
    private val contactsFile = File(dir, "contacts.json")

    private fun threadFile(chatId: Long) = File(dir, "chat_$chatId.json")

    fun saveChats(chats: List<ChatSummary>) {
        runCatching {
            val arr = JSONArray()
            chats.forEach { c ->
                val pArr = JSONArray()
                c.participants.forEach { p ->
                    pArr.put(
                        JSONObject()
                            .put("handle", p.handle)
                            .put("displayName", p.displayName)
                            .put("service", p.service)
                    )
                }
                arr.put(
                    JSONObject()
                        .put("id", c.id)
                        .put("guid", c.guid)
                        .put("identifier", c.identifier)
                        .put("displayName", c.displayName)
                        .put("isGroup", c.isGroup)
                        .put("participants", pArr)
                        .put("service", c.service)
                        .put("lastMessageId", c.lastMessageId)
                        .put("lastMessageText", c.lastMessageText)
                        .put("lastMessageDate", c.lastMessageDate)
                        .put("lastMessageIsFromMe", c.lastMessageIsFromMe)
                        .put("lastMessageHasAttachment", c.lastMessageHasAttachment)
                        .put("unreadCount", c.unreadCount)
                )
            }
            writeAtomic(chatsFile, arr.toString())
        }
    }

    fun loadChats(): List<ChatSummary> = runCatching {
        if (!chatsFile.exists()) return emptyList()
        val arr = JSONArray(chatsFile.readText())
        List(arr.length()) { i -> BridgeApi.parseChat(arr.getJSONObject(i)) }
    }.getOrDefault(emptyList())

    fun saveMessages(chatId: Long, messages: List<MessageItem>) {
        runCatching {
            val arr = JSONArray()
            messages.takeLast(120).forEach { m ->
                val aArr = JSONArray()
                m.attachments.forEach { a ->
                    aArr.put(
                        JSONObject()
                            .put("id", a.id)
                            .put("guid", a.guid)
                            .put("filename", a.filename)
                            .put("mimeType", a.mimeType)
                            .put("totalBytes", a.totalBytes)
                            .put("isImage", a.isImage)
                            .put("url", a.url)
                    )
                }
                val rArr = JSONArray()
                m.reactions.forEach { r ->
                    rArr.put(
                        JSONObject()
                            .put("type", r.type)
                            .put("isFromMe", r.isFromMe)
                            .put("senderName", r.senderName)
                    )
                }
                arr.put(
                    JSONObject()
                        .put("id", m.id)
                        .put("guid", m.guid)
                        .put("chatId", m.chatId)
                        .put("chatGuid", m.chatGuid ?: "")
                        .put("text", m.text)
                        .put("date", m.date)
                        .put("isFromMe", m.isFromMe)
                        .put("senderHandle", m.senderHandle ?: "")
                        .put("senderName", m.senderName)
                        .put("service", m.service)
                        .put("isRead", m.isRead)
                        .put("isDelivered", m.isDelivered)
                        .put("error", m.error)
                        .put("attachments", aArr)
                        .put("reactions", rArr)
                )
            }
            writeAtomic(threadFile(chatId), arr.toString())
        }
    }

    fun loadMessages(chatId: Long): List<MessageItem> = runCatching {
        val f = threadFile(chatId)
        if (!f.exists()) return emptyList()
        val arr = JSONArray(f.readText())
        List(arr.length()) { i -> BridgeApi.parseMessage(arr.getJSONObject(i)) }
    }.getOrDefault(emptyList())

    fun saveContacts(contacts: List<ContactEntry>) {
        runCatching {
            val arr = JSONArray()
            contacts.forEach { c ->
                arr.put(JSONObject().put("handle", c.handle).put("displayName", c.displayName))
            }
            writeAtomic(contactsFile, arr.toString())
        }
    }

    fun loadContacts(): List<ContactEntry> = runCatching {
        if (!contactsFile.exists()) return emptyList()
        val arr = JSONArray(contactsFile.readText())
        List(arr.length()) { i ->
            val obj = arr.getJSONObject(i)
            ContactEntry(
                handle = obj.optString("handle"),
                displayName = obj.optString("displayName", obj.optString("handle")),
            )
        }
    }.getOrDefault(emptyList())

    private fun writeAtomic(target: File, content: String) {
        val tmp = File(dir, "${target.name}.tmp")
        tmp.writeText(content)
        tmp.renameTo(target)
    }
}
