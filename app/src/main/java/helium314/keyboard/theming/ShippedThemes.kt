// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.theming

import android.content.Context
import helium314.keyboard.keyboard.KeyboardTheme
import helium314.keyboard.keyboard.KeyboardTheme.Companion.COLOR_ACCENT
import helium314.keyboard.keyboard.KeyboardTheme.Companion.COLOR_BACKGROUND
import helium314.keyboard.keyboard.KeyboardTheme.Companion.COLOR_FUNCTIONAL_KEYS
import helium314.keyboard.keyboard.KeyboardTheme.Companion.COLOR_GESTURE
import helium314.keyboard.keyboard.KeyboardTheme.Companion.COLOR_HINT_TEXT
import helium314.keyboard.keyboard.KeyboardTheme.Companion.COLOR_KEYS
import helium314.keyboard.keyboard.KeyboardTheme.Companion.COLOR_SPACEBAR
import helium314.keyboard.keyboard.KeyboardTheme.Companion.COLOR_SPACEBAR_TEXT
import helium314.keyboard.keyboard.KeyboardTheme.Companion.COLOR_SUGGESTION_TEXT
import helium314.keyboard.keyboard.KeyboardTheme.Companion.COLOR_TEXT
import helium314.keyboard.keyboard.ColorSetting
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.prefs

/**
 * The twelve presets the fork ships, as six light/dark pairs.
 *
 * The last six -- Mint, Caret and Depth -- are built from the five colours of the "Zkratka"
 * launcher icon (mint ground #DFF0EA, white key, sage ellipsis #8CC4B5, deep green #0B7A67,
 * caret amber #FFC56B). Each pair keeps those colours and only changes which one is the ground,
 * which the keys and which the accent, so the keyboard reads as the icon's own.
 *
 * They are seeded as ordinary **user** colour themes rather than built-ins. A slot preference
 * accepts only a built-in name from `KeyboardTheme.getAvailableDefaultColors` or a user theme
 * name discovered by scanning `user_colors_*`; there is no read-only user theme in between.
 * Making these genuinely read-only would mean six new branches in `getAvailableDefaultColors`
 * *and* six in `getThemeColors`, inside `KeyboardTheme.kt` — real monthly merge risk for a
 * cosmetic property. So they are editable and deletable, and [resetAll] takes the place of
 * read-only.
 *
 * Soft Lavender's values are not invented: they are pinned by the spec's `.kbtheme` example and
 * by the motion prototype, which agree. The others are chosen to fit their stated character,
 * and every one of the twelve is held to 4.5:1 for both label and hint against its own key colour
 * by [ShippedThemesTest].
 */
object ShippedThemes {
    val names: List<String> = listOf(
        "Soft Lavender", "Soft Night", "Paper", "Graphite", "High Contrast Light", "AMOLED Black",
        "Mint", "Mint Dark", "Caret", "Caret Dark", "Depth", "Depth Dark",
    )

    /**
     * Writes any preset that has no colour entry yet, and leaves every existing theme alone —
     * including a preset the user has since edited. Idempotent, so it can be called freely.
     *
     * Call it from the theme UI, when presets are about to be shown. **Not** from
     * `App.onCreate`: that was tried and reverted. Seeding there runs in a background coroutine
     * and so races every reader of the theme store — in tests it made an exact-set assertion
     * fail intermittently, and in the app it would race the first keyboard render for no benefit,
     * since nothing needs a preset until the user opens the picker.
     */
    fun seedIfNeeded(context: Context) {
        val prefs = context.prefs()
        names.forEach { name ->
            if (prefs.contains(Settings.PREF_USER_COLORS_PREFIX + name)) return@forEach
            write(context, name)
        }
    }

    /** Puts all six back to their shipped values, overwriting edits and recreating deleted ones.
     *  This is what the editor's "Reset shipped presets" does. */
    fun resetAll(context: Context) = names.forEach { write(context, it) }

    private fun write(context: Context, name: String) {
        val preset = presetOf(name) ?: return
        KeyboardTheme.writeUserColors(context.prefs(), name, preset.colors)
        ThemeStore.put(context, name, preset.bundle)
    }

    private class Preset(val colors: List<ColorSetting>, val bundle: KbTheme)

    private fun presetOf(name: String): Preset? = when (name) {
        // Soft Lavender / Soft Night -- the prototype's own look: airy, rounded, springy.
        "Soft Lavender" -> Preset(
            colors(
                background = 0xFFECE9F5, keys = 0xFFFFFFFF, functional = 0xFFDCD7EC,
                text = 0xFF1F1B3A, hint = 0xFF5D5875, accent = 0xFFCFC7FF, gesture = 0xFF6B5CE7,
            ),
            KbTheme(
                shape = ShapeTokens(keyRadiusDp = 12f, keyGapScale = 1.15f),
                motion = MotionTokens(profile = "expressive", durationMultiplier = 1.0f),
            ),
        )
        "Soft Night" -> Preset(
            colors(
                background = 0xFF15131F, keys = 0xFF221E33, functional = 0xFF1A1726,
                text = 0xFFE8E4F5, hint = 0xFFA39DBD, accent = 0xFFCFC7FF, gesture = 0xFF8B7CF0,
            ),
            KbTheme(
                shape = ShapeTokens(keyRadiusDp = 12f, keyGapScale = 1.15f),
                motion = MotionTokens(profile = "expressive", durationMultiplier = 1.0f),
            ),
        )
        // Paper / Graphite -- warm and low contrast against a neutral dark.
        "Paper" -> Preset(
            colors(
                background = 0xFFF2EDE4, keys = 0xFFFBF8F2, functional = 0xFFE8E1D4,
                text = 0xFF3A332A, hint = 0xFF6B6254, accent = 0xFFD9A77C, gesture = 0xFFB07B4F,
            ),
            KbTheme(shape = ShapeTokens(keyRadiusDp = 8f, keyGapScale = 1.1f)),
        )
        "Graphite" -> Preset(
            colors(
                background = 0xFF1A1A1A, keys = 0xFF262626, functional = 0xFF1F1F1F,
                text = 0xFFE6E6E6, hint = 0xFF9A9A9A, accent = 0xFF7AA2F7, gesture = 0xFF7AA2F7,
            ),
            KbTheme(shape = ShapeTokens(keyRadiusDp = 8f, keyGapScale = 1.1f)),
        )
        // High Contrast Light / AMOLED Black -- maximum legibility, square and tight.
        "High Contrast Light" -> Preset(
            colors(
                background = 0xFFFFFFFF, keys = 0xFFFFFFFF, functional = 0xFFE0E0E0,
                text = 0xFF000000, hint = 0xFF333333, accent = 0xFF0047AB, gesture = 0xFF0047AB,
            ),
            KbTheme(
                shape = ShapeTokens(keyRadiusDp = 4f),
            ),
        )
        "AMOLED Black" -> Preset(
            colors(
                background = 0xFF000000, keys = 0xFF000000, functional = 0xFF0A0A0A,
                text = 0xFFFFFFFF, hint = 0xFFB0B0B0, accent = 0xFFBB86FC, gesture = 0xFFBB86FC,
            ),
            KbTheme(shape = ShapeTokens(keyRadiusDp = 4f)),
        )
        // Mint / Mint Dark -- the launcher icon's palette with its roles unchanged: mint ground,
        // white keys, green ink, and the icon's amber caret kept for the gesture trail alone.
        // The hints are darker than the icon's sage #8CC4B5, which only reaches 3.1:1 on a white
        // key; these are the nearest tones in the same family that clear 4.5:1.
        "Mint" -> Preset(
            colors(
                background = 0xFFDFF0EA, keys = 0xFFFFFFFF, functional = 0xFFBCDED1,
                text = 0xFF0E2F2A, hint = 0xFF4A7A6E, accent = 0xFF0B7A67, gesture = 0xFFFFC56B,
            ),
            KbTheme(shape = ShapeTokens(keyRadiusDp = 12f, keyGapScale = 1.1f)),
        )
        "Mint Dark" -> Preset(
            colors(
                background = 0xFF0A1714, keys = 0xFF16302A, functional = 0xFF102420,
                text = 0xFFDFF0EA, hint = 0xFF76A69A, accent = 0xFF2BAF93, gesture = 0xFFFFC56B,
            ),
            KbTheme(shape = ShapeTokens(keyRadiusDp = 12f, keyGapScale = 1.1f)),
        )
        // Caret / Caret Dark -- the board goes quiet and colour is left only where something
        // happens. On the light one the icon's amber is darkened to #E8A33D, because the raw
        // #FFC56B is lost against a near-white key; on dark it needs no help.
        "Caret" -> Preset(
            colors(
                background = 0xFFEDEBE6, keys = 0xFFFDFCFA, functional = 0xFFDEDAD2,
                text = 0xFF231F1A, hint = 0xFF7A7065, accent = 0xFFE8A33D, gesture = 0xFF0B7A67,
            ),
            KbTheme(shape = ShapeTokens(keyRadiusDp = 10f, keyGapScale = 1.05f)),
        )
        "Caret Dark" -> Preset(
            colors(
                background = 0xFF16140F, keys = 0xFF272420, functional = 0xFF1D1A16,
                text = 0xFFF0EBE2, hint = 0xFF9C9287, accent = 0xFFFFC56B, gesture = 0xFF2BAF93,
            ),
            KbTheme(shape = ShapeTokens(keyRadiusDp = 10f, keyGapScale = 1.05f)),
        )
        // Depth / Depth Dark -- the green stops being ink and becomes the surface, as on the
        // icon's expanded key. The only two presets whose spacebar is not the key colour, and
        // the light one is the only one whose suggestion text is not the label colour: the strip
        // sits on the background, where white label text would be unreadable.
        "Depth" -> Preset(
            colors(
                background = 0xFFCFE6DC, keys = 0xFF0B7A67, functional = 0xFF095E50,
                text = 0xFFFFFFFF, hint = 0xFFE2F4ED, accent = 0xFFFFC56B, gesture = 0xFFFFC56B,
                spacebar = 0xFF095E50, suggestionText = 0xFF0B3B33,
            ),
            KbTheme(shape = ShapeTokens(keyRadiusDp = 12f, keyGapScale = 1.15f)),
        )
        "Depth Dark" -> Preset(
            colors(
                background = 0xFF06100E, keys = 0xFF0B4A40, functional = 0xFF07322C,
                text = 0xFFE8F6F1, hint = 0xFF8ABFB2, accent = 0xFFFFC56B, gesture = 0xFFFFC56B,
                spacebar = 0xFF07322C,
            ),
            KbTheme(shape = ShapeTokens(keyRadiusDp = 12f, keyGapScale = 1.15f)),
        )
        else -> null
    }

    /**
     * The ten colours upstream stores per theme name. `auto = false` with an explicit colour is
     * what makes `determineUserColor` use it rather than deriving one.
     *
     * The spec pins six of the ten. The remaining four follow from them by default: the spacebar
     * matches the keys, suggestion text matches the label, spacebar text matches the hint, and
     * the gesture trail is the one deliberately vivid colour, since it has to read against every
     * key. Those three defaults can be overridden, because a theme whose keys are darker than its
     * background breaks the assumption behind them -- see "Depth".
     */
    private fun colors(
        background: Long, keys: Long, functional: Long,
        text: Long, hint: Long, accent: Long, gesture: Long,
        spacebar: Long = keys, suggestionText: Long = text, spacebarText: Long = hint,
    ): List<ColorSetting> = listOf(
        ColorSetting(COLOR_BACKGROUND, false, background.toInt()),
        ColorSetting(COLOR_KEYS, false, keys.toInt()),
        ColorSetting(COLOR_FUNCTIONAL_KEYS, false, functional.toInt()),
        ColorSetting(COLOR_SPACEBAR, false, spacebar.toInt()),
        ColorSetting(COLOR_TEXT, false, text.toInt()),
        ColorSetting(COLOR_HINT_TEXT, false, hint.toInt()),
        ColorSetting(COLOR_SUGGESTION_TEXT, false, suggestionText.toInt()),
        ColorSetting(COLOR_SPACEBAR_TEXT, false, spacebarText.toInt()),
        ColorSetting(COLOR_ACCENT, false, accent.toInt()),
        ColorSetting(COLOR_GESTURE, false, gesture.toInt()),
    )
}
