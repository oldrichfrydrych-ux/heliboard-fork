// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.theming

import android.content.Context
import android.widget.ImageView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.edit
import androidx.core.graphics.BlendModeColorFilterCompat
import androidx.core.graphics.BlendModeCompat
import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.keyboard.KeyboardTheme
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.common.Colors
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.Theme
import helium314.keyboard.latin.utils.prefs
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** That what is drawn on a key, and the accent in the settings, can be seen in every theme. */
@RunWith(RobolectricTestRunner::class)
class ReadableKeysTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    @BeforeTest fun seed() = ShippedThemes.resetAll(context)
    @AfterTest fun clear() = context.prefs().edit { clear() }

    /** WCAG asks 3:1 of a graphic. The Enter icon is one, and so are the letters of its label. */
    @Test fun `the icon on Enter can be seen in every theme`() {
        val tooPale = everyTheme().mapNotNull { (name, colors) ->
            val ratio = ThemeContrast.ratio(colors.get(ColorType.ACTION_KEY_ICON), colors.get(ColorType.ACTION_KEY_BACKGROUND))
            if (ratio < 3) "$name ${"%.2f".format(ratio)}" else null
        }
        assertEquals(emptyList(), tooPale)
    }

    /** Enter shows an icon in one field and a word in the next. */
    @Test fun `the icon and the word on Enter have one colour`() {
        val different = everyTheme().mapNotNull { (name, colors) ->
            val icon = ImageView(context).also { colors.setColor(it, ColorType.ACTION_KEY_ICON) }.colorFilter
            val word = BlendModeColorFilterCompat.createBlendModeColorFilterCompat(
                colors.get(ColorType.ACTION_KEY_ICON), BlendModeCompat.MODULATE)
            if (icon == word) null else name
        }
        assertEquals(emptyList(), different)
    }

    /** Without borders the key is not drawn, and the letters lie on the background instead. */
    @Test fun `letters can be read without key borders`() {
        val tooPale = shipped(borders = false).flatMap { (name, colors) ->
            listOf(ColorType.KEY_TEXT to 4.5, ColorType.KEY_HINT_TEXT to 3.0).mapNotNull { (type, least) ->
                val ratio = ThemeContrast.ratio(colors.get(type), colors.get(ColorType.MAIN_BACKGROUND))
                if (ratio < least) "$name $type ${"%.2f".format(ratio)}" else null
            }
        }
        assertEquals(emptyList(), tooPale)
    }

    /** The buttons of every dialog are words in the accent, on whatever surface the dialog has. */
    @Test fun `the accent can be read in the settings`() {
        val tooPale = ShippedThemes.names.flatMap { name ->
            listOf(false, true).flatMap { dark ->
                val scheme = settingsWith(name, dark)
                listOf(
                    "on surface" to (scheme.primary to scheme.surface),
                    "on a card" to (scheme.primary to scheme.surfaceContainerHighest),
                    "on itself" to (scheme.onPrimary to scheme.primary),
                ).mapNotNull { (where, pair) ->
                    val ratio = ThemeContrast.ratio(pair.first.toArgb(), pair.second.toArgb())
                    if (ratio < 4.5) "$name dark=$dark $where ${"%.2f".format(ratio)}" else null
                }
            }
        }
        assertEquals(emptyList(), tooPale)
    }

    private fun settingsWith(theme: String, dark: Boolean): ColorScheme {
        context.prefs().edit(commit = true) {
            putString(Settings.PREF_THEME_COLORS, theme)
            putString(Settings.PREF_THEME_COLORS_NIGHT, theme)
        }
        Robolectric.setupService(LatinIME::class.java) // loads the settings
        var scheme: ColorScheme? = null
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        activity.setContent { Theme(dark) { scheme = MaterialTheme.colorScheme } }
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        val accent = Color(Settings.getValues().mColors.get(ColorType.ACTION_KEY_BACKGROUND))
        assertEquals(KeyboardTheme.determineUserColor(KeyboardTheme.readUserColors(context.prefs(), theme),
            context, KeyboardTheme.COLOR_ACCENT, false), accent.toArgb(), "test is broken")
        return scheme!!
    }

    private fun shipped(borders: Boolean) = ShippedThemes.names.map {
        "$it borders=$borders" to KeyboardTheme.readUserColorTheme(KeyboardTheme.STYLE_ROUNDED, borders,
            KeyboardTheme.readUserColors(context.prefs(), it), context, false, null)
    }

    private fun everyTheme(): List<Pair<String, Colors>> = listOf(true, false).flatMap { borders ->
        shipped(borders) + listOf(false, true).flatMap { night ->
            KeyboardTheme.getAvailableDefaultColors(context.prefs(), night).flatMap { name ->
                listOf(KeyboardTheme.STYLE_MATERIAL, KeyboardTheme.STYLE_ROUNDED).map { style ->
                    context.prefs().edit(commit = true) { putBoolean(Settings.PREF_THEME_KEY_BORDERS, borders) }
                    "$name $style borders=$borders night=$night" to
                        KeyboardTheme.getThemeColors(name, style, context, context.prefs(), night)
                }
            }
        }
    }
}
