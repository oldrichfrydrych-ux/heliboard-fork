// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.utils

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.settings.Settings
import androidx.compose.ui.text.font.FontWeight
import helium314.keyboard.latin.R

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun Theme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val material3 = Typography()
    val system = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (dark) dynamicDarkColorScheme(LocalContext.current)
        else dynamicLightColorScheme(LocalContext.current)
    } else {
        // todo (later): more colors
        if (dark) darkColorScheme(
            primary = colorResource(R.color.accent),
        )
        else lightColorScheme(
            primary = colorResource(R.color.accent)
        )
    }
    // The settings take their accent from the keyboard's own theme, so the two halves of the app
    // look like one thing: switches, the group headings and every highlight pick it up.
    //
    // The accent and **nothing else**, deliberately. A keyboard theme can be user-defined, so its
    // background and text colours are whatever someone chose for keys — mapping those onto
    // surfaces and body text here could hand you a settings screen you cannot read, and a
    // contrast failure in settings is worse than a settings screen that does not match. Surfaces
    // and text stay with the system's dynamic colours, which is also what Android's own settings
    // do.
    val colorScheme = keyboardAccent()?.let { system.copy(primary = it, onPrimary = readableOn(it)) } ?: system
    // MaterialExpressiveTheme rather than MaterialTheme, for one reason: the motion scheme.
    // It hands every Material component in the settings a set of springs instead of the default
    // easing curves, so switches, dialogs, the app bar and the group containers all move the way
    // the keyboard already does -- the keyboard has been on Material 3 Expressive springs since
    // the motion layer landed, and the settings had none of it.
    //
    // Still annotated experimental in Material 3 1.5.0, which this project pins past the BOM to
    // get these as public API at all. The opt-in is the whole cost; the API is
    // MaterialExpressiveTheme's own and does not reach into our code.
    MaterialExpressiveTheme(
        colorScheme = colorScheme,
        motionScheme = MotionScheme.expressive(),
        typography = Typography(
            titleLarge = material3.titleLarge.copy(fontWeight = FontWeight.Bold),
            titleMedium = material3.titleMedium.copy(fontWeight = FontWeight.Bold),
            titleSmall = material3.titleSmall.copy(fontWeight = FontWeight.Bold)
        ),
        content = content
    )
}

/**
 * The accent of the keyboard theme the user picked, or null when there is no keyboard theme to
 * ask — before `Settings` is initialised, and in a `@Preview`, where there is no running keyboard
 * at all. Null means "leave the system's colours alone", which is what this did before.
 */
/**
 * Black or white, whichever can be read on [background].
 *
 * `onPrimary` has to move with `primary`. The system's dynamic scheme chose its `onPrimary` to
 * contrast with *its* `primary`, and we then replace `primary` with the keyboard's accent and
 * leave `onPrimary` behind. On a switch thumb or a thin highlight nobody notices; on a filled
 * button, which is a slab of `primary` with `onPrimary` lettering across it, it is the difference
 * between a label you can read and one you cannot -- the onboarding screen's "Get started" button
 * came out as white on #9ECAFF, a contrast ratio of 1.67:1.
 *
 * Luminance 0.5 is the usual switch point, and against a mid accent both choices beat what the
 * mismatched `onPrimary` gave.
 */
private fun readableOn(background: Color): Color =
    if (background.luminance() > 0.5f) Color.Black else Color.White

private fun keyboardAccent(): Color? = try {
    // ACTION_KEY_BACKGROUND, because there is no ACCENT token: the action key is the one element
    // every keyboard theme paints in its accent, so it is where the accent actually lives.
    Settings.getValues()?.mColors?.get(ColorType.ACTION_KEY_BACKGROUND)?.let { Color(it) }
} catch (_: Throwable) {
    null
}

const val previewDark = true
