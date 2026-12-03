package com.swiffle.app.ui.canvas

import androidx.compose.ui.graphics.Color

/** Reader/editor chrome only. Never use these tokens as an annotation ink palette. */
internal object ReaderChromeColors {
    val Accent = Color(0xFFDE3163)
    val Fill = Color(0xFFA71946)
    val LightAccent = Color(0xFFFFACC4)

    fun foreground(isDark: Boolean): Color =
        if (isDark) LightAccent else Color(0xFF9D1643)
}
