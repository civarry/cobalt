package com.imessagepx.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import com.imessagepx.app.App
import com.imessagepx.app.MainActivity
import com.imessagepx.app.data.BridgeConfig
import com.imessagepx.app.data.BridgeSocket
import com.imessagepx.app.data.ChatSummary
import com.imessagepx.app.data.MessageItem
import com.imessagepx.app.data.SocketEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class SyncService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var socket: BridgeSocket
    private var reconnectJob: Job? = null
    private var currentConfig: BridgeConfig = BridgeConfig()
    private var stopped = false

    override fun onCreate() {
        super.onCreate()
        ensureChannels(this)
        val app = application as App

        socket = BridgeSocket { event ->
            app.repository.handleSocketEvent(event)
            if (event is SocketEvent.Connected) {
                updateForegroundNotification("Connected to Cobalt on Mac")
            } else if (event is SocketEvent.Disconnected) {
                updateForegroundNotification("Reconnecting to Mac...")
                scheduleReconnect()
            }
        }

        startForeground(FOREGROUND_ID, buildStatusNotification("Connecting to Mac..."))

        serviceScope.launch {
            app.repository.incomingNotifications.collect { (chat, message) ->
                showMessageNotification(chat, message)
            }
        }

        serviceScope.launch {
            app.settings.configFlow.collect { cfg ->
                currentConfig = cfg
                if (cfg.isConfigured) {
                    socket.connect(cfg)
                } else {
                    socket.disconnect()
                    updateForegroundNotification("Not configured")
                }
            }
        }
    }

    private fun scheduleReconnect() {
        if (stopped || !currentConfig.isConfigured) return
        if (reconnectJob?.isActive == true) return
        reconnectJob = serviceScope.launch {
            delay(4_000)
            if (!stopped && currentConfig.isConfigured) {
                socket.connect(currentConfig)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return START_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        // Android 15+ enforces a 6h/24h cap on dataSync foreground services.
        stopSelf()
    }

    override fun onDestroy() {
        stopped = true
        reconnectJob?.cancel()
        socket.disconnect()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun buildStatusNotification(text: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL_STATUS)
            .setSmallIcon(android.R.drawable.sym_action_chat)
            .setContentTitle("Cobalt")
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(openIntent)
            .build()
    }

    private fun updateForegroundNotification(text: String) {
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(FOREGROUND_ID, buildStatusNotification(text))
    }

    private fun showMessageNotification(chat: ChatSummary?, msg: MessageItem) {
        val title = chat?.displayName ?: msg.senderName
        val body = msg.text.ifBlank {
            if (msg.attachments.isNotEmpty()) "Sent an attachment" else "New message"
        }
        val text = if (chat?.isGroup == true) "${msg.senderName}: $body" else body
        postMessageNotification(this, msg.chatId, title, text)
    }

    companion object {
        const val CHANNEL_STATUS = "imessagepx_status"
        const val CHANNEL_MESSAGES = "imessagepx_messages"
        const val FOREGROUND_ID = 101
        const val EXTRA_CHAT_ID = "extra_chat_id"
        const val KEY_TEXT_REPLY = "key_text_reply"

        fun start(context: Context) {
            val intent = Intent(context, SyncService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun ensureChannels(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = context.getSystemService(NotificationManager::class.java)
                nm.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_STATUS,
                        "Bridge Connection",
                        NotificationManager.IMPORTANCE_MIN,
                    ).apply { description = "Keeps live iMessage sync connected" }
                )
                nm.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_MESSAGES,
                        "Messages",
                        NotificationManager.IMPORTANCE_HIGH,
                    ).apply { description = "Incoming iMessage notifications" }
                )
            }
        }

        fun postMessageNotification(context: Context, chatId: Long, title: String, body: String) {
            val openIntent = PendingIntent.getActivity(
                context,
                chatId.toInt(),
                Intent(context, MainActivity::class.java).apply {
                    putExtra(EXTRA_CHAT_ID, chatId)
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                },
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )

            val remoteInput = RemoteInput.Builder(KEY_TEXT_REPLY)
                .setLabel("Reply")
                .build()
            val replyIntent = PendingIntent.getBroadcast(
                context,
                chatId.toInt() + 10_000,
                Intent(context, NotificationReplyReceiver::class.java).apply {
                    putExtra(EXTRA_CHAT_ID, chatId)
                },
                PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val replyAction = NotificationCompat.Action.Builder(
                android.R.drawable.ic_menu_send,
                "Reply",
                replyIntent,
            ).addRemoteInput(remoteInput).build()

            val notification = NotificationCompat.Builder(context, CHANNEL_MESSAGES)
                .setSmallIcon(android.R.drawable.sym_action_chat)
                .setContentTitle(title)
                .setContentText(body)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(openIntent)
                .addAction(replyAction)
                .build()

            val nm = context.getSystemService(NotificationManager::class.java)
            nm.notify(chatId.toInt() + 1000, notification)
        }

        fun cancelChatNotification(context: Context, chatId: Long) {
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.cancel(chatId.toInt() + 1000)
        }
    }
}

class NotificationReplyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val chatId = intent.getLongExtra(SyncService.EXTRA_CHAT_ID, -1L)
        val replyText = RemoteInput.getResultsFromIntent(intent)
            ?.getCharSequence(SyncService.KEY_TEXT_REPLY)
            ?.toString()
            ?.trim()
            .orEmpty()
        if (chatId <= 0L || replyText.isEmpty()) return

        val pendingResult = goAsync()
        val app = context.applicationContext as App
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val cfg = app.settings.configFlow.first()
                val result = if (cfg.isConfigured) {
                    app.repository.api.sendText(cfg, chatId, replyText)
                } else {
                    Result.failure(IllegalStateException("Not configured"))
                }
                val nm = context.getSystemService(NotificationManager::class.java)
                if (result.isSuccess) {
                    nm.cancel(chatId.toInt() + 1000)
                } else {
                    val failNotif = NotificationCompat.Builder(context, SyncService.CHANNEL_MESSAGES)
                        .setSmallIcon(android.R.drawable.stat_notify_error)
                        .setContentTitle("Cobalt")
                        .setContentText("Reply failed to send. Open Cobalt to retry.")
                        .setAutoCancel(true)
                        .build()
                    nm.notify(chatId.toInt() + 1000, failNotif)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
