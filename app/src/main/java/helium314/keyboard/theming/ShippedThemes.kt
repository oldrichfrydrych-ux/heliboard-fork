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
import helium314.keyboard.theming.motion.PressedShape

/**
 * The thirty presets the fork ships, as fifteen light/dark pairs.
 *
 * Mint, Caret and Depth are built from the five colours of the "Zkratka"
 * launcher icon (mint ground #DFF0EA, white key, sage ellipsis #8CC4B5, deep green #0B7A67,
 * caret amber #FFC56B). Each pair keeps those colours and only changes which one is the ground,
 * which the keys and which the accent, so the keyboard reads as the icon's own.
 *
 * Cobalt, Rouge, Dot and Sky are deliberately minimal: see [minimal]. The last ten -- Pebble,
 * Firefly, Forge, Copper and Ledger -- are the expressive ones: see [expressive].
 *
 * They are seeded as ordinary **user** colour themes rather than built-ins. A slot preference
 * accepts only a built-in name from `KeyboardTheme.getAvailableDefaultColors` or a user theme
 * name discovered by scanning `user_colors_*`; there is no read-only user theme in between.
 * Making these genuinely read-only would mean a new branch for each in `getAvailableDefaultColors`
 * *and* in `getThemeColors`, inside `KeyboardTheme.kt` — real monthly merge risk for a
 * cosmetic property. So they are editable and deletable, and [resetAll] takes the place of
 * read-only.
 *
 * Soft Lavender's values are not invented: they are pinned by the spec's `.kbtheme` example and
 * by the motion prototype, which agree. The others are chosen to fit their stated character,
 * and every one of them is held to 4.5:1 for both label and hint against its own key colour
 * by [ShippedThemesTest].
 */
object ShippedThemes {
    val names: List<String> = listOf(
        "Soft Lavender", "Soft Night", "Paper", "Graphite", "High Contrast Light", "AMOLED Black",
        "Mint", "Mint Dark", "Caret", "Caret Dark", "Depth", "Depth Dark",
        "Cobalt", "Cobalt Dark", "Rouge", "Rouge Dark", "Dot", "Dot Dark", "Sky", "Sky Dark",
        "Pebble", "Pebble Dark", "Firefly", "Firefly Dark", "Forge", "Forge Dark",
        "Copper", "Copper Dark", "Ledger", "Ledger Dark",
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

    /** Puts every preset back to their shipped values, overwriting edits and recreating deleted ones.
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
        // icon's expanded key. Their spacebar is not the key colour, and
        // the light one is the only preset whose suggestion text is not the label colour: the strip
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
        // Cobalt, Rouge, Dot, Sky -- the minimal pairs, all through [minimal]: no visible key tiles,
        // one ground, one ink, and Enter as the only strong shape. In Cobalt and Rouge the letters
        // themselves carry the colour. Their dark accents are deeper than the letters, because the
        // Enter icon is white unless the accent is very bright, and a pastel would swallow it.
        "Cobalt" -> minimal(
            ground = 0xFFF6F7FB, ink = 0xFF1F3FD6, hint = 0xFF5468BE, accent = 0xFF1F3FD6, spacebar = 0xFFE1E6F8,
        )
        "Cobalt Dark" -> minimal(
            ground = 0xFF0D1020, ink = 0xFFAEBEFF, hint = 0xFF7F92DC, accent = 0xFF4460F0, spacebar = 0xFF1D2446,
        )
        "Rouge" -> minimal(
            ground = 0xFFFBF6F6, ink = 0xFFB0123B, hint = 0xFF9A5064, accent = 0xFFB0123B, spacebar = 0xFFF4DFE3,
        )
        "Rouge Dark" -> minimal(
            ground = 0xFF190D11, ink = 0xFFFFA9BC, hint = 0xFFC77A8D, accent = 0xFFD42A55, spacebar = 0xFF321C22,
        )
        // Dot -- neutral throughout; the orange Enter is the only colour on the board.
        "Dot" -> minimal(
            ground = 0xFFE6E7E9, ink = 0xFF16181A, hint = 0xFF5C5F63, accent = 0xFFE0450E, spacebar = 0xFFD3D5D8,
        )
        "Dot Dark" -> minimal(
            ground = 0xFF1D1F22, ink = 0xFFF2F3F4, hint = 0xFF9A9EA3, accent = 0xFFE0450E, spacebar = 0xFF303338,
        )
        // Sky -- here the ground carries the colour and the ink is a deep or pale tone of it.
        "Sky" -> minimal(
            ground = 0xFFCFE0F7, ink = 0xFF0C2C5E, hint = 0xFF3F5A87, accent = 0xFF0C2C5E, spacebar = 0xFFB9D0EF,
        )
        "Sky Dark" -> minimal(
            ground = 0xFF0D2A50, ink = 0xFFD6E6FF, hint = 0xFF8FAEDD, accent = 0xFFD6E6FF, spacebar = 0xFF1A3E6E,
        )
        // Pebble, Firefly, Forge, Copper, Ledger -- the expressive pairs, all through [expressive]:
        // clearly rounded, and rounder still under the finger.
        // Pebble -- Warm stone and one saturated colour, a plum.
        "Pebble" -> expressive(
            colors(
                background = 0xFFD9D3CD, keys = 0xFFF3EFEB, functional = 0xFFC7BFB7,
                text = 0xFF2A2325, hint = 0xFF665B5A, accent = 0xFF8E2A7E, gesture = 0xFF8E2A7E,
                spacebar = 0xFFF3EFEB, spacebarText = 0xFF2A2325,
            ),
            radiusDp = 14f, light = 0.23f, gapScale = 1.2f, labelBold = true,
        )
        "Pebble Dark" -> expressive(
            colors(
                background = 0xFF191617, keys = 0xFF322C2D, functional = 0xFF241F20,
                text = 0xFFF0E9E6, hint = 0xFFB3A7A4, accent = 0xFFE58AD3, gesture = 0xFFE58AD3,
                spacebar = 0xFF322C2D, spacebarText = 0xFFF0E9E6,
            ),
            radiusDp = 14f, light = 0.19f, gapScale = 1.2f, labelBold = true,
        )
        // Firefly -- No key tiles: black at night, lime by day.
        "Firefly" -> expressive(
            colors(
                background = 0xFFDFEAA8, keys = 0xFFDFEAA8, functional = 0xFFDFEAA8,
                text = 0xFF1C2006, hint = 0xFF4F5722, accent = 0xFF1C2006, gesture = 0xFF5E7000,
                spacebar = 0xFFCBD98A, spacebarText = 0xFF1C2006,
            ),
            radiusDp = 14f, light = 0.26f, labelScale = 1.06f,
        )
        "Firefly Dark" -> expressive(
            colors(
                background = 0xFF000000, keys = 0xFF000000, functional = 0xFF000000,
                text = 0xFFF2F4E6, hint = 0xFF9DA38A, accent = 0xFFD4F04F, gesture = 0xFFD4F04F,
                spacebar = 0xFF1A1D10, spacebarText = 0xFFF2F4E6,
            ),
            radiusDp = 14f, light = 0.22f, labelScale = 1.06f,
        )
        // Forge -- Ink and ash; the fire is only in the gesture trail.
        "Forge" -> expressive(
            colors(
                background = 0xFFE9E7E2, keys = 0xFFFFFFFF, functional = 0xFFDAD7D0,
                text = 0xFF1A1B1F, hint = 0xFF5C5B57, accent = 0xFF1A1B1F, gesture = 0xFFB93A0C,
                spacebar = 0xFFFFFFFF, spacebarText = 0xFF1A1B1F,
            ),
            radiusDp = 13f, light = 0.26f, gapScale = 1.05f, labelBold = true,
        )
        "Forge Dark" -> expressive(
            colors(
                background = 0xFF121316, keys = 0xFF292A2F, functional = 0xFF1F2024,
                text = 0xFFE4E2E6, hint = 0xFFB4B3BB, accent = 0xFFECE7DC, gesture = 0xFFFF6A3D,
                spacebar = 0xFF292A2F, spacebarText = 0xFFE4E2E6,
            ),
            radiusDp = 13f, light = 0.34f, gapScale = 1.05f, labelBold = true,
        )
        // Copper -- Copper on a powdery ground, with a lilac spacebar.
        "Copper" -> expressive(
            colors(
                background = 0xFFF1DFD8, keys = 0xFFFFF8F6, functional = 0xFFE4CBC0,
                text = 0xFF221A16, hint = 0xFF53433B, accent = 0xFF8B4A1E, gesture = 0xFF8B4A1E,
                spacebar = 0xFFF3DAE8, spacebarText = 0xFF221A16,
            ),
            radiusDp = 14f, light = 0.26f, gapScale = 1.15f,
        )
        "Copper Dark" -> expressive(
            colors(
                background = 0xFF1A1216, keys = 0xFF32262C, functional = 0xFF261C21,
                text = 0xFFF1DEE4, hint = 0xFFD6C1C8, accent = 0xFFFFB68A, gesture = 0xFFFFB68A,
                spacebar = 0xFF553F4D, spacebarText = 0xFFF1DEE4,
            ),
            radiusDp = 14f, light = 0.11f, gapScale = 1.15f,
        )
        // Ledger -- Cool and calm, with the stricter motion.
        "Ledger" -> expressive(
            colors(
                background = 0xFFDDE3E8, keys = 0xFFFFFFFF, functional = 0xFFCBD4DB,
                text = 0xFF17212B, hint = 0xFF52616E, accent = 0xFF1F5A6E, gesture = 0xFF1F5A6E,
                spacebar = 0xFFFFFFFF, spacebarText = 0xFF52616E,
            ),
            radiusDp = 13f, profile = "standard",
        )
        "Ledger Dark" -> expressive(
            colors(
                background = 0xFF10161B, keys = 0xFF222C34, functional = 0xFF182027,
                text = 0xFFDDE5EB, hint = 0xFF98A8B4, accent = 0xFF7FB6C9, gesture = 0xFF7FB6C9,
                spacebar = 0xFF222C34, spacebarText = 0xFF98A8B4,
            ),
            radiusDp = 13f, profile = "standard",
        )
        else -> null
    }

    /**
     * A preset with no visible key tiles: keys and functional keys are the [ground] itself, so the
     * letters sit straight on it and look the same with key borders on or off. Only the spacebar, a
     * quiet tint, and Enter are drawn as shapes. The spacebar text takes the [ink] rather than the
     * hint colour, which does not reach 4.5:1 on that tint in every pair.
     */
    private fun minimal(ground: Long, ink: Long, hint: Long, accent: Long, spacebar: Long) = Preset(
        colors(
            background = ground, keys = ground, functional = ground,
            text = ink, hint = hint, accent = accent, gesture = accent,
            spacebar = spacebar, spacebarText = ink,
        ),
        KbTheme(shape = ShapeTokens(keyRadiusDp = 12f)),
    )

    /**
     * A preset that is round by design: always drawn in the Rounded style with key borders, and a
     * pressed key turns into a pill. At rest no key may be rounder than about 16 dp, because a
     * letter is a pill at 17 and the change under the finger could not be seen. The [light] is eight
     * tenths of the strongest that leaves the letter under it readable.
     */
    private fun expressive(
        colors: List<ColorSetting>, radiusDp: Float, light: Float? = null, gapScale: Float? = null,
        labelScale: Float? = null, labelBold: Boolean? = null, profile: String = "expressive",
    ) = Preset(
        colors,
        KbTheme(
            shape = ShapeTokens(keyRadiusDp = radiusDp, keyGapScale = gapScale, roundedStyle = true),
            typography = TypographyTokens(labelScale = labelScale, labelBold = labelBold),
            motion = MotionTokens(profile = profile, durationMultiplier = 1.0f),
            feedback = FeedbackTokens(pressedRadiusDp = PressedShape.ROUNDER.radiusDp, lightStrength = light),
        ),
    )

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
