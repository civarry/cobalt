package com.imessagepx.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Email
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.imessagepx.app.data.BridgeApi
import com.imessagepx.app.data.BridgeConfig
import com.imessagepx.app.data.ChatSummary
import com.imessagepx.app.data.MessageItem
import com.imessagepx.app.ui.theme.CobaltTokens
import com.imessagepx.app.ui.theme.GroupedBgDark
import com.imessagepx.app.ui.theme.GroupedBgLight
import com.imessagepx.app.ui.theme.GroupedCardDark
import com.imessagepx.app.ui.theme.GroupedCardLight
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InfoSheet(
    chat: ChatSummary,
    messages: List<MessageItem>,
    config: BridgeConfig,
    api: BridgeApi,
    onBack: () -> Unit,
    onOpenImage: (String) -> Unit,
    onSaveAlias: suspend (handle: String, name: String) -> Result<Unit>,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val dark = isSystemInDarkTheme()
    val groupedBg = if (dark) GroupedBgDark else GroupedBgLight
    val cardBg = if (dark) GroupedCardDark else GroupedCardLight
    var copiedKey by remember { mutableStateOf<String?>(null) }
    var editingHandle by remember { mutableStateOf<Pair<String, String>?>(null) }
    var editingFirst by remember { mutableStateOf("") }
    var editingLast by remember { mutableStateOf("") }

    LaunchedEffect(copiedKey) {
        if (copiedKey != null) {
            delay(1600)
            copiedKey = null
        }
    }

    val sharedImages = remember(messages, config) {
        messages.flatMap { it.attachments }
            .filter { it.isImage }
            .reversed()
            .map { api.attachmentUrl(config, it) }
    }

    val primaryHandle = if (!chat.isGroup) {
        chat.participants.firstOrNull()?.handle ?: chat.identifier
    } else ""

    fun copyText(key: String, value: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("handle", value))
        copiedKey = key
    }

    Scaffold(
        containerColor = groupedBg,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = groupedBg),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                title = {
                    Text(
                        text = if (chat.isGroup) "Group Info" else "Contact Info",
                        fontWeight = FontWeight.SemiBold,
                    )
                },
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            // Hero avatar + title
            item {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    ChatAvatar(
                        chat = chat,
                        size = 86.dp,
                        ringColor = groupedBg,
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = chat.displayName,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = if (chat.isGroup) {
                            "${chat.participants.size} people"
                        } else {
                            primaryHandle
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )

                    if (!chat.isGroup && primaryHandle.isNotBlank()) {
                        Spacer(Modifier.height(16.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            if (primaryHandle.contains("@")) {
                                QuickActionPill(
                                    icon = Icons.Default.Email,
                                    label = "Email",
                                    cardBg = cardBg,
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$primaryHandle"))
                                        runCatching { context.startActivity(intent) }
                                    },
                                )
                            } else {
                                QuickActionPill(
                                    icon = Icons.Default.Call,
                                    label = "Call",
                                    cardBg = cardBg,
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$primaryHandle"))
                                        runCatching { context.startActivity(intent) }
                                    },
                                )
                            }
                            QuickActionPill(
                                icon = Icons.Default.Edit,
                                label = "Edit",
                                cardBg = cardBg,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    editingHandle = primaryHandle to chat.displayName
                                    val existing = if (chat.displayName == primaryHandle) "" else chat.displayName.trim()
                                    val parts = existing.split(Regex("\\s+"), limit = 2)
                                    editingFirst = parts.getOrNull(0).orEmpty()
                                    editingLast = parts.getOrNull(1).orEmpty()
                                },
                            )
                            QuickActionPill(
                                icon = if (copiedKey == "hero") Icons.Default.Check else Icons.Default.ContentCopy,
                                label = if (copiedKey == "hero") "Copied" else "Copy",
                                cardBg = cardBg,
                                modifier = Modifier.weight(1f),
                                onClick = { copyText("hero", primaryHandle) },
                            )
                        }
                    }
                }
            }

            // Group members (hidden on 1:1 chats since hero already shows name, handle, Edit, and Copy)
            if (chat.isGroup && chat.participants.isNotEmpty()) {
                item {
                    SectionLabel("Members (${chat.participants.size})")
                    Surface(
                        color = cardBg,
                        shape = RoundedCornerShape(CobaltTokens.CardRadius),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column {
                            chat.participants.forEachIndexed { idx, p ->
                                val isCopied = copiedKey == "p-${p.handle}"
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { copyText("p-${p.handle}", p.handle) }
                                        .padding(horizontal = 14.dp, vertical = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    InitialsAvatar(
                                        name = p.displayName,
                                        seed = p.handle,
                                        size = 40.dp,
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = p.displayName,
                                            style = MaterialTheme.typography.bodyLarge,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = p.handle,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Spacer(Modifier.width(4.dp))
                                    IconButton(
                                        onClick = {
                                            editingHandle = p.handle to p.displayName
                                            val existing = if (p.displayName == p.handle) "" else p.displayName.trim()
                                            val parts = existing.split(Regex("\\s+"), limit = 2)
                                            editingFirst = parts.getOrNull(0).orEmpty()
                                            editingLast = parts.getOrNull(1).orEmpty()
                                        },
                                        modifier = Modifier.size(32.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Edit,
                                            contentDescription = "Edit contact name",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                    AnimatedContent(
                                        targetState = isCopied,
                                        transitionSpec = {
                                            (fadeIn(tween(150)) + scaleIn(initialScale = 0.6f)) togetherWith
                                                (fadeOut(tween(110)) + scaleOut(targetScale = 0.6f))
                                        },
                                        label = "copyIcon",
                                    ) { done ->
                                        Icon(
                                            imageVector = if (done) Icons.Default.Check else Icons.Default.ContentCopy,
                                            contentDescription = "Copy handle",
                                            tint = if (done) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                                if (idx < chat.participants.lastIndex) {
                                    HorizontalDivider(
                                        modifier = Modifier.padding(start = 66.dp),
                                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Shared photos grid
            if (sharedImages.isNotEmpty()) {
                item {
                    SectionLabel("Photos (${sharedImages.size})")
                    Surface(
                        color = cardBg,
                        shape = RoundedCornerShape(CobaltTokens.CardRadius),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            sharedImages.chunked(3).forEach { rowUrls ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    rowUrls.forEach { url ->
                                        AsyncImage(
                                            model = url,
                                            contentDescription = "Shared photo",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .weight(1f)
                                                .aspectRatio(1f)
                                                .clip(RoundedCornerShape(10.dp))
                                                .clickable { onOpenImage(url) },
                                        )
                                    }
                                    repeat(3 - rowUrls.size) {
                                        Spacer(modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Conversation details
            item {
                SectionLabel("Details")
                Surface(
                    color = cardBg,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column {
                        DetailRow("Service", chat.service)
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 14.dp),
                            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f),
                        )
                        DetailRow("Messages loaded", messages.size.toString())
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    editingHandle?.let { (targetHandle, _) ->
        val sheetBg = if (dark) CobaltTokens.SheetBgDark else CobaltTokens.SheetBgLight
        val groupBg = if (dark) CobaltTokens.GroupBgDark else CobaltTokens.GroupBgLight
        val divColor = if (dark) CobaltTokens.DividerDark else CobaltTokens.DividerLight
        val fullPreview = listOf(editingFirst.trim(), editingLast.trim()).filter { it.isNotEmpty() }.joinToString(" ")
        val handleLabel = if (targetHandle.contains("@")) "email" else "mobile"

        BackHandler { editingHandle = null }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.52f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { editingHandle = null },
                ),
        ) {
            Surface(
                color = sheetBg,
                shape = RoundedCornerShape(topStart = CobaltTokens.SheetTopRadius, topEnd = CobaltTokens.SheetTopRadius),
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .padding(top = 18.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    ),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .navigationBarsPadding()
                        .imePadding(),
                ) {
                    // Authentic iOS Cancel | Edit Contact | Done bar
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 14.dp),
                    ) {
                        Text(
                            text = "Cancel",
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier
                                .align(Alignment.CenterStart)
                                .clickable { editingHandle = null }
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                        )
                        Text(
                            text = "Edit Contact",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.align(Alignment.Center),
                        )
                        Text(
                            text = "Done",
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .clickable {
                                    scope.launch {
                                        onSaveAlias(targetHandle, fullPreview)
                                    }
                                    editingHandle = null
                                }
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                        )
                    }

                    // Scrollable body keeps First / Last name comfortably clear above the keyboard
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Spacer(Modifier.height(6.dp))
                        InitialsAvatar(
                            name = fullPreview.ifBlank { targetHandle },
                            seed = targetHandle,
                            size = 82.dp,
                        )
                        Spacer(Modifier.height(20.dp))

                        // Inset grouped First name / Last name card
                        Surface(
                            color = groupBg,
                            shape = RoundedCornerShape(CobaltTokens.CardRadius),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 13.dp),
                                ) {
                                    if (editingFirst.isEmpty()) {
                                        Text(
                                            text = "First name",
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                        )
                                    }
                                    BasicTextField(
                                        value = editingFirst,
                                        onValueChange = { editingFirst = it },
                                        singleLine = true,
                                        textStyle = MaterialTheme.typography.bodyLarge.copy(
                                            color = MaterialTheme.colorScheme.onBackground,
                                        ),
                                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                                HorizontalDivider(
                                    modifier = Modifier.padding(start = 16.dp),
                                    thickness = 0.5.dp,
                                    color = divColor.copy(alpha = 0.7f),
                                )
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 13.dp),
                                ) {
                                    if (editingLast.isEmpty()) {
                                        Text(
                                            text = "Last name",
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                        )
                                    }
                                    BasicTextField(
                                        value = editingLast,
                                        onValueChange = { editingLast = it },
                                        singleLine = true,
                                        textStyle = MaterialTheme.typography.bodyLarge.copy(
                                            color = MaterialTheme.colorScheme.onBackground,
                                        ),
                                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(18.dp))

                        // Read-only mobile / email row
                        Surface(
                            color = groupBg,
                            shape = RoundedCornerShape(CobaltTokens.CardRadius),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 13.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = handleLabel,
                                    color = MaterialTheme.colorScheme.primary,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.width(68.dp),
                                )
                                Text(
                                    text = targetHandle,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }

                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "Updates Apple Contacts on your Mac.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp),
                        )
                        Spacer(Modifier.height(24.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 12.dp, bottom = 6.dp),
    )
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.width(12.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun QuickActionPill(
    icon: ImageVector,
    label: String,
    cardBg: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Surface(
        color = cardBg,
        shape = RoundedCornerShape(CobaltTokens.CardRadius),
        modifier = modifier
            .clip(RoundedCornerShape(CobaltTokens.CardRadius))
            .clickable(onClick = onClick),
    ) {
        Column(
            modifier = Modifier.padding(vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}
