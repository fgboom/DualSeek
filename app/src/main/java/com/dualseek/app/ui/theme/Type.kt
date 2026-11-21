package com.dualseek.app.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.unit.sp

private val defaults = Typography()

internal val Typography = defaults.copy(
    bodyLarge = defaults.bodyLarge.copy(letterSpacing = 0.sp),
    bodyMedium = defaults.bodyMedium.copy(letterSpacing = 0.sp),
    titleMedium = defaults.titleMedium.copy(fontSize = 18.sp, lineHeight = 24.sp, letterSpacing = 0.sp),
)
