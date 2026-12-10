package com.dualseek.app.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

internal val DialogueOrange = Color(0xFFFF9100)

private val Ink = Color(0xFF171717)
private val Chalk = Color(0xFFF2F2F2)
private val LightAccent = Color(0xFF353535)
private val DarkAccent = Color(0xFFDDDDDD)

internal val LightColors = lightColorScheme(
    primary = LightAccent,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFEBEBEB),
    onPrimaryContainer = Ink,
    inversePrimary = DarkAccent,
    secondary = Color(0xFF535353),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE6E6E6),
    onSecondaryContainer = Ink,
    tertiary = Color(0xFF5A5A5A),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFEAEAEA),
    onTertiaryContainer = Ink,
    background = Color(0xFFF7F7F7),
    onBackground = Ink,
    surface = Color.White,
    onSurface = Ink,
    surfaceVariant = Color(0xFFECECEC),
    onSurfaceVariant = Color(0xFF535353),
    surfaceTint = LightAccent,
    inverseSurface = Color(0xFF292929),
    inverseOnSurface = Chalk,
    surfaceBright = Color.White,
    surfaceDim = Color(0xFFDDDDDD),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFFAFAFA),
    surfaceContainer = Color(0xFFF0F0F0),
    surfaceContainerHigh = Color(0xFFE9E9E9),
    surfaceContainerHighest = Color(0xFFE2E2E2),
    outline = Color(0xFF787878),
    outlineVariant = Color(0xFFE0E0E0),
)

internal val DarkColors = darkColorScheme(
    primary = DarkAccent,
    onPrimary = Ink,
    primaryContainer = Color(0xFF2B2B2B),
    onPrimaryContainer = Chalk,
    inversePrimary = LightAccent,
    secondary = Color(0xFFBBBBBB),
    onSecondary = Color(0xFF252525),
    secondaryContainer = Color(0xFF303030),
    onSecondaryContainer = Chalk,
    tertiary = Color(0xFFBEBEBE),
    onTertiary = Color(0xFF262626),
    tertiaryContainer = Color(0xFF363636),
    onTertiaryContainer = Chalk,
    background = Color(0xFF101010),
    onBackground = Chalk,
    surface = Color(0xFF191919),
    onSurface = Chalk,
    surfaceVariant = Color(0xFF282828),
    onSurfaceVariant = Color(0xFFB5B5B5),
    surfaceTint = DarkAccent,
    inverseSurface = Chalk,
    inverseOnSurface = Ink,
    surfaceBright = Color(0xFF343434),
    surfaceDim = Color(0xFF101010),
    surfaceContainerLowest = Color(0xFF0B0B0B),
    surfaceContainerLow = Color(0xFF161616),
    surfaceContainer = Color(0xFF202020),
    surfaceContainerHigh = Color(0xFF272727),
    surfaceContainerHighest = Color(0xFF323232),
    outline = Color(0xFF929292),
    outlineVariant = Color(0xFF373737),
)
