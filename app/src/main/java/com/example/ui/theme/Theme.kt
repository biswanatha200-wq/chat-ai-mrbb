package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Immutable
data class ChatPalette(
    val outgoingBubble: Color,
    val onOutgoingBubble: Color,
    val incomingBubble: Color,
    val onIncomingBubble: Color,
    val readReceiptBlue: Color,
    val chatCanvas: Color,
    val unreadBadge: Color,
    val e2eeBannerBg: Color,
    val e2eeBannerText: Color,
    val elevatedCard: Color,
    val hairlineBorder: Color,
    val heroStart: Color,
    val heroEnd: Color,
    val isDark: Boolean
)

private val LightChatPalette = ChatPalette(
    outgoingBubble = OutgoingBubbleLight,
    onOutgoingBubble = OnOutgoingBubbleLight,
    incomingBubble = IncomingBubbleLight,
    onIncomingBubble = OnSurfaceLight,
    readReceiptBlue = ReadReceiptBlueLight,
    chatCanvas = SurfaceVariantLight,
    unreadBadge = MintAccentLight,
    e2eeBannerBg = Color(0xFFFFF6CC),
    e2eeBannerText = Color(0xFF544300),
    elevatedCard = SurfaceElevatedLight,
    hairlineBorder = Color(0xFFE2E8EC),
    heroStart = EmeraldLight,
    heroEnd = Color(0xFF029E7F),
    isDark = false
)

private val DarkChatPalette = ChatPalette(
    outgoingBubble = OutgoingBubbleDark,
    onOutgoingBubble = OnOutgoingBubbleDark,
    incomingBubble = IncomingBubbleDark,
    onIncomingBubble = OnSurfaceDark,
    readReceiptBlue = ReadReceiptBlueDark,
    chatCanvas = BackgroundDark,
    unreadBadge = EmeraldDark,
    e2eeBannerBg = Color(0xFF162229),
    e2eeBannerText = Color(0xFFFFD279),
    elevatedCard = SurfaceElevatedDark,
    hairlineBorder = Color(0xFF24333D),
    heroStart = EmeraldDeep,
    heroEnd = EmeraldDark,
    isDark = true
)

val LocalChatPalette = staticCompositionLocalOf { LightChatPalette }

private val PersonaChatShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

private val LightColorScheme = lightColorScheme(
    primary = EmeraldLight,
    onPrimary = OnEmeraldLight,
    primaryContainer = OutgoingBubbleLight,
    onPrimaryContainer = OnOutgoingBubbleLight,
    secondary = ReadReceiptBlueLight,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFDCEFF8),
    onSecondaryContainer = Color(0xFF00344C),
    tertiary = MintAccentLight,
    background = BackgroundLight,
    onBackground = OnSurfaceLight,
    surface = SurfaceLight,
    onSurface = OnSurfaceLight,
    surfaceVariant = SurfaceVariantLight,
    onSurfaceVariant = OnSurfaceVariantLight,
    outline = OutlineLight,
    error = ErrorCrimson
)

private val DarkColorScheme = darkColorScheme(
    primary = EmeraldDark,
    onPrimary = OnEmeraldDark,
    primaryContainer = OutgoingBubbleDark,
    onPrimaryContainer = OnOutgoingBubbleDark,
    secondary = ReadReceiptBlueDark,
    onSecondary = Color(0xFF002435),
    secondaryContainer = Color(0xFF12384A),
    onSecondaryContainer = Color(0xFFD0EEFC),
    tertiary = MintAccentDark,
    background = BackgroundDark,
    onBackground = OnSurfaceDark,
    surface = SurfaceDark,
    onSurface = OnSurfaceDark,
    surfaceVariant = SurfaceVariantDark,
    onSurfaceVariant = OnSurfaceVariantDark,
    outline = OutlineDark,
    error = ErrorCrimson
)

enum class ThemeMode {
    SYSTEM, LIGHT, DARK
}

@Composable
fun PersonaChatTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val chatPalette = if (darkTheme) DarkChatPalette else LightChatPalette

    CompositionLocalProvider(LocalChatPalette provides chatPalette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = PersonaChatTypography,
            shapes = PersonaChatShapes,
            content = content
        )
    }
}
