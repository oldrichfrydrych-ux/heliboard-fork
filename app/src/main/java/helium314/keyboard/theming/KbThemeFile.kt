// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.theming

import android.content.Context
import androidx.core.graphics.toColorInt
import helium314.keyboard.keyboard.ColorSetting
import helium314.keyboard.keyboard.KeyboardTheme
import helium314.keyboard.latin.settings.Defaults
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.prefs
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * A whole theme as one portable file: the colours upstream keeps per theme name, plus the shape,
 * typography and motion tokens this fork adds.
 *
 * The on-disk shape is the spec's example verbatim — `schema`, `name`, `mode`, `surfaces`, `text`,
 * `accent`, `shape`, `motion`. Unknown **keys** are ignored, so a file written by a later version
 * still imports; an unknown **schema** is refused outright, because a schema bump means something
 * has changed meaning rather than merely been added.
 *
 * Nothing is written until the file has parsed and its schema has been accepted, so a refused
 * file leaves both the colour store and [ThemeStore] untouched.
 */
object KbThemeFile {
    const val SCHEMA = 1

    /** What an import did. [Failed.reason] is for a message to the user, not for control flow. */
    sealed interface ImportResult {
        data class Ok(val themeName: String) : ImportResult
        data class Failed(val reason: String) : ImportResult
    }

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    @Serializable
    private data class Surfaces(
        val background: String? = null,
        val key: String? = null,
        val functionalKey: String? = null,
    )

    @Serializable
    private data class TextColors(val keyLabel: String? = null, val hint: String? = null)

    @Serializable
    private data class Shape(
        val keyRadius: Float? = null,
        val keyGap: Float? = null,
        val keyHeight: Float? = null,
    )

    @Serializable
    private data class MotionSection(val profile: String? = null, val duration: Float? = null)

    @Serializable
    private data class Doc(
        val schema: Int = 0,
        val name: String? = null,
        val mode: String? = null,
        val surfaces: Surfaces = Surfaces(),
        val text: TextColors = TextColors(),
        val accent: String? = null,
        val shape: Shape = Shape(),
        val motion: MotionSection = MotionSection(),
    )

    /**
     * The plausible range for the two tokens the file carries as multipliers.
     *
     * The spec's own example writes `keyGap: 5` and `keyHeight: 50`, which are absolute dp taken
     * from the prototype's CSS. This fork's tokens are multipliers on upstream's per-style,
     * per-orientation XML defaults, and there is no single base to convert those against. So the
     * file carries multipliers, and a value that cannot be one is treated as **unset** rather than
     * clamped: an unset token falls through to the built-in default, which is what null means
     * everywhere else here, whereas clamping 5 to 3 would turn a valid-looking file into a
     * visibly broken keyboard.
     */
    private val PLAUSIBLE_SCALE = 0.5f..3.0f

    private fun Float?.asScale(): Float? = this?.takeIf { it in PLAUSIBLE_SCALE }

    /** The theme named [themeName], as a `.kbtheme` document. Colours are resolved rather than
     *  copied raw, so the file is self-contained even for a theme whose colours were left to be
     *  derived. */
    fun encode(context: Context, themeName: String): String {
        val prefs = context.prefs()
        val stored = KeyboardTheme.readUserColors(prefs, themeName)
        val night = prefs.getString(Settings.PREF_THEME_COLORS_NIGHT, Defaults.PREF_THEME_COLORS_NIGHT) == themeName
        fun hex(colorName: String): String =
            "#%06X".format(0xFFFFFF and KeyboardTheme.determineUserColor(stored, context, colorName, night))

        val bundle = ThemeStore.get(context, themeName) ?: KbTheme()
        return json.encodeToString(
            Doc(
                schema = SCHEMA,
                name = themeName,
                mode = if (night) "dark" else "light",
                surfaces = Surfaces(
                    background = hex(KeyboardTheme.COLOR_BACKGROUND),
                    key = hex(KeyboardTheme.COLOR_KEYS),
                    functionalKey = hex(KeyboardTheme.COLOR_FUNCTIONAL_KEYS),
                ),
                text = TextColors(
                    keyLabel = hex(KeyboardTheme.COLOR_TEXT),
                    hint = hex(KeyboardTheme.COLOR_HINT_TEXT),
                ),
                accent = hex(KeyboardTheme.COLOR_ACCENT),
                shape = Shape(
                    keyRadius = bundle.shape.keyRadiusDp,
                    keyGap = bundle.shape.keyGapScale,
                    keyHeight = bundle.shape.keyboardHeightScale,
                ),
                motion = MotionSection(
                    profile = bundle.motion.profile,
                    duration = bundle.motion.durationMultiplier,
                ),
            )
        )
    }

    /**
     * Reads [jsonText] and stores it as a new theme, never replacing an existing one: the name is
     * made unique first, so importing the same file twice gives two themes rather than silently
     * overwriting the one already there.
     */
    fun decodeAndStore(context: Context, jsonText: String): ImportResult {
        val doc = runCatching { json.decodeFromString<Doc>(jsonText) }.getOrNull()
            ?: return ImportResult.Failed("not a readable .kbtheme file")
        if (doc.schema != SCHEMA) {
            return ImportResult.Failed("this file is version ${doc.schema}; this build reads version $SCHEMA")
        }

        val colors = runCatching { colorsOf(doc) }.getOrNull()
            ?: return ImportResult.Failed("a colour in the file is not a #RRGGBB value")

        val prefs = context.prefs()
        val name = KeyboardTheme.getUnusedThemeName(doc.name?.takeIf { it.isNotBlank() } ?: "imported theme", prefs)
        KeyboardTheme.writeUserColors(prefs, name, colors)
        ThemeStore.put(
            context, name,
            KbTheme(
                shape = ShapeTokens(
                    keyRadiusDp = doc.shape.keyRadius,
                    keyGapScale = doc.shape.keyGap.asScale(),
                    keyboardHeightScale = doc.shape.keyHeight.asScale(),
                ),
                motion = MotionTokens(
                    profile = doc.motion.profile,
                    durationMultiplier = doc.motion.duration,
                ),
            ),
        )
        return ImportResult.Ok(name)
    }

    /**
     * The ten colours upstream stores per theme name, from the six the file carries.
     *
     * The remaining four are derived exactly as the shipped presets derive them — the spacebar
     * matches the keys, suggestion text matches the label, spacebar text matches the hint, and the
     * gesture trail takes the accent — so an imported theme is as complete as a seeded one.
     * Throws if a colour string is not a colour, which the caller turns into a refusal.
     */
    private fun colorsOf(doc: Doc): List<ColorSetting> {
        val background = doc.surfaces.background?.toColorInt()
        val key = doc.surfaces.key?.toColorInt()
        val functional = doc.surfaces.functionalKey?.toColorInt()
        val label = doc.text.keyLabel?.toColorInt()
        val hint = doc.text.hint?.toColorInt()
        val accent = doc.accent?.toColorInt()
        return listOfNotNull(
            background?.let { ColorSetting(KeyboardTheme.COLOR_BACKGROUND, false, it) },
            key?.let { ColorSetting(KeyboardTheme.COLOR_KEYS, false, it) },
            functional?.let { ColorSetting(KeyboardTheme.COLOR_FUNCTIONAL_KEYS, false, it) },
            key?.let { ColorSetting(KeyboardTheme.COLOR_SPACEBAR, false, it) },
            label?.let { ColorSetting(KeyboardTheme.COLOR_TEXT, false, it) },
            hint?.let { ColorSetting(KeyboardTheme.COLOR_HINT_TEXT, false, it) },
            label?.let { ColorSetting(KeyboardTheme.COLOR_SUGGESTION_TEXT, false, it) },
            hint?.let { ColorSetting(KeyboardTheme.COLOR_SPACEBAR_TEXT, false, it) },
            accent?.let { ColorSetting(KeyboardTheme.COLOR_ACCENT, false, it) },
            accent?.let { ColorSetting(KeyboardTheme.COLOR_GESTURE, false, it) },
        )
    }
}
