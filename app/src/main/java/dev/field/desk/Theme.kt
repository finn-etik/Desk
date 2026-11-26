package dev.field.desk

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import dev.field.ui.FieldColors
import dev.field.ui.FieldTheme

/*
 * DESK's palette. Light is the kit's Field palette exactly (FieldColors from
 * Relay's field/ module). The kit has no dark palette yet, so the dark one
 * below is derived here: same roles, inverted values, same Dim. It belongs
 * upstream in field/ once agreed, so every kit app can share it.
 */

@Immutable
data class DeskColors(
    val body: Color,   // desktop / screen background
    val paper: Color,  // cards, bar, panels
    val ink: Color,    // text, rules, borders
    val dim: Color,    // secondary text
    val grid: Color,   // dot grid
    val isDark: Boolean,
)

object DeskPalette {
    /** DESK's one calm accent: focus and active state only. Distinct from the five app signals. */
    val Accent = Color(0xFF6F5BFF)

    val Light = DeskColors(
        body = FieldColors.Body,
        paper = FieldColors.Paper,
        ink = FieldColors.Ink,
        dim = FieldColors.Dim,
        grid = FieldColors.Grid,
        isDark = false,
    )

    val Dark = DeskColors(
        body = Color(0xFF1E1E1C),
        paper = Color(0xFF282826),
        ink = FieldColors.Paper,
        dim = FieldColors.Dim,
        grid = Color(0xFF3A3A36),
        isDark = true,
    )
}

val LocalDesk = staticCompositionLocalOf { DeskPalette.Light }

/** Shorthand for the current palette inside composables. */
val desk: DeskColors
    @Composable get() = LocalDesk.current

/** Applies the saved theme mode (system, light, dark or schedule) and DESK's accent. */
@Composable
fun DeskTheme(prefs: DeskPrefs, content: @Composable () -> Unit) {
    val look by prefs.look.collectAsState()
    val minute = rememberMinuteOfDay()
    val dark = ThemeLogic.isDark(look.theme, isSystemInDarkTheme(), minute, look.darkFrom, look.darkTo)
    DeskColorsTheme(dark, content)
}

/** The palette alone, without saved settings: for previews and screenshots. */
@Composable
fun DeskColorsTheme(dark: Boolean, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalDesk provides if (dark) DeskPalette.Dark else DeskPalette.Light) {
        FieldTheme(DeskPalette.Accent, content)
    }
}
