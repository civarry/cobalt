package com.imessagepx.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.imessagepx.app.data.ContactEntry
import com.imessagepx.app.ui.theme.CobaltTokens
import kotlinx.coroutines.launch

@Composable
fun NewChatSheet(
    contacts: List<ContactEntry>,
    onDismiss: () -> Unit,
    onSaveAlias: suspend (handle: String, name: String) -> Result<Unit>,
    onSend: suspend (handle: String, text: String) -> Result<Unit>,
) {
    val scope = rememberCoroutineScope()
    val dark = isSystemInDarkTheme()
    val sheetBg = if (dark) CobaltTokens.SheetBgDark else CobaltTokens.SheetBgLight
    val rowBg = if (dark) CobaltTokens.GroupBgDark else CobaltTokens.GroupBgLight
    val dividerColor = if (dark) CobaltTokens.DividerDark else CobaltTokens.DividerLight

    var handle by remember { mutableStateOf("") }
    var contactName by remember { mutableStateOf("") }
    var text by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    val matches = remember(contacts, handle) {
        val needle = handle.trim().lowercase()
        if (needle.isEmpty()) contacts
        else contacts.filter {
            it.displayName.lowercase().contains(needle) ||
                it.handle.lowercase().contains(needle)
        }
    }

    val isKnownContact = remember(contacts, handle) {
        val trimmed = handle.trim().lowercase()
        contacts.any { it.handle.lowercase() == trimmed }
    }

    BackHandler(onBack = onDismiss)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.5f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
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
                // iOS navigation header
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                ) {
                    Text(
                        text = "New Message",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.align(Alignment.Center),
                    )
                    Text(
                        text = "Cancel",
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .clickable(onClick = onDismiss)
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                    )
                }

                HorizontalDivider(
                    thickness = CobaltTokens.DividerThickness,
                    color = dividerColor.copy(alpha = 0.6f),
                )

                // iOS "To:" bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(rowBg)
                        .padding(
                            horizontal = CobaltTokens.SheetHeaderHorizontalPadding,
                            vertical = CobaltTokens.InputRowVerticalPadding,
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "To:",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = CobaltTokens.InputTextSize,
                        modifier = Modifier.width(56.dp),
                    )
                    Box(modifier = Modifier.weight(1f)) {
                        if (handle.isEmpty()) {
                            Text(
                                text = "Name, email, or phone",
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                fontSize = CobaltTokens.InputTextSize,
                            )
                        }
                        BasicTextField(
                            value = handle,
                            onValueChange = {
                                handle = it
                                error = null
                            },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyLarge.copy(
                                fontSize = CobaltTokens.InputTextSize,
                                color = MaterialTheme.colorScheme.onBackground,
                            ),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (handle.isNotEmpty()) {
                        IconButton(
                            onClick = {
                                handle = ""
                                contactName = ""
                            },
                            modifier = Modifier.size(24.dp),
                        ) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = "Clear",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }

                HorizontalDivider(color = dividerColor.copy(alpha = 0.6f))

                // Optional save-name row for new unknown handles
                AnimatedVisibility(
                    visible = handle.isNotBlank() && !isKnownContact &&
                        (handle.contains("@") || handle.count { it.isDigit() } >= 7),
                    enter = fadeIn(),
                    exit = fadeOut(),
                ) {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(rowBg)
                                .padding(
                                    horizontal = CobaltTokens.SheetHeaderHorizontalPadding,
                                    vertical = CobaltTokens.InputRowVerticalPadding,
                                ),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Name:",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = CobaltTokens.InputTextSize,
                                modifier = Modifier.width(56.dp),
                            )
                            Box(modifier = Modifier.weight(1f)) {
                                if (contactName.isEmpty()) {
                                    Text(
                                        text = "Save to Apple Contacts",
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                        fontSize = CobaltTokens.InputTextSize,
                                    )
                                }
                                BasicTextField(
                                    value = contactName,
                                    onValueChange = { contactName = it },
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                                        fontSize = CobaltTokens.InputTextSize,
                                        color = MaterialTheme.colorScheme.onBackground,
                                    ),
                                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                        HorizontalDivider(
                            thickness = CobaltTokens.DividerThickness,
                            color = dividerColor.copy(alpha = 0.6f),
                        )
                    }
                }

                // Contact suggestions list fills space between To: and composer
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .background(sheetBg),
                ) {
                    items(matches, key = { it.handle }) { entry ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    handle = entry.handle
                                    contactName = ""
                                }
                                .padding(horizontal = 18.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            InitialsAvatar(
                                name = entry.displayName,
                                seed = entry.handle,
                                size = 38.dp,
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = entry.displayName,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onBackground,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = entry.handle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        HorizontalDivider(
                            modifier = Modifier.padding(start = 68.dp),
                            color = dividerColor.copy(alpha = 0.45f),
                        )
                    }
                }

                error?.let {
                    Text(
                        text = it,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp),
                    )
                }

                HorizontalDivider(color = dividerColor.copy(alpha = 0.5f))

                // Bottom composer pill (uses shared CobaltTokens proportions)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(sheetBg)
                        .padding(horizontal = CobaltTokens.ScreenHorizontalPadding, vertical = 10.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = CobaltTokens.ComposerMinHeight)
                            .clip(RoundedCornerShape(CobaltTokens.ComposerRadius))
                            .border(
                                width = 1.dp,
                                color = dividerColor,
                                shape = RoundedCornerShape(CobaltTokens.ComposerRadius),
                            )
                            .background(if (dark) Color(0xFF000000) else Color.White)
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
                                if (text.isEmpty()) {
                                    Text(
                                        text = "Message",
                                        fontSize = CobaltTokens.ComposerTextSize,
                                        lineHeight = CobaltTokens.ComposerLineHeight,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                BasicTextField(
                                    value = text,
                                    onValueChange = {
                                        text = it
                                        error = null
                                    },
                                    maxLines = 4,
                                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                                        fontSize = CobaltTokens.ComposerTextSize,
                                        lineHeight = CobaltTokens.ComposerLineHeight,
                                        color = MaterialTheme.colorScheme.onBackground,
                                    ),
                                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            val canSend = !sending && handle.isNotBlank() && text.isNotBlank()
                            Box(
                                modifier = Modifier
                                    .padding(start = 6.dp)
                                    .size(CobaltTokens.ComposerSendSize)
                                    .clip(CircleShape)
                                    .background(
                                        if (canSend) MaterialTheme.colorScheme.primary
                                        else dividerColor.copy(alpha = 0.5f)
                                    )
                                    .clickable(enabled = canSend) {
                                        sending = true
                                        error = null
                                        scope.launch {
                                            val h = handle.trim()
                                            val n = contactName.trim()
                                            if (n.isNotEmpty()) {
                                                onSaveAlias(h, n)
                                            }
                                            onSend(h, text.trim())
                                                .onSuccess { onDismiss() }
                                                .onFailure { error = it.message ?: "Failed to send" }
                                            sending = false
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
