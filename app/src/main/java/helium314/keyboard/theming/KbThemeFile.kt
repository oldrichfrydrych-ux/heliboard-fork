// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.theming

import android.content.Context
import android.content.SharedPreferences
import androidx.core.graphics.toColorInt
import helium314.keyboard.keyboard.ColorSetting
import helium314.keyboard.keyboard.KeyboardTheme
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.utils.prefs
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.EnumMap
import java.util.Locale

/**
 * A whole theme as one portable file: the colours upstream keeps per theme name, and the shape,
 * typography, background, motion and feedback tokens this fork adds.
 *
 * Unknown **keys** are ignored, so a file written by a later build still imports. An unknown
 * **schema** is refused outright, because a schema bump means something changed meaning rather
 * than merely being added. Nothing is written until the file has parsed, its schema has been
 * accepted, every colour in it has converted, and it has turned out to contain a theme at all —
 * so a refused file leaves both the colour store and [ThemeStore] untouched.
 *
 * `mode` is written for whoever reads the file, and is deliberately **not** read back: there is
 * nowhere to put it. Which slot a theme occupies is a property of this install, not of the theme,
 * and importing is not choosing — an imported theme is inert until it is picked.
 */
object KbThemeFile {
    const val SCHEMA = 1

    /**
     * What an import did.
     *
     * [NotOurFormat] and [Failed] are deliberately different answers. A caller that also
     * understands other formats may try them after [NotOurFormat], but must **stop** on [Failed]:
     * the file said it was a `.kbtheme` and was not a usable one, and letting a laxer decoder have
     * a go at it is how a refused file ends up half-read as something else. [Failed.reason] is
     * meant to be shown to the user.
     */
    sealed interface ImportResult {
        data class Ok(val themeName: String) : ImportResult
        data class Failed(val reason: String) : ImportResult
        data object NotOurFormat : ImportResult
    }

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
        prettyPrint = true
    }

    @Serializable
    private data class Surfaces(
        val background: String? = null,
        val key: String? = null,
        val functionalKey: String? = null,
        val spacebar: String? = null,
    )

    @Serializable
    private data class TextColors(
        val keyLabel: String? = null,
        val hint: String? = null,
        val suggestion: String? = null,
        val spacebar: String? = null,
    )

    /**
     * Every token the theme editor can set.
     *
     * The names say `Scale` where the value is a multiplier on upstream's per-style,
     * per-orientation defaults, which is most of them. The spec's example used `keyGap` and
     * `keyHeight` for what read as absolute dp from the prototype's CSS; those names are
     * deliberately not read, so such a file imports with its radius rather than with a 5x gap.
     * Only `keyRadius` is an absolute dp value, because that is what the token is.
     */
    @Serializable
    private data class Shape(
        val keyRadius: Float? = null,
        val keyGapScale: Float? = null,
        val keyHeightScale: Float? = null,
        val bottomRowScale: Float? = null,
        val bottomPaddingScale: Float? = null,
        val sidePaddingScale: Float? = null,
        val roundedStyle: Boolean? = null,
    )

    @Serializable
    private data class Typography(
        val labelScale: Float? = null,
        val labelBold: Boolean? = null,
        val hintScale: Float? = null,
        val hintCentered: Boolean? = null,
    )

    @Serializable
    private data class Background(
        val solid: Int? = null,
        val gradientFrom: Int? = null,
        val gradientTo: Int? = null,
    )

    @Serializable
    private data class MotionSection(val profile: String? = null, val duration: Float? = null)

    /** [pressedRadius] is in dp, like [Shape.keyRadius]. */
    @Serializable
    private data class Feedback(val pressedRadius: Float? = null, val lightStrength: Float? = null)

    @Serializable
    private data class Doc(
        val schema: Int = 0,
        val name: String? = null,
        val mode: String? = null,
        /** Upstream's own per-theme setting. 2 means the colours live in the all-colours store,
         *  and then [allColors] carries them instead of the ten named ones. */
        val moreColors: Int? = null,
        val surfaces: Surfaces = Surfaces(),
        val text: TextColors = TextColors(),
        val accent: String? = null,
        val gesture: String? = null,
        val allColors: Map<String, Int> = emptyMap(),
        val shape: Shape = Shape(),
        val typography: Typography = Typography(),
        val background: Background = Background(),
        val motion: MotionSection = MotionSection(),
        val feedback: Feedback = Feedback(),
    )

    /**
     * The window a multiplier has to fall in to be believed.
     *
     * A value outside it is treated as **unset** rather than clamped: an unset token falls through
     * to the built-in default, which is what null means everywhere else in this model, whereas
     * clamping would turn a valid-looking file into a visibly wrong keyboard.
     */
    private val PLAUSIBLE_SCALE = 0.5f..3.0f

    /**
     * Exactly what the format documents, and nothing else.
     *
     * `toColorInt` also accepts named colours like "red" and three-digit forms, which would make
     * the refusal message — promising #RRGGBB — untrue for half the strings it let through.
     */
    private val HEX_COLOR = Regex("^#(?:[0-9a-fA-F]{6}|[0-9a-fA-F]{8})$")

    /** Throws on anything the format does not document; the caller turns that into a refusal. */
    private fun String.asColor(): Int {
        require(HEX_COLOR.matches(this)) { "not a hex colour: $this" }
        return toColorInt()
    }

    /** Generous next to the editor's 0..24 slider, but it keeps a nonsense radius out. */
    private val PLAUSIBLE_RADIUS_DP = 0f..64f

    private fun Float?.inRange(range: ClosedFloatingPointRange<Float>): Float? =
        this?.takeIf { it in range }

    /**
     * The theme named [themeName], as a `.kbtheme` document.
     *
     * [night] says which slot is being exported, and the caller passes it rather than having it
     * inferred: a theme can sit in both slots or in neither, and it decides how an `auto` colour
     * is derived, so guessing it would quietly change the colours in the file.
     *
     * Colours are resolved rather than copied raw, so a theme whose colours were left to derive
     * still travels as concrete values — except for an all-colours theme, whose own store already
     * holds concrete values and is copied across whole.
     */
    fun encode(context: Context, themeName: String, night: Boolean): String {
        val prefs = context.prefs()
        val moreColors = KeyboardTheme.readUserMoreColors(prefs, themeName)
        val bundle = ThemeStore.get(context, themeName) ?: KbTheme()

        // Upstream draws a moreColors == 2 theme from a different store entirely, so exporting it
        // through the ten named colours would write a derived palette wearing this theme's name.
        val allColors = if (moreColors == 2) {
            KeyboardTheme.readUserAllColors(prefs, themeName, null).entries.associate { it.key.name to it.value }
        } else {
            emptyMap()
        }
        val stored = KeyboardTheme.readUserColors(prefs, themeName)
        // eight digits when the colour is not opaque: the colour picker can make a key
        // translucent, and masking alpha off here would quietly flatten it
        fun hex(colorName: String): String? {
            if (moreColors == 2) return null
            val color = KeyboardTheme.determineUserColor(stored, context, colorName, night)
            return if ((color ushr 24) == 0xFF) String.format(Locale.ROOT, "#%06X", 0xFFFFFF and color)
            else String.format(Locale.ROOT, "#%08X", color)
        }

        return json.encodeToString(
            Doc(
                schema = SCHEMA,
                name = themeName,
                mode = if (night) "dark" else "light",
                moreColors = moreColors,
                surfaces = Surfaces(
                    background = hex(KeyboardTheme.COLOR_BACKGROUND),
                    key = hex(KeyboardTheme.COLOR_KEYS),
                    functionalKey = hex(KeyboardTheme.COLOR_FUNCTIONAL_KEYS),
                    spacebar = hex(KeyboardTheme.COLOR_SPACEBAR),
                ),
                text = TextColors(
                    keyLabel = hex(KeyboardTheme.COLOR_TEXT),
                    hint = hex(KeyboardTheme.COLOR_HINT_TEXT),
                    suggestion = hex(KeyboardTheme.COLOR_SUGGESTION_TEXT),
                    spacebar = hex(KeyboardTheme.COLOR_SPACEBAR_TEXT),
                ),
                accent = hex(KeyboardTheme.COLOR_ACCENT),
                gesture = hex(KeyboardTheme.COLOR_GESTURE),
                allColors = allColors,
                shape = Shape(
                    keyRadius = bundle.shape.keyRadiusDp,
                    keyGapScale = bundle.shape.keyGapScale,
                    keyHeightScale = bundle.shape.keyboardHeightScale,
                    bottomRowScale = bundle.shape.bottomRowScale,
                    bottomPaddingScale = bundle.shape.bottomPaddingScale,
                    sidePaddingScale = bundle.shape.sidePaddingScale,
                    roundedStyle = bundle.shape.roundedStyle,
                ),
                typography = Typography(
                    labelScale = bundle.typography.labelScale,
                    labelBold = bundle.typography.labelBold,
                    hintScale = bundle.typography.hintScale,
                    hintCentered = bundle.typography.hintCentered,
                ),
                background = Background(
                    solid = bundle.background.solid,
                    gradientFrom = bundle.background.gradientFrom,
                    gradientTo = bundle.background.gradientTo,
                ),
                motion = MotionSection(
                    profile = bundle.motion.profile,
                    duration = bundle.motion.durationMultiplier,
                ),
                feedback = Feedback(
                    pressedRadius = bundle.feedback.pressedRadiusDp,
                    lightStrength = bundle.feedback.lightStrength,
                ),
            )
        )
    }

    /**
     * Reads [jsonText] and stores it as a new theme, never replacing an existing one: the name is
     * made unique before anything is written, so importing the same file twice gives two themes.
     */
    fun decodeAndStore(context: Context, jsonText: String): ImportResult {
        val doc = runCatching { json.decodeFromString<Doc>(jsonText) }.getOrNull()
            ?: return ImportResult.NotOurFormat
        // no schema key at all: this is somebody else's file, not a broken one of ours
        if (doc.schema == 0) return ImportResult.NotOurFormat
        if (doc.schema != SCHEMA) {
            return ImportResult.Failed(
                context.getString(R.string.theming_import_wrong_version, doc.schema, SCHEMA)
            )
        }
        if (!doc.hasPayload()) {
            return ImportResult.Failed(context.getString(R.string.theming_import_no_theme))
        }
        val colors = runCatching { colorsOf(doc) }.getOrNull()
            ?: return ImportResult.Failed(context.getString(R.string.theming_import_bad_colour))

        // every failure is behind us; from here nothing can throw and leave half a theme
        val prefs = context.prefs()
        val name = unusedName(doc.name?.takeIf { it.isNotBlank() } ?: "imported theme", context, prefs)
        if (doc.allColors.isNotEmpty()) {
            val map = EnumMap<ColorType, Int>(ColorType::class.java)
            doc.allColors.forEach { (key, value) ->
                // an unknown ColorType is a colour this build does not have; skip it rather than
                // refusing the file, the same way unknown keys are ignored
                runCatching { ColorType.valueOf(key) }.getOrNull()?.let { map[it] = value }
            }
            KeyboardTheme.writeUserAllColors(prefs, name, map)
            KeyboardTheme.writeUserMoreColors(prefs, name, 2)
        } else {
            KeyboardTheme.writeUserColors(prefs, name, colors)
            doc.moreColors?.takeIf { it != 2 }?.let { KeyboardTheme.writeUserMoreColors(prefs, name, it) }
        }
        ThemeStore.put(context, name, bundleOf(doc))
        return ImportResult.Ok(name)
    }

    /**
     * A name no stored theme is using.
     *
     * `KeyboardTheme.getUnusedThemeName` scans only the three colour prefixes, so a bundle left
     * behind in [ThemeStore] without a colour entry of its own would be overwritten by an import
     * that happened to share its name — against the promise that an import replaces nothing.
     */
    private fun unusedName(initial: String, context: Context, prefs: SharedPreferences): String {
        var candidate = KeyboardTheme.getUnusedThemeName(initial, prefs)
        var suffix = 2
        while (ThemeStore.get(context, candidate) != null) {
            candidate = KeyboardTheme.getUnusedThemeName("$initial $suffix", prefs)
            suffix++
        }
        return candidate
    }

    /** Whether the document contains a theme at all, rather than merely carrying `schema: 1`. */
    private fun Doc.hasPayload(): Boolean =
        surfaces != Surfaces() || text != TextColors() || accent != null || gesture != null ||
            allColors.isNotEmpty() || shape != Shape() || typography != Typography() ||
            background != Background() || motion != MotionSection() || feedback != Feedback()

    private fun bundleOf(doc: Doc) = KbTheme(
        shape = ShapeTokens(
            keyRadiusDp = doc.shape.keyRadius.inRange(PLAUSIBLE_RADIUS_DP),
            keyGapScale = doc.shape.keyGapScale.inRange(PLAUSIBLE_SCALE),
            keyboardHeightScale = doc.shape.keyHeightScale.inRange(PLAUSIBLE_SCALE),
            bottomRowScale = doc.shape.bottomRowScale.inRange(PLAUSIBLE_SCALE),
            bottomPaddingScale = doc.shape.bottomPaddingScale.inRange(PLAUSIBLE_SCALE),
            sidePaddingScale = doc.shape.sidePaddingScale.inRange(PLAUSIBLE_SCALE),
            roundedStyle = doc.shape.roundedStyle,
        ),
        typography = TypographyTokens(
            labelScale = doc.typography.labelScale.inRange(PLAUSIBLE_SCALE),
            labelBold = doc.typography.labelBold,
            hintScale = doc.typography.hintScale.inRange(PLAUSIBLE_SCALE),
            hintCentered = doc.typography.hintCentered,
        ),
        background = BackgroundTokens(
            solid = doc.background.solid,
            gradientFrom = doc.background.gradientFrom,
            gradientTo = doc.background.gradientTo,
        ),
        motion = MotionTokens(
            profile = doc.motion.profile,
            durationMultiplier = doc.motion.duration,
        ),
        feedback = FeedbackTokens(
            pressedRadiusDp = doc.feedback.pressedRadius.inRange(PLAUSIBLE_RADIUS_DP),
            lightStrength = doc.feedback.lightStrength.inRange(0f..1f),
        ),
    )

    /**
     * The ten colours upstream stores per theme name.
     *
     * Files written before the format carried all ten have only six. The other four are then
     * derived exactly as the shipped presets derive them — the spacebar matches the keys,
     * suggestion text matches the label, spacebar text matches the hint, and the gesture trail
     * takes the accent — so an imported theme is as complete as a seeded one.
     * Throws if a colour string is not a colour, which the caller turns into a refusal.
     */
    private fun colorsOf(doc: Doc): List<ColorSetting> {
        val background = doc.surfaces.background?.asColor()
        val key = doc.surfaces.key?.asColor()
        val functional = doc.surfaces.functionalKey?.asColor()
        val label = doc.text.keyLabel?.asColor()
        val hint = doc.text.hint?.asColor()
        val accent = doc.accent?.asColor()
        val spacebar = doc.surfaces.spacebar?.asColor() ?: key
        val suggestion = doc.text.suggestion?.asColor() ?: label
        val spacebarText = doc.text.spacebar?.asColor() ?: hint
        val gesture = doc.gesture?.asColor() ?: accent
        return listOfNotNull(
            background?.let { ColorSetting(KeyboardTheme.COLOR_BACKGROUND, false, it) },
            key?.let { ColorSetting(KeyboardTheme.COLOR_KEYS, false, it) },
            functional?.let { ColorSetting(KeyboardTheme.COLOR_FUNCTIONAL_KEYS, false, it) },
            spacebar?.let { ColorSetting(KeyboardTheme.COLOR_SPACEBAR, false, it) },
            label?.let { ColorSetting(KeyboardTheme.COLOR_TEXT, false, it) },
            hint?.let { ColorSetting(KeyboardTheme.COLOR_HINT_TEXT, false, it) },
            suggestion?.let { ColorSetting(KeyboardTheme.COLOR_SUGGESTION_TEXT, false, it) },
            spacebarText?.let { ColorSetting(KeyboardTheme.COLOR_SPACEBAR_TEXT, false, it) },
            accent?.let { ColorSetting(KeyboardTheme.COLOR_ACCENT, false, it) },
            gesture?.let { ColorSetting(KeyboardTheme.COLOR_GESTURE, false, it) },
        )
    }
}
