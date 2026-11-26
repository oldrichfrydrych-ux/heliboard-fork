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
 * The six presets the fork ships, as three light/dark pairs.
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
 * by the motion prototype, which agree. The other five are chosen to fit their stated character,
 * and every one of the six is held to 4.5:1 for both label and hint against its own key colour
 * by [ShippedThemesTest].
 */
object ShippedThemes {
    val names: List<String> = listOf(
        "Soft Lavender", "Soft Night", "Paper", "Graphite", "High Contrast Light", "AMOLED Black",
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
                motion = MotionTokens(profile = "soft", durationMultiplier = 1.0f),
            ),
        )
        "Soft Night" -> Preset(
            colors(
                background = 0xFF15131F, keys = 0xFF221E33, functional = 0xFF1A1726,
                text = 0xFFE8E4F5, hint = 0xFFA39DBD, accent = 0xFFCFC7FF, gesture = 0xFF8B7CF0,
            ),
            KbTheme(
                shape = ShapeTokens(keyRadiusDp = 12f, keyGapScale = 1.15f),
                motion = MotionTokens(profile = "soft", durationMultiplier = 1.0f),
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
                typography = TypographyTokens(labelBold = true),
            ),
        )
        "AMOLED Black" -> Preset(
            colors(
                background = 0xFF000000, keys = 0xFF000000, functional = 0xFF0A0A0A,
                text = 0xFFFFFFFF, hint = 0xFFB0B0B0, accent = 0xFFBB86FC, gesture = 0xFFBB86FC,
            ),
            KbTheme(shape = ShapeTokens(keyRadiusDp = 4f)),
        )
        else -> null
    }

    /**
     * The ten colours upstream stores per theme name. `auto = false` with an explicit colour is
     * what makes `determineUserColor` use it rather than deriving one.
     *
     * The spec pins six of the ten. The remaining four follow from them: the spacebar matches the
     * keys, suggestion text matches the label, spacebar text matches the hint, and the gesture
     * trail is the one deliberately vivid colour, since it has to read against every key.
     */
    private fun colors(
        background: Long, keys: Long, functional: Long,
        text: Long, hint: Long, accent: Long, gesture: Long,
    ): List<ColorSetting> = listOf(
        ColorSetting(COLOR_BACKGROUND, false, background.toInt()),
        ColorSetting(COLOR_KEYS, false, keys.toInt()),
        ColorSetting(COLOR_FUNCTIONAL_KEYS, false, functional.toInt()),
        ColorSetting(COLOR_SPACEBAR, false, keys.toInt()),
        ColorSetting(COLOR_TEXT, false, text.toInt()),
        ColorSetting(COLOR_HINT_TEXT, false, hint.toInt()),
        ColorSetting(COLOR_SUGGESTION_TEXT, false, text.toInt()),
        ColorSetting(COLOR_SPACEBAR_TEXT, false, hint.toInt()),
        ColorSetting(COLOR_ACCENT, false, accent.toInt()),
        ColorSetting(COLOR_GESTURE, false, gesture.toInt()),
    )
}
