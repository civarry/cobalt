package com.imessagepx.app.service

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.imessagepx.app.App
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

class SyncCheckWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? App ?: return Result.success()
        val cfg = app.settings.configFlow.first()
        if (!cfg.isConfigured) return Result.success()

        val previousById = app.cache.loadChats().associateBy { it.id }
        val fetched = app.repository.api.getChats(cfg, limit = 30)
            .getOrElse { return Result.retry() }

        if (previousById.isNotEmpty() && !app.repository.connected.value) {
            SyncService.ensureChannels(applicationContext)
            fetched.forEach { chat ->
                val prev = previousById[chat.id]
                val isNew = prev == null || chat.lastMessageId > prev.lastMessageId
                if (isNew && !chat.lastMessageIsFromMe && chat.unreadCount > 0 && chat.lastMessageId > 0L) {
                    val body = chat.lastMessageText.ifBlank {
                        if (chat.lastMessageHasAttachment) "Sent an attachment" else "New message"
                    }
                    SyncService.postMessageNotification(
                        context = applicationContext,
                        chatId = chat.id,
                        title = chat.displayName,
                        body = body,
                    )
                }
            }
        }

        if (fetched.isNotEmpty()) {
            val fetchedIds = fetched.mapTo(HashSet()) { it.id }
            val merged = (fetched + previousById.values.filterNot { it.id in fetchedIds })
                .sortedByDescending { it.lastMessageDate }
            app.cache.saveChats(merged)
        }

        return Result.success()
    }

    companion object {
        private const val WORK_NAME = "cobalt_sync_check"

        fun schedulePeriodic(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = PeriodicWorkRequestBuilder<SyncCheckWorker>(15, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }
    }
}
