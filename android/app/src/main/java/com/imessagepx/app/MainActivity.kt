package com.imessagepx.app

import android.Manifest
import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import com.imessagepx.app.service.SyncCheckWorker
import com.imessagepx.app.service.SyncService
import com.imessagepx.app.ui.ChatListScreen
import com.imessagepx.app.ui.FaceTimeCallOverlay
import com.imessagepx.app.ui.FaceTimeCallSession
import com.imessagepx.app.ui.ImageLightbox
import com.imessagepx.app.ui.InfoSheet
import com.imessagepx.app.ui.NewChatSheet
import com.imessagepx.app.ui.SetupScreen
import com.imessagepx.app.ui.ThreadScreen
import com.imessagepx.app.ui.theme.IMessagePXTheme

private sealed class AppRoute(val depth: Int) {
    data object Setup : AppRoute(0)
    data object ChatList : AppRoute(1)
    data class Thread(val chatId: Long) : AppRoute(2)
    data class Info(val chatId: Long) : AppRoute(3)
}

class MainActivity : ComponentActivity() {
    private val notifPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    private var pendingChatId by mutableStateOf<Long?>(null)
    private var pendingPair by mutableStateOf<Pair<String, String>?>(null)
    private var isInPip by mutableStateOf(false)
    private var hasActiveFaceTime = false

    private fun supportsPip(): Boolean =
        packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)

    private fun buildPipParams(autoEnter: Boolean): PictureInPictureParams {
        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(Rational(9, 16))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(autoEnter)
            builder.setSeamlessResizeEnabled(true)
        }
        return builder.build()
    }

    private fun updatePipAutoEnter(active: Boolean) {
        hasActiveFaceTime = active
        if (!supportsPip()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { setPictureInPictureParams(buildPipParams(autoEnter = active)) }
        }
    }

    private fun enterFaceTimePip() {
        if (!hasActiveFaceTime || !supportsPip()) return
        runCatching { enterPictureInPictureMode(buildPipParams(autoEnter = true)) }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S && hasActiveFaceTime) {
            enterFaceTimePip()
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration,
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isInPip = isInPictureInPictureMode
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        handleIntent(intent)
        val app = application as App

        setContent {
            IMessagePXTheme {
                val config by app.repository.config.collectAsState()
                val connected by app.repository.connected.collectAsState()
                val chats by app.repository.chats.collectAsState()
                val contacts by app.repository.contacts.collectAsState()
                val messagesByChat by app.repository.messagesByChat.collectAsState()
                val hasMoreByChat by app.repository.hasMoreByChat.collectAsState()
                val faceTimeLinksByChat by app.repository.faceTimeLinksByChat.collectAsState()
                val error by app.repository.error.collectAsState()
                val compatHint by app.repository.compatibilityHint.collectAsState()
                val updateAvailable by app.repository.updateAvailable.collectAsState()
                var updatingApk by remember { mutableStateOf(false) }
                var updateError by remember { mutableStateOf<String?>(null) }

                var showSettings by remember { mutableStateOf(false) }
                var activeChatId by remember { mutableStateOf<Long?>(null) }
                var showInfo by remember { mutableStateOf(false) }
                var showNewChat by remember { mutableStateOf(false) }
                var lightboxImageUrl by remember { mutableStateOf<String?>(null) }
                var activeFaceTime by remember { mutableStateOf<FaceTimeCallSession?>(null) }

                LaunchedEffect(activeFaceTime != null) {
                    updatePipAutoEnter(activeFaceTime != null)
                }

                LaunchedEffect(config.isConfigured) {
                    if (config.isConfigured) {
                        SyncService.start(this@MainActivity)
                        SyncCheckWorker.schedulePeriodic(this@MainActivity)
                        app.repository.refreshChats()
                    }
                }

                LaunchedEffect(pendingPair) {
                    val pair = pendingPair ?: return@LaunchedEffect
                    val (url, token) = pair
                    pendingPair = null
                    app.settings.save(url, token)
                    showSettings = false
                }

                LaunchedEffect(pendingChatId) {
                    val target = pendingChatId
                    if (target != null && target > 0L) {
                        activeChatId = target
                        showInfo = false
                        pendingChatId = null
                    }
                }

                LaunchedEffect(activeChatId) {
                    app.repository.activeChatId = activeChatId
                    val cid = activeChatId
                    if (cid != null) {
                        SyncService.cancelChatNotification(this@MainActivity, cid)
                        // Let the 260ms slide animation complete before kicking off disk/network load.
                        kotlinx.coroutines.delay(260)
                        if (app.repository.activeChatId == cid) {
                            app.repository.loadMessages(cid)
                            app.repository.markChatRead(cid)
                        }
                    }
                }

                val route: AppRoute = when {
                    !config.isConfigured || showSettings -> AppRoute.Setup
                    activeChatId != null && showInfo -> AppRoute.Info(activeChatId!!)
                    activeChatId != null -> AppRoute.Thread(activeChatId!!)
                    else -> AppRoute.ChatList
                }

                val iosEasing = remember { CubicBezierEasing(0.32f, 0.72f, 0f, 1f) }
                Box(modifier = Modifier.fillMaxSize()) {
                    if (!config.isConfigured || showSettings) {
                        SetupScreen(
                            initialConfig = config,
                            api = app.repository.api,
                            canCancel = config.isConfigured,
                            onSaved = { url, token ->
                                app.settings.save(url, token)
                                showSettings = false
                            },
                            onCancel = { showSettings = false },
                        )
                    } else {
                        // Keep ChatListScreen alive underneath ThreadScreen so back navigation never recomposes the list.
                        val threadVisible = activeChatId != null
                        val slideProgress by androidx.compose.animation.core.animateFloatAsState(
                            targetValue = if (threadVisible) 1f else 0f,
                            animationSpec = tween(260, easing = iosEasing),
                            label = "threadSlide",
                        )

                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    translationX = -size.width * 0.24f * slideProgress
                                },
                        ) {
                            ChatListScreen(
                                chats = chats,
                                connected = connected,
                                error = updateError ?: compatHint ?: error,
                                updateVersion = updateAvailable?.second,
                                updating = updatingApk,
                                onInstallUpdate = {
                                    if (updatingApk || !config.isConfigured) return@ChatListScreen
                                    updatingApk = true
                                    updateError = null
                                    lifecycleScope.launch {
                                        val result = downloadAndInstallApk(config.normalizedBaseUrl(), app.repository.api.client)
                                        result.onFailure { e ->
                                            updateError = e.message ?: "Update download failed"
                                        }
                                        updatingApk = false
                                    }
                                },
                                onOpenChat = {
                                    activeChatId = it.id
                                    showInfo = false
                                },
                                onRefresh = { search -> app.repository.refreshChats(search) },
                                onOpenSettings = { showSettings = true },
                                onNewChat = { showNewChat = true },
                            )
                        }

                        AnimatedVisibility(
                            visible = activeChatId != null,
                            enter = slideInHorizontally(
                                animationSpec = tween(260, easing = iosEasing),
                                initialOffsetX = { it },
                            ),
                            exit = slideOutHorizontally(
                                animationSpec = tween(240, easing = iosEasing),
                                targetOffsetX = { it },
                            ),
                        ) {
                            val cid = activeChatId ?: return@AnimatedVisibility
                            val chat = chats.firstOrNull { it.id == cid } ?: return@AnimatedVisibility
                            BackHandler {
                                when {
                                    activeFaceTime != null -> activeFaceTime = null
                                    lightboxImageUrl != null -> lightboxImageUrl = null
                                    showInfo -> showInfo = false
                                    else -> activeChatId = null
                                }
                            }
                            Box(modifier = Modifier.fillMaxSize()) {
                                ThreadScreen(
                                    chat = chat,
                                    messages = messagesByChat[chat.id].orEmpty(),
                                    hasMore = hasMoreByChat[chat.id] ?: false,
                                    savedFaceTimeLink = faceTimeLinksByChat[chat.id],
                                    config = config,
                                    api = app.repository.api,
                                    onBack = { activeChatId = null },
                                    onOpenInfo = { showInfo = true },
                                    onOpenImage = { lightboxImageUrl = it },
                                    onOpenFaceTime = { url ->
                                        activeFaceTime = FaceTimeCallSession(
                                            url = url,
                                            title = chat.displayName,
                                        )
                                    },
                                    onLoadOlder = { beforeId ->
                                        app.repository.loadMessages(chat.id, before = beforeId)
                                    },
                                    onSendText = { text -> app.repository.sendMessage(chat.id, text) },
                                    onRetryMessage = { tempId, text ->
                                        app.repository.retryMessage(chat.id, tempId, text)
                                    },
                                    onSendAttachment = { filename, mime, b64, caption ->
                                        app.repository.sendAttachment(chat.id, filename, mime, b64, caption)
                                    },
                                )

                                AnimatedVisibility(
                                    visible = showInfo,
                                    enter = slideInHorizontally(
                                        animationSpec = tween(240, easing = iosEasing),
                                        initialOffsetX = { it },
                                    ),
                                    exit = slideOutHorizontally(
                                        animationSpec = tween(220, easing = iosEasing),
                                        targetOffsetX = { it },
                                    ),
                                ) {
                                    InfoSheet(
                                        chat = chat,
                                        messages = messagesByChat[chat.id].orEmpty(),
                                        config = config,
                                        api = app.repository.api,
                                        onBack = { showInfo = false },
                                        onOpenImage = { lightboxImageUrl = it },
                                        onSaveAlias = { handle, name ->
                                            app.repository.saveContactAlias(handle, name)
                                        },
                                    )
                                }
                            }
                        }
                    }

                    ImageLightbox(
                        imageUrl = lightboxImageUrl,
                        onDismiss = { lightboxImageUrl = null },
                    )

                    FaceTimeCallOverlay(
                        session = activeFaceTime,
                        isInPip = isInPip,
                        canEnterPip = supportsPip(),
                        onEnterPip = { enterFaceTimePip() },
                        onDismiss = { activeFaceTime = null },
                    )

                    AnimatedVisibility(
                        visible = showNewChat,
                        enter = slideInVertically(
                            animationSpec = tween(260, easing = iosEasing),
                            initialOffsetY = { it },
                        ) + fadeIn(tween(160)),
                        exit = slideOutVertically(
                            animationSpec = tween(220, easing = iosEasing),
                            targetOffsetY = { it },
                        ) + fadeOut(tween(140)),
                    ) {
                        NewChatSheet(
                            contacts = contacts,
                            onDismiss = { showNewChat = false },
                            onSaveAlias = { handle, name -> app.repository.saveContactAlias(handle, name) },
                            onSend = { handle, text -> app.repository.sendNewMessage(handle, text) },
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private suspend fun downloadAndInstallApk(baseUrl: String, client: okhttp3.OkHttpClient): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val outDir = File(cacheDir, "attachments").apply { mkdirs() }
                val tmp = File(outDir, "cobalt-update.apk.tmp")
                val target = File(outDir, "cobalt-update.apk")
                val req = Request.Builder().url("$baseUrl/download/cobalt.apk").get().build()
                client.newCall(req).execute().use { res ->
                    if (!res.isSuccessful) error("HTTP ${res.code}")
                    val body = res.body ?: error("Empty download")
                    tmp.outputStream().use { out -> body.byteStream().copyTo(out) }
                }
                if (target.exists()) target.delete()
                if (!tmp.renameTo(target)) tmp.copyTo(target, overwrite = true)

                val uri = FileProvider.getUriForFile(
                    this@MainActivity,
                    "$packageName.fileprovider",
                    target,
                )
                val installIntent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                startActivity(installIntent)
            }
        }

    private fun handleIntent(intent: Intent?) {
        val data = intent?.data
        if (data != null && data.scheme == "cobalt" && data.host == "pair") {
            val url = data.getQueryParameter("url")?.trim()?.trimEnd('/')
            val token = data.getQueryParameter("token")?.trim()
            if (!url.isNullOrBlank() && !token.isNullOrBlank() &&
                (url.startsWith("http://") || url.startsWith("https://"))
            ) {
                pendingPair = url to token
                return
            }
        }
        val chatId = intent?.getLongExtra(SyncService.EXTRA_CHAT_ID, -1L) ?: -1L
        if (chatId > 0L) {
            pendingChatId = chatId
        }
    }
}
