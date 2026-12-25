package com.imessagepx.app.data

data class Participant(
    val handle: String,
    val displayName: String,
    val service: String,
)

data class ContactEntry(
    val handle: String,
    val displayName: String,
)

data class AttachmentItem(
    val id: Long,
    val guid: String,
    val filename: String,
    val mimeType: String,
    val totalBytes: Long,
    val isImage: Boolean,
    val url: String,
)

data class ReactionItem(
    val type: String,
    val isFromMe: Boolean,
    val senderName: String,
)

data class MessageItem(
    val id: Long,
    val guid: String,
    val chatId: Long,
    val chatGuid: String?,
    val text: String,
    val date: Long,
    val isFromMe: Boolean,
    val senderHandle: String?,
    val senderName: String,
    val service: String,
    val isRead: Boolean,
    val isDelivered: Boolean,
    val error: Int,
    val attachments: List<AttachmentItem>,
    val reactions: List<ReactionItem> = emptyList(),
    val sendState: String = "",
)

data class ChatSummary(
    val id: Long,
    val guid: String,
    val identifier: String,
    val displayName: String,
    val isGroup: Boolean,
    val participants: List<Participant>,
    val service: String,
    val lastMessageId: Long,
    val lastMessageText: String,
    val lastMessageDate: Long,
    val lastMessageIsFromMe: Boolean,
    val lastMessageHasAttachment: Boolean,
    val unreadCount: Int,
)

data class BridgeConfig(
    val serverUrl: String = "",
    val token: String = "",
) {
    val isConfigured: Boolean
        get() = serverUrl.isNotBlank() && token.isNotBlank()

    fun normalizedBaseUrl(): String = serverUrl.trim().trimEnd('/')
}

data class BridgeStatus(
    val ok: Boolean,
    val macName: String,
    val messageCount: Int,
    val contactsCount: Int,
    val tailscaleIp: String?,
    val apiVersion: Int = 1,
    val minAndroidApiVersion: Int = 1,
    val androidVersionCode: Int = 0,
    val androidVersionName: String = "",
)
