package com.intercom.app.ui.theme

import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val Navy         = Color(0xFF0D1B2A)
val NavyDark     = Color(0xFF070E16)
val NavyVariant  = Color(0xFF1B2E42)
val Accent       = Color(0xFF00E5A0)
val AccentDark   = Color(0xFF00B87D)
val AccentLight  = Color(0xFF4DFFC4)
val Surface      = Color(0xFF112233)
val CardBg       = Color(0xFF162535)
val Divider      = Color(0xFF1E3550)
val TextPrimary  = Color(0xFFFFFFFF)
val TextSecondary= Color(0xFF8BA4BE)
val TextHint     = Color(0xFF4A6578)
val Danger       = Color(0xFFFF4D6A)
val Warning      = Color(0xFFFFB800)
val BluetoothClr = Color(0xFF2D9CDB)

private val IntercomColorScheme = darkColorScheme(
    primary          = Accent,
    onPrimary        = Navy,
    primaryContainer = NavyVariant,
    secondary        = AccentLight,
    background       = Navy,
    surface          = Surface,
    onBackground     = TextPrimary,
    onSurface        = TextPrimary,
    error            = Danger,
)

val IntercomTypography = Typography(
    headlineLarge = TextStyle(
        color = TextPrimary,
        fontSize = 28.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.sp
    ),
    headlineMedium = TextStyle(
        color = TextPrimary,
        fontSize = 22.sp,
        fontWeight = FontWeight.Bold
    ),
    titleLarge = TextStyle(
        color = TextPrimary,
        fontSize = 18.sp,
        fontWeight = FontWeight.SemiBold
    ),
    titleMedium = TextStyle(
        color = TextPrimary,
        fontSize = 16.sp,
        fontWeight = FontWeight.Medium
    ),
    bodyLarge = TextStyle(
        color = TextSecondary,
        fontSize = 15.sp
    ),
    bodyMedium = TextStyle(
        color = TextSecondary,
        fontSize = 13.sp
    ),
    labelSmall = TextStyle(
        color = TextHint,
        fontSize = 11.sp,
        letterSpacing = 0.08.sp
    )
)

@Composable
fun IntercomTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = IntercomColorScheme,
        typography = IntercomTypography,
        content = content
    )
}