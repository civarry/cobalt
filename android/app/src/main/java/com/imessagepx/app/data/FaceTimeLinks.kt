package com.imessagepx.app.data

import android.net.Uri

data class SavedFaceTimeLink(
    val url: String,
    val senderName: String,
    val date: Long,
)

private val FACETIME_URL_REGEX = Regex(
    """(?<![\w./-])(?:https?://)?facetime\.apple\.com/join[^\s<>"]*""",
    RegexOption.IGNORE_CASE,
)

private val TRAILING_PUNCTUATION = charArrayOf('.', ',', ';', '!', '?', ')', ']', '}')

fun isFaceTimeJoinUrl(url: String): Boolean {
    val normalized = normalizeFaceTimeUrl(url) ?: return false
    val uri = runCatching { Uri.parse(normalized) }.getOrNull() ?: return false
    return uri.scheme.equals("https", ignoreCase = true) &&
        uri.host.equals("facetime.apple.com", ignoreCase = true) &&
        (uri.path?.startsWith("/join", ignoreCase = true) == true)
}

fun extractFaceTimeUrl(text: String): String? {
    val match = FACETIME_URL_REGEX.find(text) ?: return null
    val cleaned = match.value.trimEnd(*TRAILING_PUNCTUATION)
    return normalizeFaceTimeUrl(cleaned)?.takeIf { isFaceTimeJoinUrl(it) }
}

fun textWithoutFaceTimeUrl(text: String): String {
    return FACETIME_URL_REGEX.replace(text, "").trim()
}

private fun normalizeFaceTimeUrl(raw: String): String? {
    val trimmed = raw.trim()
    if (trimmed.isBlank()) return null
    return when {
        trimmed.startsWith("https://", ignoreCase = true) -> trimmed
        trimmed.startsWith("http://", ignoreCase = true) -> "https://" + trimmed.substring(7)
        trimmed.startsWith("facetime.apple.com/", ignoreCase = true) -> "https://$trimmed"
        else -> null
    }
}
