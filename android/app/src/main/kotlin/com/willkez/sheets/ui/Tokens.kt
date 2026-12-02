package com.willkez.sheets.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

// Brand tokens. Names (WordBlue…) are kept from Inkwell so the copied files (SheetKit, Coach,
// ColorGrid, Welcome) compile unchanged; rename them to Brand* in one pass once it builds.
private val BRAND = Color(0xFF1E7B4F)
private val BRAND_DARK = Color(0xFF14573A)

val WordBlue: Color get() = if (Pal.dark) lerp(BRAND, Color.White, 0.28f) else BRAND
val WordBlueDark: Color get() = if (Pal.dark) lerp(BRAND_DARK, Color.White, 0.28f) else BRAND_DARK
/** Flat on purpose: students asked for fewer colours, no gradients in the app chrome. */
val ThemeGradient: List<Color> get() = listOf(WordBlue, WordBlue)

/** The Home screen's header and primary button: a calm slate, the only other colour besides the brand green. */
val HomeSlate: Color get() = if (Pal.dark) Color(0xFF3A4852) else Color(0xFF485B69)
