package com.imessagepx.app.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Shared layout, radius, sizing, and surface tokens for Cobalt Android.
 * Matches Apple iOS Messages / Contacts proportions.
 */
object CobaltTokens {
    // Corner radii
    val SheetTopRadius = 18.dp
    val CardRadius = 12.dp
    val ComposerRadius = 21.dp
    val BubbleRadius = 18.dp
    val BubbleInnerRadius = 6.dp
    val SearchRadius = 12.dp

    // Spacing & margins
    val ScreenHorizontalPadding = 16.dp
    val SheetHeaderHorizontalPadding = 18.dp
    val SheetHeaderVerticalPadding = 14.dp
    val DividerThickness = 0.5.dp

    // Composer sizing (comfortable iOS Messages proportions)
    val ComposerMinHeight = 42.dp
    val ComposerStartPadding = 16.dp
    val ComposerEndPadding = 6.dp
    val ComposerVerticalPadding = 9.dp
    val ComposerSendSize = 30.dp
    val ComposerPlusSize = 42.dp
    val ComposerTextSize = 16.sp
    val ComposerLineHeight = 22.sp

    // Input row sizing (First/Last name, To:)
    val InputRowVerticalPadding = 14.dp
    val InputTextSize = 16.sp

    // Authentic iOS sheet & grouped card colors
    val SheetBgDark = Color(0xFF1C1C1E)
    val SheetBgLight = Color(0xFFF2F2F7)
    val GroupBgDark = Color(0xFF2C2C2E)
    val GroupBgLight = Color(0xFFFFFFFF)
    val DividerDark = Color(0xFF38383A)
    val DividerLight = Color(0xFFD1D1D6)
}
