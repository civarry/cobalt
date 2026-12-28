package com.imessagepx.app.data

import com.imessagepx.app.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

class ChatRepository(
    val settings: SettingsStore,
    val api: BridgeApi = BridgeApi(),
    private val cache: LocalCache? = null,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _config = MutableStateFlow(BridgeConfig())
    val config: StateFlow<BridgeConfig> = _config.asStateFlow()

    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    private val _chats = MutableStateFlow<List<ChatSummary>>(emptyList())
    val chats: StateFlow<List<ChatSummary>> = _chats.asStateFlow()

    private val _contacts = MutableStateFlow<List<ContactEntry>>(emptyList())
    val contacts: StateFlow<List<ContactEntry>> = _contacts.asStateFlow()

    private val _messagesByChat = MutableStateFlow<Map<Long, List<MessageItem>>>(emptyMap())
    val messagesByChat: StateFlow<Map<Long, List<MessageItem>>> = _messagesByChat.asStateFlow()

    private val _hasMoreByChat = MutableStateFlow<Map<Long, Boolean>>(emptyMap())
    val hasMoreByChat: StateFlow<Map<Long, Boolean>> = _hasMoreByChat.asStateFlow()

    private val _faceTimeLinksByChat = MutableStateFlow<Map<Long, SavedFaceTimeLink>>(emptyMap())
    val faceTimeLinksByChat: StateFlow<Map<Long, SavedFaceTimeLink>> = _faceTimeLinksByChat.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _compatibilityHint = MutableStateFlow<String?>(null)
    val compatibilityHint: StateFlow<String?> = _compatibilityHint.asStateFlow()

    private val _updateAvailable = MutableStateFlow<Pair<Int, String>?>(null)
    val updateAvailable: StateFlow<Pair<Int, String>?> = _updateAvailable.asStateFlow()

    private val _incomingNotifications = MutableSharedFlow<Pair<ChatSummary?, MessageItem>>(extraBufferCapacity = 32)
    val incomingNotifications: SharedFlow<Pair<ChatSummary?, MessageItem>> = _incomingNotifications.asSharedFlow()

    @Volatile
    var activeChatId: Long? = null

    private val nextTempId = AtomicLong(-1L)

    private fun sortMessages(list: List<MessageItem>): List<MessageItem> {
        val real = list.filter { it.id >= 0 }.sortedBy { it.id }
        val pending = list.filter { it.id < 0 }.sortedByDescending { it.id }
        return real + pending
    }

    init {
        cache?.let { c ->
            val cachedChats = c.loadChats()
            if (cachedChats.isNotEmpty()) _chats.value = cachedChats
            val cachedContacts = c.loadContacts()
            if (cachedContacts.isNotEmpty()) _contacts.value = cachedContacts
            val cachedLinks = c.loadFaceTimeLinks()
            if (cachedLinks.isNotEmpty()) _faceTimeLinksByChat.value = cachedLinks
        }
        scope.launch {
            settings.configFlow.collect { cfg ->
                _config.value = cfg
                if (cfg.isConfigured) {
                    checkCompatibility(cfg)
                    refreshChats()
                    loadContacts()
                }
            }
        }
    }

    fun setConnectionState(isConnected: Boolean) {
        _connected.value = isConnected
    }

    fun clearError() {
        _error.value = null
    }

    fun handleSocketEvent(event: SocketEvent) {
        when (event) {
            is SocketEvent.Connected -> {
                _connected.value = true
                scope.launch {
                    checkCompatibility(_config.value)
                    refreshChats()
                }
            }
            is SocketEvent.Disconnected -> {
                _connected.value = false
            }
            is SocketEvent.NewMessage -> {
                val msg = event.message
                _messagesByChat.update { current ->
                    val existing = current[msg.chatId] ?: return@update current
                    if (existing.any { it.id == msg.id }) return@update current
                    val reconciled = if (msg.isFromMe) {
                        val matchIdx = existing.indexOfFirst {
                            it.id < 0 && it.text.trim() == msg.text.trim()
                        }
                        if (matchIdx >= 0) existing.filterIndexed { i, _ -> i != matchIdx } else existing
                    } else existing
                    current + (msg.chatId to sortMessages(reconciled + msg))
                }
                if (!msg.isFromMe && msg.chatId != activeChatId) {
                    val chat = _chats.value.firstOrNull { it.id == msg.chatId }
                    _incomingNotifications.tryEmit(chat to msg)
                }
                recordFaceTimeLinksFromMessages(msg.chatId, listOf(msg))
                scope.launch { refreshChats() }
            }
            is SocketEvent.MessageUpdated -> {
                var updatedList: List<MessageItem>? = null
                _messagesByChat.update { current ->
                    val existing = current[event.chatId] ?: return@update current
                    var changed = false
                    val patched = existing.map { msg ->
                        if (msg.id == event.messageId) {
                            if (msg.isRead != event.isRead || msg.isDelivered != event.isDelivered || msg.error != event.error) {
                                changed = true
                                msg.copy(
                                    isRead = event.isRead,
                                    isDelivered = event.isDelivered,
                                    error = event.error,
                                )
                            } else msg
                        } else msg
                    }
                    if (!changed) return@update current
                    updatedList = patched
                    current + (event.chatId to patched)
                }
                updatedList?.let { list ->
                    scope.launch {
                        cache?.saveMessages(event.chatId, list.filter { it.id >= 0 })
                    }
                }
            }
            is SocketEvent.ChatUpdated -> {
                _chats.update { current ->
                    val updated = current.filterNot { it.id == event.chat.id } + event.chat
                    updated.sortedByDescending { it.lastMessageDate }
                }
            }
            is SocketEvent.ReactionsUpdated -> {
                if (activeChatId == event.chatId) {
                    scope.launch { loadMessages(event.chatId) }
                }
            }
        }
    }

    private suspend fun checkCompatibility(cfg: BridgeConfig) {
        api.checkStatus(cfg).onSuccess { st ->
            _compatibilityHint.value = when {
                st.minAndroidApiVersion > BridgeApi.API_VERSION ->
                    "Update Cobalt on your phone to match your Mac."
                st.apiVersion < BridgeApi.API_VERSION ->
                    "Update Cobalt on your Mac for the latest features."
                else -> null
            }
            _updateAvailable.value = if (st.androidVersionCode > BuildConfig.VERSION_CODE) {
                st.androidVersionCode to st.androidVersionName.ifBlank { "new" }
            } else {
                null
            }
        }
    }

    suspend fun refreshChats(search: String = ""): Boolean {
        val cfg = _config.value
        if (!cfg.isConfigured) return false
        if (search.isBlank()) {
            scope.launch { checkCompatibility(cfg) }
        }
        return api.getChats(cfg, search).fold(
            onSuccess = { list ->
                _chats.value = list
                if (search.isBlank()) cache?.saveChats(list)
                recordFaceTimeLinksFromChats(list)
                _error.value = null
                true
            },
            onFailure = { e ->
                _error.value = e.message ?: "Could not load conversations"
                false
            }
        )
    }

    suspend fun loadMessages(chatId: Long, before: Long = 0): Boolean {
        val cfg = _config.value
        if (!cfg.isConfigured) return false
        return kotlinx.coroutines.withContext(Dispatchers.IO) {
            if (before == 0L && _messagesByChat.value[chatId].isNullOrEmpty()) {
                val cached = cache?.loadMessages(chatId).orEmpty()
                if (cached.isNotEmpty()) {
                    _messagesByChat.update { it + (chatId to cached) }
                    recordFaceTimeLinksFromMessages(chatId, cached)
                }
            }
            api.getMessages(cfg, chatId, limit = 60, before = before)
        }.fold(
            onSuccess = { (items, hasMore) ->
                var updatedList: List<MessageItem> = items
                _messagesByChat.update { current ->
                    val existing = current[chatId].orEmpty()
                    val merged = if (before > 0) {
                        sortMessages((items + existing).distinctBy { it.id })
                    } else {
                        val pending = existing.filter { it.id < 0 }.toMutableList()
                        for (real in items) {
                            if (!real.isFromMe) continue
                            val idx = pending.indexOfFirst { p ->
                                p.text.trim() == real.text.trim() && real.date >= p.date - 60_000L
                            }
                            if (idx >= 0) pending.removeAt(idx)
                        }
                        sortMessages(items + pending)
                    }
                    updatedList = merged
                    current + (chatId to merged)
                }
                if (before == 0L) cache?.saveMessages(chatId, updatedList.filter { it.id >= 0 })
                recordFaceTimeLinksFromMessages(chatId, updatedList)
                _hasMoreByChat.update { it + (chatId to hasMore) }
                _error.value = null
                true
            },
            onFailure = { e ->
                _error.value = e.message ?: "Could not load messages"
                false
            }
        )
    }

    suspend fun markChatRead(chatId: Long) {
        val lastMsgId = _chats.value.firstOrNull { it.id == chatId }?.lastMessageId
            ?: _messagesByChat.value[chatId]?.lastOrNull { it.id >= 0 }?.id
            ?: 0L
        _chats.update { list ->
            list.map { if (it.id == chatId) it.copy(unreadCount = 0) else it }
        }
        val cfg = _config.value
        if (cfg.isConfigured) {
            api.markChatRead(cfg, chatId, lastMsgId)
        }
    }

    suspend fun loadContacts(): Boolean {
        val cfg = _config.value
        if (!cfg.isConfigured) return false
        return api.getContacts(cfg).fold(
            onSuccess = {
                _contacts.value = it
                cache?.saveContacts(it)
                true
            },
            onFailure = { false }
        )
    }

    suspend fun saveContactAlias(handle: String, name: String): Result<Unit> {
        val cfg = _config.value
        return api.saveContactAlias(cfg, handle, name).onSuccess {
            loadContacts()
            refreshChats()
        }
    }

    suspend fun sendMessage(chatId: Long, text: String): Result<Unit> {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return Result.success(Unit)
        val tempId = nextTempId.getAndDecrement()
        val chat = _chats.value.firstOrNull { it.id == chatId }
        val optimistic = MessageItem(
            id = tempId,
            guid = "local-$tempId",
            chatId = chatId,
            chatGuid = chat?.guid,
            text = trimmed,
            date = System.currentTimeMillis(),
            isFromMe = true,
            senderHandle = null,
            senderName = "Me",
            service = chat?.service ?: "iMessage",
            isRead = false,
            isDelivered = false,
            error = 0,
            attachments = emptyList(),
            sendState = "sending",
        )
        _messagesByChat.update { current ->
            val existing = current[chatId].orEmpty()
            current + (chatId to sortMessages(existing + optimistic))
        }
        val cfg = _config.value
        return api.sendText(cfg, chatId, trimmed).onFailure { e ->
            _messagesByChat.update { current ->
                val existing = current[chatId] ?: return@update current
                current + (chatId to existing.map {
                    if (it.id == tempId) it.copy(sendState = "failed", error = 1) else it
                })
            }
            _error.value = e.message ?: "Send failed"
        }
    }

    suspend fun retryMessage(chatId: Long, tempId: Long, text: String): Result<Unit> {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return Result.success(Unit)
        val cfg = _config.value
        if (!cfg.isConfigured) return Result.failure(IllegalStateException("Not configured"))

        // If retrying a temporary optimistic bubble, flip it back to "sending" in place (no duplicate).
        if (tempId < 0) {
            _messagesByChat.update { current ->
                val existing = current[chatId] ?: return@update current
                current + (chatId to existing.map {
                    if (it.id == tempId) it.copy(sendState = "sending", error = 0) else it
                })
            }
            return api.sendText(cfg, chatId, trimmed).onFailure { e ->
                _messagesByChat.update { current ->
                    val existing = current[chatId] ?: return@update current
                    current + (chatId to existing.map {
                        if (it.id == tempId) it.copy(sendState = "failed", error = 1) else it
                    })
                }
                _error.value = e.message ?: "Send failed"
            }
        }

        // For an existing failed server row, hide that old failed entry locally while sending a replacement.
        _messagesByChat.update { current ->
            val existing = current[chatId] ?: return@update current
            current + (chatId to existing.filterNot { it.id == tempId })
        }
        return sendMessage(chatId, trimmed)
    }

    suspend fun sendNewMessage(handle: String, text: String): Result<Unit> {
        val cfg = _config.value
        return api.sendToHandle(cfg, handle, text).onSuccess {
            refreshChats()
        }.onFailure { e ->
            _error.value = e.message ?: "Send failed"
        }
    }

    suspend fun sendAttachment(
        chatId: Long,
        filename: String,
        mimeType: String,
        dataBase64: String,
        caption: String,
    ): Result<Unit> {
        val cfg = _config.value
        return api.sendAttachment(cfg, chatId, filename, mimeType, dataBase64, caption).onFailure { e ->
            _error.value = e.message ?: "Attachment upload failed"
        }
    }

    private fun recordFaceTimeLinksFromMessages(chatId: Long, messages: List<MessageItem>) {
        val newest = messages
            .asReversed()
            .firstNotNullOfOrNull { msg ->
                val url = extractFaceTimeUrl(msg.text) ?: return@firstNotNullOfOrNull null
                SavedFaceTimeLink(
                    url = url,
                    senderName = if (msg.isFromMe) "You" else msg.senderName,
                    date = msg.date,
                )
            } ?: return
        var changed = false
        var snapshot: Map<Long, SavedFaceTimeLink> = emptyMap()
        _faceTimeLinksByChat.update { current ->
            val prev = current[chatId]
            if (prev != null && prev.url == newest.url && prev.date >= newest.date) {
                return@update current
            }
            if (prev != null && prev.date > newest.date) {
                return@update current
            }
            changed = true
            (current + (chatId to newest)).also { snapshot = it }
        }
        if (changed) {
            scope.launch { cache?.saveFaceTimeLinks(snapshot) }
        }
    }

    private fun recordFaceTimeLinksFromChats(chats: List<ChatSummary>) {
        var changed = false
        var snapshot: Map<Long, SavedFaceTimeLink> = emptyMap()
        _faceTimeLinksByChat.update { current ->
            var next = current
            for (chat in chats) {
                val url = extractFaceTimeUrl(chat.lastMessageText) ?: continue
                val candidate = SavedFaceTimeLink(
                    url = url,
                    senderName = if (chat.lastMessageIsFromMe) "You" else chat.displayName,
                    date = chat.lastMessageDate,
                )
                val prev = next[chat.id]
                if (prev == null || (candidate.date >= prev.date && candidate.url != prev.url)) {
                    next = next + (chat.id to candidate)
                    changed = true
                }
            }
            if (changed) snapshot = next
            next
        }
        if (changed) {
            scope.launch { cache?.saveFaceTimeLinks(snapshot) }
        }
    }
}
