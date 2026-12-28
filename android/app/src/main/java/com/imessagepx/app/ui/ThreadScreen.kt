package com.imessagepx.app.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import android.util.Base64
import android.util.Patterns
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.text.ClickableText
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.ui.unit.sp
import com.imessagepx.app.data.ReactionItem
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.imessagepx.app.data.BridgeApi
import com.imessagepx.app.data.BridgeConfig
import com.imessagepx.app.data.ChatSummary
import com.imessagepx.app.data.MessageItem
import com.imessagepx.app.data.SavedFaceTimeLink
import com.imessagepx.app.data.extractFaceTimeUrl
import com.imessagepx.app.data.isFaceTimeJoinUrl
import com.imessagepx.app.data.textWithoutFaceTimeUrl
import com.imessagepx.app.ui.theme.CobaltTokens
import com.imessagepx.app.ui.theme.IMessageBlue
import com.imessagepx.app.ui.theme.IMessageBlueLightTop
import com.imessagepx.app.ui.theme.IMessageGreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private const val GROUP_GAP_MS = 5 * 60 * 1000L
private const val HEADER_GAP_MS = 30 * 60 * 1000L

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThreadScreen(
    chat: ChatSummary,
    messages: List<MessageItem>,
    hasMore: Boolean,
    savedFaceTimeLink: SavedFaceTimeLink?,
    config: BridgeConfig,
    api: BridgeApi,
    onBack: () -> Unit,
    onOpenInfo: () -> Unit,
    onOpenImage: (String) -> Unit,
    onOpenFaceTime: (String) -> Unit,
    onLoadOlder: suspend (Long) -> Boolean,
    onSendText: suspend (String) -> Result<Unit>,
    onRetryMessage: suspend (tempId: Long, text: String) -> Result<Unit>,
    onSendAttachment: suspend (filename: String, mimeType: String, base64: String, caption: String) -> Result<Unit>,
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    var draft by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var loadingOlder by remember { mutableStateOf(false) }
    var sendError by remember { mutableStateOf<String?>(null) }
    var expandedTimeId by remember { mutableStateOf<Long?>(null) }
    var showFaceTimeSheet by remember { mutableStateOf(false) }

    val effectiveFaceTimeLink = remember(messages, savedFaceTimeLink) {
        val fromMessages = messages.asReversed().firstNotNullOfOrNull { msg ->
            val url = extractFaceTimeUrl(msg.text) ?: return@firstNotNullOfOrNull null
            SavedFaceTimeLink(
                url = url,
                senderName = if (msg.isFromMe) "You" else msg.senderName,
                date = msg.date,
            )
        }
        when {
            fromMessages == null -> savedFaceTimeLink
            savedFaceTimeLink == null -> fromMessages
            fromMessages.date >= savedFaceTimeLink.date -> fromMessages
            else -> savedFaceTimeLink
        }
    }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        sending = true
        sendError = null
        scope.launch {
            val payload = withContext(Dispatchers.IO) {
                val cr = context.contentResolver
                val mime = cr.getType(uri) ?: "image/jpeg"
                var filename = "photo.jpg"
                cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        c.getString(0)?.takeIf { it.isNotBlank() }?.let { filename = it }
                    }
                }
                val bytes = cr.openInputStream(uri)?.use { it.readBytes() } ?: return@withContext null
                Triple(filename, mime, Base64.encodeToString(bytes, Base64.NO_WRAP))
            }
            if (payload == null) {
                sendError = "Could not read selected image"
            } else {
                val caption = draft.trim()
                onSendAttachment(payload.first, payload.second, payload.third, caption)
                    .onSuccess {
                        draft = ""
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                    .onFailure { sendError = it.message ?: "Upload failed" }
            }
            sending = false
        }
    }

    val lastOutgoingId = remember(messages) {
        messages.lastOrNull { it.isFromMe }?.id
    }
    val latestFaceTimeMsgId = remember(messages) {
        messages.lastOrNull { extractFaceTimeUrl(it.text) != null }?.id
    }
    val reversedMessages = remember(messages) { messages.asReversed() }
    // Show jump-to-latest only after scrolling meaningfully above recent messages (~6+ bubbles up).
    val showJumpToBottom by remember {
        derivedStateOf { listState.firstVisibleItemIndex >= 6 }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Surface(
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.statusBarsPadding()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 6.dp),
                    ) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier.align(Alignment.CenterStart),
                        ) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back",
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }

                        // Centered iMessage avatar + name (tap for Group Info / Contact Info)
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .align(Alignment.Center)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable(onClick = onOpenInfo)
                                .padding(horizontal = 16.dp, vertical = 2.dp),
                        ) {
                            ChatAvatar(
                                chat = chat,
                                size = 40.dp,
                                ringColor = MaterialTheme.colorScheme.surface,
                            )
                            Spacer(Modifier.height(2.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = chat.displayName,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.widthIn(max = 200.dp),
                                )
                                Icon(
                                    imageVector = Icons.Default.ChevronRight,
                                    contentDescription = "Info",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                        }

                        IconButton(
                            onClick = { showFaceTimeSheet = true },
                            modifier = Modifier.align(Alignment.CenterEnd),
                        ) {
                            Box(contentAlignment = Alignment.TopEnd) {
                                Icon(
                                    imageVector = Icons.Default.Videocam,
                                    contentDescription = "FaceTime",
                                    tint = if (effectiveFaceTimeLink != null) IMessageGreen else MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(24.dp),
                                )
                            }
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                }
            }
        },
        bottomBar = {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding(),
            ) {
                Column {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                    sendError?.let {
                        Text(
                            text = it,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        IconButton(
                            enabled = !sending,
                            onClick = {
                                imagePicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            modifier = Modifier
                                .size(CobaltTokens.ComposerPlusSize)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceVariant),
                        ) {
                            Icon(
                                Icons.Default.Add,
                                contentDescription = "Attach photo",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(22.dp),
                            )
                        }

                        Spacer(Modifier.width(8.dp))

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = CobaltTokens.ComposerMinHeight)
                                .clip(RoundedCornerShape(CobaltTokens.ComposerRadius))
                                .border(
                                    width = 1.dp,
                                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.65f),
                                    shape = RoundedCornerShape(CobaltTokens.ComposerRadius),
                                )
                                .background(MaterialTheme.colorScheme.background)
                                .padding(
                                    start = CobaltTokens.ComposerStartPadding,
                                    end = CobaltTokens.ComposerEndPadding,
                                    top = 6.dp,
                                    bottom = 6.dp,
                                ),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.Bottom,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(vertical = 4.dp),
                                    contentAlignment = Alignment.CenterStart,
                                ) {
                                    if (draft.isEmpty()) {
                                        Text(
                                            text = if (chat.service.equals("SMS", ignoreCase = true)) "Text Message" else "iMessage",
                                            fontSize = CobaltTokens.ComposerTextSize,
                                            lineHeight = CobaltTokens.ComposerLineHeight,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    BasicTextField(
                                        value = draft,
                                        onValueChange = {
                                            draft = it
                                            sendError = null
                                        },
                                        maxLines = 5,
                                        textStyle = MaterialTheme.typography.bodyLarge.copy(
                                            fontSize = CobaltTokens.ComposerTextSize,
                                            lineHeight = CobaltTokens.ComposerLineHeight,
                                            color = MaterialTheme.colorScheme.onBackground,
                                        ),
                                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }

                                AnimatedVisibility(
                                    visible = draft.isNotBlank() || sending,
                                    enter = scaleIn(
                                        initialScale = 0.6f,
                                        animationSpec = spring(
                                            dampingRatio = Spring.DampingRatioMediumBouncy,
                                            stiffness = Spring.StiffnessMedium,
                                        ),
                                    ) + fadeIn(tween(120)),
                                    exit = scaleOut(targetScale = 0.6f, animationSpec = tween(100)) + fadeOut(tween(100)),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .padding(start = 6.dp)
                                            .size(CobaltTokens.ComposerSendSize)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.primary)
                                            .clickable(enabled = draft.isNotBlank() && !sending) {
                                                val text = draft.trim()
                                                draft = ""
                                                sendError = null
                                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                scope.launch {
                                                    onSendText(text)
                                                }
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (sending) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(16.dp),
                                                strokeWidth = 2.dp,
                                                color = Color.White,
                                            )
                                        } else {
                                            Icon(
                                                Icons.Default.ArrowUpward,
                                                contentDescription = "Send",
                                                tint = Color.White,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
        LazyColumn(
            state = listState,
            reverseLayout = true,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            itemsIndexed(reversedMessages, key = { _, msg -> msg.id }) { rIdx, msg ->
                val idx = messages.lastIndex - rIdx
                val prev = messages.getOrNull(idx - 1)
                val next = messages.getOrNull(idx + 1)

                val showTimeHeader = prev == null || (msg.date - prev.date) > HEADER_GAP_MS
                val sameSenderPrev = prev != null &&
                    !showTimeHeader &&
                    prev.isFromMe == msg.isFromMe &&
                    (msg.isFromMe || prev.senderHandle == msg.senderHandle) &&
                    (msg.date - prev.date) <= GROUP_GAP_MS
                val sameSenderNext = next != null &&
                    (next.date - msg.date) <= HEADER_GAP_MS &&
                    next.isFromMe == msg.isFromMe &&
                    (msg.isFromMe || next.senderHandle == msg.senderHandle) &&
                    (next.date - msg.date) <= GROUP_GAP_MS

                val isFirstInGroup = !sameSenderPrev
                val isLastInGroup = !sameSenderNext
                val showGroupName = chat.isGroup && !msg.isFromMe && isFirstInGroup
                val showGroupAvatar = chat.isGroup && !msg.isFromMe
                val isFailed = msg.sendState == "failed" || msg.error != 0
                val isSending = msg.sendState == "sending"
                val showStatus = msg.id == lastOutgoingId || isSending || isFailed

                Column(
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (showTimeHeader) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = if (idx == 0) 2.dp else 14.dp, bottom = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = formatThreadHeader(msg.date),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    Spacer(Modifier.height(if (isFirstInGroup) 6.dp else 2.dp))

                    MessageBubble(
                        message = msg,
                        isSms = chat.service.equals("SMS", ignoreCase = true),
                        isGroup = chat.isGroup,
                        isLatestFaceTimeLink = msg.id == latestFaceTimeMsgId,
                        isFirstInGroup = isFirstInGroup,
                        isLastInGroup = isLastInGroup,
                        showGroupName = showGroupName,
                        showGroupAvatar = showGroupAvatar,
                        showTimeDetail = expandedTimeId == msg.id,
                        statusLabel = if (showStatus) {
                            when {
                                isFailed -> "Not Delivered - Tap to retry"
                                isSending -> "Sending..."
                                msg.isRead -> "Read"
                                msg.isDelivered -> "Delivered"
                                else -> "Sent"
                            }
                        } else null,
                        config = config,
                        api = api,
                        onTap = {
                            if (isFailed && msg.text.isNotBlank()) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                scope.launch { listState.animateScrollToItem(0) }
                                scope.launch { onRetryMessage(msg.id, msg.text) }
                            } else {
                                expandedTimeId = if (expandedTimeId == msg.id) null else msg.id
                            }
                        },
                        onCopy = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("message", msg.text))
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        },
                        onOpenImage = onOpenImage,
                        onOpenFaceTime = onOpenFaceTime,
                    )
                }
            }

            if (hasMore && messages.isNotEmpty()) {
                item(key = "load_older") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        TextButton(
                            enabled = !loadingOlder,
                            onClick = {
                                loadingOlder = true
                                scope.launch {
                                    onLoadOlder(messages.first().id)
                                    loadingOlder = false
                                }
                            }
                        ) {
                            Text(if (loadingOlder) "Loading..." else "Load earlier messages")
                        }
                    }
                }
            }
        }

        // Subtle iOS-style jump-to-latest button (only appears after scrolling meaningfully up)
        AnimatedVisibility(
            visible = showJumpToBottom,
            enter = fadeIn(tween(160)) + scaleIn(initialScale = 0.85f, animationSpec = tween(160)),
            exit = fadeOut(tween(120)) + scaleOut(targetScale = 0.85f, animationSpec = tween(120)),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 14.dp, bottom = 12.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                shadowElevation = 4.dp,
                tonalElevation = 2.dp,
                modifier = Modifier
                    .size(36.dp)
                    .border(
                        width = CobaltTokens.DividerThickness,
                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f),
                        shape = CircleShape,
                    )
                    .clip(CircleShape)
                    .clickable {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        scope.launch { listState.animateScrollToItem(0) }
                    },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowDown,
                        contentDescription = "Jump to latest",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }
        }
    }

    if (showFaceTimeSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val saved = effectiveFaceTimeLink
        ModalBottomSheet(
            onDismissRequest = { showFaceTimeSheet = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(IMessageGreen),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Default.Videocam,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "FaceTime",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = if (saved != null) {
                                val whenText = if (saved.date > 0L) formatThreadHeader(saved.date) else "this chat"
                                "Saved link from $whenText"
                            } else {
                                "No saved link in this chat yet"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                if (saved != null) {
                    Button(
                        onClick = {
                            showFaceTimeSheet = false
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch {
                                onSendText("Joining our FaceTime link")
                            }
                            onOpenFaceTime(saved.url)
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = IMessageGreen,
                            contentColor = Color.White,
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(46.dp),
                    ) {
                        Text("Ping & Join", fontWeight = FontWeight.SemiBold)
                    }
                    OutlinedButton(
                        onClick = {
                            showFaceTimeSheet = false
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onOpenFaceTime(saved.url)
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp),
                    ) {
                        Text("Join Saved Link")
                    }
                    TextButton(
                        onClick = {
                            showFaceTimeSheet = false
                            draft = "Can you send a new FaceTime link?"
                        },
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                    ) {
                        Text("Ask for a New Link")
                    }
                } else {
                    Text(
                        text = "FaceTime links are created on an Apple device. Once they send one, Cobalt saves it here for 1-tap calls.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        onClick = {
                            showFaceTimeSheet = false
                            draft = "Can you send a FaceTime link?"
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = IMessageGreen,
                            contentColor = Color.White,
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(46.dp),
                    ) {
                        Text("Ask for a FaceTime Link", fontWeight = FontWeight.SemiBold)
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageBubble(
    message: MessageItem,
    isSms: Boolean,
    isGroup: Boolean,
    isLatestFaceTimeLink: Boolean,
    isFirstInGroup: Boolean,
    isLastInGroup: Boolean,
    showGroupName: Boolean,
    showGroupAvatar: Boolean,
    showTimeDetail: Boolean,
    statusLabel: String?,
    config: BridgeConfig,
    api: BridgeApi,
    onTap: () -> Unit,
    onCopy: () -> Unit,
    onOpenImage: (String) -> Unit,
    onOpenFaceTime: (String) -> Unit,
) {
    val isMe = message.isFromMe
    val faceTimeUrl = remember(message.text) { extractFaceTimeUrl(message.text) }
    val displayText = remember(message.text, faceTimeUrl) {
        if (faceTimeUrl != null) textWithoutFaceTimeUrl(message.text) else message.text
    }
    val textColor = if (isMe) Color.White else MaterialTheme.colorScheme.onSecondary
    val bubbleShape = iMessageBubbleShape(isMe, isFirstInGroup, isLastInGroup)
    val bubbleBrush = if (isMe) {
        if (isSms) {
            Brush.verticalGradient(listOf(IMessageGreen, IMessageGreen))
        } else {
            Brush.verticalGradient(listOf(IMessageBlueLightTop, IMessageBlue))
        }
    } else {
        val gray = MaterialTheme.colorScheme.secondary
        Brush.verticalGradient(listOf(gray, gray))
    }
    var showMenu by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (isMe) Alignment.End else Alignment.Start,
    ) {
        if (showGroupName) {
            Text(
                text = message.senderName,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 42.dp, bottom = 2.dp),
            )
        }

        Row(
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = if (isMe) Arrangement.End else Arrangement.Start,
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (showGroupAvatar) {
                if (isLastInGroup) {
                    InitialsAvatar(
                        name = message.senderName,
                        seed = message.senderHandle ?: message.senderName,
                        size = 26.dp,
                    )
                } else {
                    Spacer(Modifier.width(26.dp))
                }
                Spacer(Modifier.width(6.dp))
            }

            Box {
                Column(
                    horizontalAlignment = if (isMe) Alignment.End else Alignment.Start,
                    modifier = Modifier
                        .padding(top = if (message.reactions.isNotEmpty()) 12.dp else 0.dp)
                        .combinedClickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onTap,
                            onLongClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                showMenu = true
                            },
                        ),
                ) {
                message.attachments.forEach { att ->
                    val attOuterStart = if (!isMe && !isLastInGroup) 6.dp else 0.dp
                    val attOuterEnd = if (isMe && !isLastInGroup) 6.dp else 0.dp
                    if (att.isImage) {
                        val url = api.attachmentUrl(config, att)
                        AsyncImage(
                            model = url,
                            contentDescription = att.filename,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .padding(start = attOuterStart, end = attOuterEnd)
                                .widthIn(max = 250.dp)
                                .height(220.dp)
                                .clip(RoundedCornerShape(CobaltTokens.BubbleRadius))
                                .clickable { onOpenImage(url) },
                        )
                        if (message.text.isNotBlank()) Spacer(Modifier.height(4.dp))
                    } else {
                        val context = LocalContext.current
                        val attScope = rememberCoroutineScope()
                        var opening by remember(att.id) { mutableStateOf(false) }
                        var openError by remember(att.id) { mutableStateOf<String?>(null) }
                        Row(
                            modifier = Modifier
                                .padding(start = attOuterStart, end = attOuterEnd)
                                .clip(bubbleShape)
                                .background(bubbleBrush)
                                .clickable(enabled = !opening) {
                                    openError = null
                                    opening = true
                                    attScope.launch {
                                        val downloadResult = withContext(Dispatchers.IO) {
                                            runCatching {
                                                val safeName = att.filename
                                                    .replace(Regex("[^A-Za-z0-9._-]"), "_")
                                                    .ifBlank { "attachment" }
                                                val dir = File(context.cacheDir, "attachments").apply { mkdirs() }
                                                val target = File(dir, "${att.id}-$safeName")
                                                if (!target.exists() || target.length() == 0L) {
                                                    val tmp = File(dir, "${att.id}-$safeName.tmp")
                                                    val req = Request.Builder()
                                                        .url(api.attachmentUrl(config, att))
                                                        .get()
                                                        .build()
                                                    api.client.newCall(req).execute().use { res ->
                                                        if (!res.isSuccessful) {
                                                            error("Download failed (HTTP ${res.code})")
                                                        }
                                                        val body = res.body ?: error("Empty response")
                                                        body.byteStream().use { input ->
                                                            tmp.outputStream().use { output ->
                                                                input.copyTo(output)
                                                            }
                                                        }
                                                    }
                                                    if (!tmp.renameTo(target)) {
                                                        tmp.copyTo(target, overwrite = true)
                                                        tmp.delete()
                                                    }
                                                }
                                                target
                                            }
                                        }
                                        opening = false
                                        downloadResult
                                            .onSuccess { file ->
                                                val uri = FileProvider.getUriForFile(
                                                    context,
                                                    "${context.packageName}.fileprovider",
                                                    file,
                                                )
                                                val mime = att.mimeType.ifBlank { "*/*" }
                                                val intent = Intent(Intent.ACTION_VIEW).apply {
                                                    setDataAndType(uri, mime)
                                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                }
                                                try {
                                                    context.startActivity(intent)
                                                } catch (_: ActivityNotFoundException) {
                                                    openError = "No app can open this file"
                                                } catch (_: Exception) {
                                                    openError = "Could not open file"
                                                }
                                            }
                                            .onFailure {
                                                openError = it.message ?: "Download failed"
                                            }
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (opening) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = textColor,
                                )
                            } else {
                                Icon(
                                    Icons.Default.AttachFile,
                                    contentDescription = null,
                                    tint = textColor,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (opening) "Opening..." else att.filename,
                                color = textColor,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        openError?.let { err ->
                            Text(
                                text = err,
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(
                                    start = attOuterStart + 4.dp,
                                    end = attOuterEnd + 4.dp,
                                    top = 2.dp,
                                ),
                            )
                        }
                        if (message.text.isNotBlank()) Spacer(Modifier.height(4.dp))
                    }
                }

                if (faceTimeUrl != null) {
                    val cardOuterStart = if (!isMe && !isLastInGroup) 6.dp else 0.dp
                    val cardOuterEnd = if (isMe && !isLastInGroup) 6.dp else 0.dp
                    val timeLabel = formatBubbleTime(message.date)
                    val cardSubtitle = if (isGroup && !isMe) {
                        "${message.senderName} · $timeLabel"
                    } else {
                        timeLabel
                    }
                    if (isLatestFaceTimeLink) {
                        FaceTimeLinkCard(
                            subtitle = cardSubtitle,
                            modifier = Modifier.padding(start = cardOuterStart, end = cardOuterEnd),
                            onJoin = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onOpenFaceTime(faceTimeUrl)
                            },
                        )
                    } else {
                        PastFaceTimeLinkChip(
                            timeLabel = timeLabel,
                            modifier = Modifier.padding(start = cardOuterStart, end = cardOuterEnd),
                            onOpen = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onOpenFaceTime(faceTimeUrl)
                            },
                        )
                    }
                    if (displayText.isNotBlank()) Spacer(Modifier.height(4.dp))
                }

                if (displayText.isNotBlank()) {
                    val gutter = 6.dp
                    val tailPadStart = if (!isMe && isLastInGroup) gutter + 13.dp else 13.dp
                    val tailPadEnd = if (isMe && isLastInGroup) gutter + 13.dp else 13.dp
                    val outerPadStart = if (!isMe && !isLastInGroup) gutter else 0.dp
                    val outerPadEnd = if (isMe && !isLastInGroup) gutter else 0.dp
                    Box(
                        modifier = Modifier
                            .padding(start = outerPadStart, end = outerPadEnd)
                            .widthIn(max = 290.dp)
                            .clip(bubbleShape)
                            .background(bubbleBrush)
                            .padding(
                                start = tailPadStart,
                                end = tailPadEnd,
                                top = 8.dp,
                                bottom = 8.dp,
                            ),
                    ) {
                        val mayHaveUrl = remember(displayText) {
                            displayText.contains(".") || displayText.contains("://")
                        }
                        if (!mayHaveUrl) {
                            Text(
                                text = displayText,
                                style = MaterialTheme.typography.bodyMedium.copy(color = textColor),
                            )
                        } else {
                            val uriHandler = LocalUriHandler.current
                            val annotated = remember(displayText, textColor) {
                                buildAnnotatedString {
                                    append(displayText)
                                    val matcher = Patterns.WEB_URL.matcher(displayText)
                                    while (matcher.find()) {
                                        val start = matcher.start()
                                        val end = matcher.end()
                                        val raw = displayText.substring(start, end)
                                        val url = if (raw.startsWith("http://") || raw.startsWith("https://")) raw else "https://$raw"
                                        addStyle(
                                            SpanStyle(
                                                color = textColor,
                                                textDecoration = TextDecoration.Underline,
                                            ),
                                            start,
                                            end,
                                        )
                                        addStringAnnotation(tag = "URL", annotation = url, start = start, end = end)
                                    }
                                }
                            }
                            @Suppress("DEPRECATION")
                            ClickableText(
                                text = annotated,
                                style = MaterialTheme.typography.bodyMedium.copy(color = textColor),
                                onClick = { offset ->
                                    val hit = annotated.getStringAnnotations(tag = "URL", start = offset, end = offset).firstOrNull()
                                    if (hit != null) {
                                        if (isFaceTimeJoinUrl(hit.item)) {
                                            onOpenFaceTime(hit.item)
                                        } else {
                                            runCatching { uriHandler.openUri(hit.item) }
                                        }
                                    } else {
                                        onTap()
                                    }
                                },
                            )
                        }
                    }
                }
                }

                // Incoming iMessage-style reaction badges pinned to bubble corner
                if (message.reactions.isNotEmpty()) {
                    ReactionBadgeRow(
                        reactions = message.reactions,
                        modifier = Modifier
                            .align(if (isMe) Alignment.TopStart else Alignment.TopEnd)
                            .offset(
                                x = if (isMe) (-6).dp else 6.dp,
                                y = 0.dp,
                            ),
                    )
                }

                // Long-press menu (incoming reaction details + FaceTime browser fallback + Copy)
                DropdownMenu(
                    expanded = showMenu,
                    onDismissRequest = { showMenu = false },
                ) {
                    if (message.reactions.isNotEmpty()) {
                        message.reactions.forEach { r ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        "${r.senderName}: ${r.type.replaceFirstChar { it.uppercase() }}",
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                },
                                leadingIcon = {
                                    ReactionGlyph(
                                        kind = r.type,
                                        tint = if (r.type == "love") Color(0xFFFF2D55) else MaterialTheme.colorScheme.primary,
                                        size = 16.dp,
                                    )
                                },
                                onClick = { showMenu = false },
                            )
                        }
                        if (message.text.isNotBlank()) HorizontalDivider()
                    }
                    if (faceTimeUrl != null) {
                        val bubbleCtx = LocalContext.current
                        DropdownMenuItem(
                            text = { Text("Open in Chrome") },
                            leadingIcon = {
                                Icon(
                                    Icons.AutoMirrored.Filled.OpenInNew,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                            },
                            onClick = {
                                showMenu = false
                                runCatching {
                                    bubbleCtx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(faceTimeUrl)))
                                }
                            },
                        )
                    }
                    if (message.text.isNotBlank()) {
                        DropdownMenuItem(
                            text = { Text(if (faceTimeUrl != null) "Copy Link" else "Copy") },
                            leadingIcon = {
                                Icon(
                                    Icons.Default.ContentCopy,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                            },
                            onClick = {
                                showMenu = false
                                onCopy()
                            },
                        )
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = showTimeDetail,
            enter = expandVertically(tween(150)) + fadeIn(tween(150)),
            exit = shrinkVertically(tween(120)) + fadeOut(tween(100)),
        ) {
            Text(
                text = formatBubbleTime(message.date),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(
                    start = if (showGroupAvatar) 42.dp else 8.dp,
                    end = 8.dp,
                    top = 2.dp,
                ),
            )
        }

        if (statusLabel != null) {
            val isFailed = message.sendState == "failed" || message.error != 0
            Text(
                text = statusLabel,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                color = if (isFailed) Color(0xFFFF453A)
                else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .padding(end = 8.dp, top = 2.dp)
                    .then(
                        if (isFailed && message.text.isNotBlank()) {
                            Modifier.clickable(onClick = onTap)
                        } else Modifier
                    ),
            )
        }
    }
}

private fun iMessageBubbleShape(
    isMe: Boolean,
    isFirst: Boolean,
    isLast: Boolean,
): Shape {
    if (!isLast) {
        val big = 18.dp
        val inner = 6.dp
        return if (isMe) {
            RoundedCornerShape(
                topStart = big,
                bottomStart = big,
                topEnd = if (isFirst) big else inner,
                bottomEnd = inner,
            )
        } else {
            RoundedCornerShape(
                topStart = if (isFirst) big else inner,
                bottomStart = inner,
                topEnd = big,
                bottomEnd = big,
            )
        }
    }
    return IMessageTailShape(isMe = isMe, isFirst = isFirst)
}

private class IMessageTailShape(
    private val isMe: Boolean,
    private val isFirst: Boolean,
) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val w = size.width
        val h = size.height
        val tail = with(density) { 6.dp.toPx() }
        val rBig = minOf(
            with(density) { CobaltTokens.BubbleRadius.toPx() },
            h / 2f,
            ((w - tail) / 2f).coerceAtLeast(0f),
        )
        val rTopInner = minOf(
            with(density) { (if (isFirst) CobaltTokens.BubbleRadius else CobaltTokens.BubbleInnerRadius).toPx() },
            h / 2f,
            ((w - tail) / 2f).coerceAtLeast(0f),
        )

        val path = Path().apply {
            if (isMe) {
                val r = w - tail
                // Start top-left rounded corner
                moveTo(rBig, 0f)
                // Top edge -> top-right corner
                lineTo(r - rTopInner, 0f)
                quadraticTo(r, 0f, r, rTopInner)
                // Right edge down into smooth iMessage tail
                lineTo(r, (h - tail * 2.1f).coerceAtLeast(rTopInner))
                cubicTo(r, h - tail * 0.45f, w - tail * 0.25f, h - 0.5f, w, h)
                cubicTo(r - tail * 0.1f, h, r - tail * 1.15f, h - tail * 0.4f, r - tail * 1.6f, h - tail * 0.7f)
                cubicTo(r - tail * 2.2f, h, r - tail * 2.8f, h, r - rBig.coerceAtLeast(tail * 2.8f), h)
                // Bottom edge -> bottom-left corner
                lineTo(rBig, h)
                quadraticTo(0f, h, 0f, h - rBig)
                // Left edge -> back to top-left
                lineTo(0f, rBig)
                quadraticTo(0f, 0f, rBig, 0f)
                close()
            } else {
                val l = tail
                moveTo(l + rTopInner, 0f)
                lineTo(w - rBig, 0f)
                quadraticTo(w, 0f, w, rBig)
                lineTo(w, h - rBig)
                quadraticTo(w, h, w - rBig, h)
                lineTo(l + rBig.coerceAtLeast(tail * 2.8f), h)
                cubicTo(l + tail * 2.8f, h, l + tail * 2.2f, h, l + tail * 1.6f, h - tail * 0.7f)
                cubicTo(l + tail * 1.15f, h - tail * 0.4f, l + tail * 0.1f, h, 0f, h)
                cubicTo(tail * 0.25f, h - 0.5f, l, h - tail * 0.45f, l, (h - tail * 2.1f).coerceAtLeast(rTopInner))
                lineTo(l, rTopInner)
                quadraticTo(l, 0f, l + rTopInner, 0f)
                close()
            }
        }
        return Outline.Generic(path)
    }
}

private val threadTimeFmt = ThreadLocal.withInitial { SimpleDateFormat("h:mm a", Locale.getDefault()) }
private val threadDayFmt = ThreadLocal.withInitial { SimpleDateFormat("EEE, MMM d", Locale.getDefault()) }
private val threadYearFmt = ThreadLocal.withInitial { SimpleDateFormat("MMM d, yyyy", Locale.getDefault()) }

private fun formatBubbleTime(epochMs: Long): String {
    if (epochMs <= 0L) return ""
    return threadTimeFmt.get()?.format(Date(epochMs)).orEmpty()
}

@Composable
private fun ReactionBadgeRow(
    reactions: List<ReactionItem>,
    modifier: Modifier = Modifier,
) {
    val grouped = remember(reactions) {
        reactions.groupBy { it.type }.entries.toList()
    }
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        grouped.forEach { (kind, list) ->
            val bg = if (kind == "love") Color(0xFFFF2D55) else MaterialTheme.colorScheme.primary
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.background)
                    .padding(1.5.dp)
                    .clip(CircleShape)
                    .background(bg)
                    .padding(horizontal = if (list.size > 1) 6.dp else 5.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                ReactionGlyph(kind = kind, tint = Color.White, size = 12.dp)
                if (list.size > 1) {
                    Text(
                        text = list.size.toString(),
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}

@Composable
private fun FaceTimeLinkCard(
    subtitle: String,
    modifier: Modifier = Modifier,
    onJoin: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(CobaltTokens.BubbleRadius),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = modifier
            .width(248.dp)
            .border(
                width = CobaltTokens.DividerThickness,
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f),
                shape = RoundedCornerShape(CobaltTokens.BubbleRadius),
            )
            .clip(RoundedCornerShape(CobaltTokens.BubbleRadius))
            .clickable(onClick = onJoin),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(IMessageGreen),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Default.Videocam,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "FaceTime",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Button(
                onClick = onJoin,
                colors = ButtonDefaults.buttonColors(
                    containerColor = IMessageGreen,
                    contentColor = Color.White,
                ),
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(vertical = 8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(38.dp),
            ) {
                Text(
                    text = "Join",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun PastFaceTimeLinkChip(
    timeLabel: String,
    modifier: Modifier = Modifier,
    onOpen: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
        modifier = modifier
            .border(
                width = CobaltTokens.DividerThickness,
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
                shape = RoundedCornerShape(14.dp),
            )
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onOpen),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
        ) {
            Icon(
                imageVector = Icons.Default.Videocam,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = "FaceTime Link",
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (timeLabel.isNotBlank()) {
                Text(
                    text = timeLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                )
            }
        }
    }
}

@Composable
private fun ReactionGlyph(
    kind: String,
    tint: Color,
    size: androidx.compose.ui.unit.Dp,
) {
    when (kind) {
        "love" -> Icon(Icons.Default.Favorite, contentDescription = "Love", tint = tint, modifier = Modifier.size(size))
        "like" -> Icon(Icons.Default.ThumbUp, contentDescription = "Like", tint = tint, modifier = Modifier.size(size))
        "dislike" -> Icon(Icons.Default.ThumbDown, contentDescription = "Dislike", tint = tint, modifier = Modifier.size(size))
        "laugh" -> Text("HA", color = tint, fontSize = (size.value * 0.72f).sp, fontWeight = FontWeight.ExtraBold)
        "emphasize" -> Text("!!", color = tint, fontSize = (size.value * 0.85f).sp, fontWeight = FontWeight.ExtraBold)
        "question" -> Text("?", color = tint, fontSize = (size.value * 0.9f).sp, fontWeight = FontWeight.ExtraBold)
        else -> Text("*", color = tint, fontSize = (size.value * 0.85f).sp, fontWeight = FontWeight.Bold)
    }
}

private fun formatThreadHeader(epochMs: Long): String {
    if (epochMs <= 0L) return ""
    val now = Calendar.getInstance()
    val then = Calendar.getInstance().apply { timeInMillis = epochMs }
    val timeStr = threadTimeFmt.get()?.format(Date(epochMs)).orEmpty()
    return when {
        now.get(Calendar.YEAR) == then.get(Calendar.YEAR) &&
            now.get(Calendar.DAY_OF_YEAR) == then.get(Calendar.DAY_OF_YEAR) -> "Today $timeStr"
        now.get(Calendar.YEAR) == then.get(Calendar.YEAR) &&
            now.get(Calendar.DAY_OF_YEAR) - then.get(Calendar.DAY_OF_YEAR) == 1 -> "Yesterday $timeStr"
        now.get(Calendar.YEAR) == then.get(Calendar.YEAR) ->
            "${threadDayFmt.get()?.format(Date(epochMs)).orEmpty()} at $timeStr"
        else ->
            "${threadYearFmt.get()?.format(Date(epochMs)).orEmpty()} at $timeStr"
    }
}
