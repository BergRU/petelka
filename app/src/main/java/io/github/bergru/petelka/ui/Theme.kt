// SPDX-License-Identifier: GPL-3.0-only
package io.github.bergru.petelka.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp

// Своя палитра «шерсть»: терракота, сливочный фон, мох для второстепенного.
private val Terracotta = Color(0xFFB4532F)
private val TerracottaDark = Color(0xFFFFB59A)
private val Moss = Color(0xFF5D6B3A)
private val Cream = Color(0xFFFBF4EC)
private val Bark = Color(0xFF3A2A22)

private val Light = lightColorScheme(
    primary = Terracotta,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDBCF),
    onPrimaryContainer = Color(0xFF3A0B00),
    secondary = Moss,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE1EBC3),
    onSecondaryContainer = Color(0xFF1B2000),
    background = Cream,
    onBackground = Bark,
    surface = Cream,
    onSurface = Bark,
    surfaceVariant = Color(0xFFF1E3D7),
    onSurfaceVariant = Color(0xFF53433C),
    surfaceContainer = Color(0xFFF6EBE0),
    surfaceContainerHigh = Color(0xFFF1E3D7),
)

private val Dark = darkColorScheme(
    primary = TerracottaDark,
    onPrimary = Color(0xFF5E1700),
    primaryContainer = Color(0xFF85391A),
    onPrimaryContainer = Color(0xFFFFDBCF),
    secondary = Color(0xFFC5CF9F),
    onSecondary = Color(0xFF2F3410),
    background = Color(0xFF1E1714),
    onBackground = Color(0xFFEDE0D9),
    surface = Color(0xFF1E1714),
    onSurface = Color(0xFFEDE0D9),
    surfaceVariant = Color(0xFF53433C),
    onSurfaceVariant = Color(0xFFD8C2B8),
)

// Крупнее стандартного: описание читают с телефона, держа спицы в руках.
private val Readable = Typography().let { t ->
    t.copy(
        bodyLarge = t.bodyLarge.copy(fontSize = 18.sp, lineHeight = 26.sp),
        bodyMedium = t.bodyMedium.copy(fontSize = 16.sp, lineHeight = 23.sp),
        titleLarge = t.titleLarge.copy(fontSize = 24.sp),
        labelLarge = TextStyle(fontSize = 16.sp),
    )
}

@Composable
fun PetelkaTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) Dark else Light,
        typography = Readable,
        content = content,
    )
}
