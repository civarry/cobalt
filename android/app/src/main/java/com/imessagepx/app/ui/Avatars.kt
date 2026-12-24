package com.imessagepx.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.imessagepx.app.data.ChatSummary
import com.imessagepx.app.data.Participant

private val avatarGradients = listOf(
    listOf(Color(0xFF5AC8FA), Color(0xFF007AFF)),
    listOf(Color(0xFFA5A6F6), Color(0xFF5856D6)),
    listOf(Color(0xFF66E085), Color(0xFF34C759)),
    listOf(Color(0xFFFFC15E), Color(0xFFFF9500)),
    listOf(Color(0xFFFF7A96), Color(0xFFFF2D55)),
    listOf(Color(0xFFDA8FFF), Color(0xFFAF52DE)),
    listOf(Color(0xFF8E9AAF), Color(0xFF636366)),
)

fun initialsFor(name: String): String {
    val parts = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (parts.isEmpty()) return "?"
    val first = parts[0].firstOrNull()?.uppercaseChar()?.toString() ?: "?"
    if (parts.size == 1) return first
    val second = parts[1].firstOrNull()?.uppercaseChar()?.toString().orEmpty()
    return first + second
}

fun avatarGradientFor(seed: String): Brush {
    val hash = seed.hashCode()
    val idx = ((hash % avatarGradients.size) + avatarGradients.size) % avatarGradients.size
    return Brush.verticalGradient(avatarGradients[idx])
}

@Composable
fun InitialsAvatar(
    name: String,
    seed: String,
    size: Dp,
    fontSize: TextUnit = (size.value * 0.38f).sp,
    ringColor: Color? = null,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .then(
                if (ringColor != null) Modifier.border(2.dp, ringColor, CircleShape)
                else Modifier
            )
            .background(avatarGradientFor(seed)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = initialsFor(name),
            color = Color.White,
            fontSize = fontSize,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
fun ChatAvatar(
    chat: ChatSummary,
    size: Dp,
    ringColor: Color = MaterialTheme.colorScheme.background,
    modifier: Modifier = Modifier,
) {
    if (!chat.isGroup || chat.participants.size <= 1) {
        InitialsAvatar(
            name = chat.displayName,
            seed = chat.identifier.ifBlank { chat.displayName },
            size = size,
            modifier = modifier,
        )
        return
    }

    val members = chat.participants.take(3)
    GroupAvatarStack(
        participants = members,
        size = size,
        ringColor = ringColor,
        modifier = modifier,
    )
}

@Composable
fun GroupAvatarStack(
    participants: List<Participant>,
    size: Dp,
    ringColor: Color,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier.size(size)) {
        when (participants.size) {
            2 -> {
                val sub = size * 0.64f
                InitialsAvatar(
                    name = participants[0].displayName,
                    seed = participants[0].handle,
                    size = sub,
                    fontSize = (sub.value * 0.38f).sp,
                    ringColor = ringColor,
                    modifier = Modifier.align(Alignment.TopStart),
                )
                InitialsAvatar(
                    name = participants[1].displayName,
                    seed = participants[1].handle,
                    size = sub,
                    fontSize = (sub.value * 0.38f).sp,
                    ringColor = ringColor,
                    modifier = Modifier.align(Alignment.BottomEnd),
                )
            }
            else -> {
                val sub = size * 0.56f
                InitialsAvatar(
                    name = participants[0].displayName,
                    seed = participants[0].handle,
                    size = sub,
                    fontSize = (sub.value * 0.36f).sp,
                    ringColor = ringColor,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .offset(y = 0.dp),
                )
                InitialsAvatar(
                    name = participants[1].displayName,
                    seed = participants[1].handle,
                    size = sub,
                    fontSize = (sub.value * 0.36f).sp,
                    ringColor = ringColor,
                    modifier = Modifier.align(Alignment.BottomStart),
                )
                InitialsAvatar(
                    name = participants[2].displayName,
                    seed = participants[2].handle,
                    size = sub,
                    fontSize = (sub.value * 0.36f).sp,
                    ringColor = ringColor,
                    modifier = Modifier.align(Alignment.BottomEnd),
                )
            }
        }
    }
}
