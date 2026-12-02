package com.willkez.sheets.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.Color

/**
 * Light / dark / follow-the-system for the whole app. Every neutral colour a screen draws (backgrounds, panels,
 * text, hairlines) is one of the tokens below, so a screen is either all light or all dark, never half of each.
 * The tokens are read through getters from Compose state, so changing the mode redraws everything at once.
 * The document page itself always stays white: it stands for paper.
 */
object Pal {
    const val SYSTEM = 0
    const val LIGHT = 1
    const val DARK = 2

    /** The user's choice. */
    var mode by mutableIntStateOf(SYSTEM)
    /** What the phone is currently set to; set from the activity. */
    var systemDark by mutableStateOf(false)
    val dark: Boolean get() = when (mode) { LIGHT -> false; DARK -> true; else -> systemDark }
}

private inline fun pick(light: Long, dark: Long): Color = Color(if (Pal.dark) dark else light)

/** Cards, panels, text fields and floating bars. */
val Surf: Color get() = pick(0xFFFFFFFF, 0xFF1F2329)
/** The app's plain background. */
val Backdrop: Color get() = pick(0xFFEEF1F6, 0xFF14171B)
/** Normal text on [Surf] and [Backdrop]. */
val Ink: Color get() = pick(0xFF1B1B1B, 0xFFE6E9EE)
/** Secondary text, hints and quiet icons. */
val Muted: Color get() = pick(0xFF667085, 0xFF9AA3B0)
/** Dividers and thin borders. */
val Hairline: Color get() = pick(0xFFE4E7EC, 0xFF3A404A)
/** Borders around controls. */
val Outline: Color get() = pick(0xFFC8CDD5, 0xFF4A505A)
/** A quiet filled control (an idle chip). */
val Soft: Color get() = pick(0xFFF2F4F7, 0xFF2A2F37)
/** A selected chip. */
val SoftOn: Color get() = pick(0xFFDCE8FA, 0xFF2B4468)
/** A note or hint card. */
val NoteBg: Color get() = pick(0xFFFFF4E0, 0xFF3A3022)
/** Errors and warnings in text. */
val Danger: Color get() = pick(0xFFC00000, 0xFFFF8A80)

val RibbonBg: Color get() = pick(0xFFF3F3F3, 0xFF1A1D22)
val RibbonInk: Color get() = pick(0xFF222222, 0xFFE6E9EE)
internal val RibbonSurface: Color get() = pick(0xFFF7F8FA, 0xFF22262C)

/** The soft wash behind the Home and Device documents screens. */
val WashBrush: Brush
    get() = SolidColor(pick(0xFFF5F6F8, 0xFF14171B))

/** Workspace behind the pages. */
val WorkspaceBrush: Brush
    get() = SolidColor(pick(0xFFE6E9EE, 0xFF101216))

/** A palette colour made readable as text or an icon on dark surfaces (unchanged in light mode). */
fun legible(c: Color): Color = if (Pal.dark) androidx.compose.ui.graphics.lerp(c, Color.White, 0.45f) else c
