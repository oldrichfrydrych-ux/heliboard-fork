// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.theming

import android.content.Context
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.keyboard.ColorSetting
import helium314.keyboard.keyboard.KeyboardTheme
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.prefs
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.EnumMap
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class KbThemeFileTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    /** Robolectric does not reset HeliBoard's SharedPreferences between test methods. */
    @BeforeTest fun clearThemes() {
        val prefs = context.prefs()
        prefs.edit {
            prefs.all.keys
                .filter {
                    it.startsWith("theme_bundle_") ||
                        it.startsWith(Settings.PREF_USER_COLORS_PREFIX) ||
                        it.startsWith(Settings.PREF_USER_ALL_COLORS_PREFIX) ||
                        it.startsWith(Settings.PREF_USER_MORE_COLORS_PREFIX) ||
                        it == Settings.PREF_THEME_COLORS ||
                        it == Settings.PREF_THEME_COLORS_NIGHT
                }
                .forEach { remove(it) }
        }
    }

    private val specExample = """
        {"schema":1,"name":"Soft Lavender","mode":"light",
         "surfaces":{"background":"#ECE9F5","key":"#FFFFFF","functionalKey":"#DCD7EC"},
         "text":{"keyLabel":"#1F1B3A","hint":"#5D5875"},
         "accent":"#CFC7FF",
         "shape":{"keyRadius":12,"keyGapScale":1.15,"keyHeightScale":0.95},
         "motion":{"profile":"soft","duration":1.0}}
    """.trimIndent()

    private fun okName(json: String): String {
        val result = KbThemeFile.decodeAndStore(context, json)
        assertTrue(result is KbThemeFile.ImportResult.Ok, "expected Ok, got $result")
        return result.themeName
    }

    private fun failure(json: String): KbThemeFile.ImportResult.Failed {
        val result = KbThemeFile.decodeAndStore(context, json)
        assertTrue(result is KbThemeFile.ImportResult.Failed, "expected Failed, got $result")
        return result
    }

    @Test fun theSpecsExampleImports() {
        val shape = ThemeStore.get(context, okName(specExample))?.shape
        assertEquals(12f, shape?.keyRadiusDp)
        assertEquals(1.15f, shape?.keyGapScale)
        assertEquals(0.95f, shape?.keyHeightScale())
    }

    private fun ShapeTokens.keyHeightScale() = keyboardHeightScale

    /**
     * The gap and height tokens are multipliers on upstream's per-style, per-orientation defaults,
     * so the file's key names say `Scale` outright. The spec's own example wrote `keyGap: 5` and
     * `keyHeight: 50`, which are absolute dp from the prototype's CSS; those names are not read,
     * so such a file imports with its radius and nothing silently misapplied as a 5x gap.
     */
    @Test fun theSpecsAbsoluteGapAndHeightNamesAreNotRead() {
        val json = specExample.replace("\"keyGapScale\":1.15,\"keyHeightScale\":0.95", "\"keyGap\":5,\"keyHeight\":50")
        val shape = ThemeStore.get(context, okName(json))?.shape
        assertEquals(12f, shape?.keyRadiusDp)
        assertNull(shape?.keyGapScale)
        assertNull(shape?.keyboardHeightScale)
    }

    @Test fun animplausibleScaleImportsAsUnsetRatherThanClamped() {
        val json = specExample.replace("\"keyGapScale\":1.15", "\"keyGapScale\":5")
        assertNull(ThemeStore.get(context, okName(json))?.shape?.keyGapScale)
    }

    @Test fun anAbsurdRadiusImportsAsUnset() {
        val json = specExample.replace("\"keyRadius\":12", "\"keyRadius\":100000")
        assertNull(ThemeStore.get(context, okName(json))?.shape?.keyRadiusDp)
    }

    /** Everything the theme editor can set has to survive the trip, because the export button
     *  tells the user the whole theme is being copied. */
    @Test fun everyTokenTheEditorSetsRoundTrips() {
        val original = KbTheme(
            shape = ShapeTokens(
                keyRadiusDp = 9f, keyGapScale = 1.2f, keyboardHeightScale = 1.1f,
                bottomRowScale = 0.9f, bottomPaddingScale = 1.3f, sidePaddingScale = 0.8f,
            ),
            typography = TypographyTokens(labelScale = 1.3f, hintScale = 0.8f, hintCentered = false),
            background = BackgroundTokens(gradientFrom = 0xFF102030.toInt(), gradientTo = 0xFF405060.toInt()),
            motion = MotionTokens(profile = "standard", durationMultiplier = 1.5f),
        )
        ThemeStore.put(context, "T", original)
        KeyboardTheme.writeUserColors(context.prefs(), "T", emptyList())
        val restored = ThemeStore.get(context, okName(KbThemeFile.encode(context, "T", night = false)))
        assertEquals(original.shape, restored?.shape)
        assertEquals(original.typography, restored?.typography)
        assertEquals(original.background, restored?.background)
        assertEquals(original.motion, restored?.motion)
    }

    /**
     * A theme whose colours live in the "all colours" store is drawn from a different place
     * entirely — `readUserAllColors`, with `moreColors == 2` — which is how a pasted community
     * colour theme arrives. Exporting one through the ten named colours would write a generic
     * derived palette wearing that theme's name: a file that looks valid and is wrong.
     */
    @Test fun anAllColoursThemeRoundTripsThroughItsOwnStore() {
        val prefs = context.prefs()
        val map = EnumMap<ColorType, Int>(ColorType::class.java).apply {
            put(ColorType.KEY_BACKGROUND, 0xFF123456.toInt())
            put(ColorType.KEY_TEXT, 0xFFABCDEF.toInt())
        }
        KeyboardTheme.writeUserAllColors(prefs, "All", map)
        KeyboardTheme.writeUserMoreColors(prefs, "All", 2)

        val name = okName(KbThemeFile.encode(context, "All", night = false))
        assertEquals(2, KeyboardTheme.readUserMoreColors(prefs, name))
        val restored = KeyboardTheme.readUserAllColors(prefs, name, null)
        assertEquals(0xFF123456.toInt(), restored[ColorType.KEY_BACKGROUND])
        assertEquals(0xFFABCDEF.toInt(), restored[ColorType.KEY_TEXT])
    }

    @Test fun aNewerSchemaIsRefusedNotHalfApplied() {
        val before = ThemeStore.names(context)
        val failed = failure(specExample.replace("\"schema\":1", "\"schema\":2"))
        assertTrue(failed.reason.contains("2"), "the reason should name the version: ${failed.reason}")
        assertEquals(before, ThemeStore.names(context))
    }

    /** The other half of the atomicity promise: a colour that is not a colour throws while being
     *  parsed, and that must happen before anything is stored. */
    @Test fun aMalformedColourIsRefusedWithNothingWritten() {
        val before = ThemeStore.names(context)
        val colourKeys = context.prefs().all.keys.filter { it.startsWith(Settings.PREF_USER_COLORS_PREFIX) }
        failure(specExample.replace("#ECE9F5", "not-a-colour"))
        assertEquals(before, ThemeStore.names(context))
        assertEquals(colourKeys, context.prefs().all.keys.filter { it.startsWith(Settings.PREF_USER_COLORS_PREFIX) })
    }

    /** Importing is not choosing. Neither slot may move. */
    @Test fun importingDoesNotTouchTheActiveSlots() {
        context.prefs().edit {
            putString(Settings.PREF_THEME_COLORS, "day-before")
            putString(Settings.PREF_THEME_COLORS_NIGHT, "night-before")
        }
        okName(specExample)
        assertEquals("day-before", context.prefs().getString(Settings.PREF_THEME_COLORS, null))
        assertEquals("night-before", context.prefs().getString(Settings.PREF_THEME_COLORS_NIGHT, null))
    }

    /** Any JSON object carrying `schema: 1` would otherwise become a blank theme with a
     *  confusing name, and the user would be told the import worked. */
    @Test fun aFileWithNoThemeInItIsRefused() {
        val before = ThemeStore.names(context)
        failure("""{"schema":1,"name":"some unrelated config"}""")
        assertEquals(before, ThemeStore.names(context))
    }

    @Test fun unknownKeysAreIgnored() {
        val json = specExample.replace("\"mode\":\"light\"", "\"mode\":\"light\",\"future\":{\"x\":1}")
        assertTrue(KbThemeFile.decodeAndStore(context, json) is KbThemeFile.ImportResult.Ok)
    }

    /**
     * Malformed JSON, and valid JSON with no `schema` key, are **not** our format rather than a
     * broken file of ours — the caller may go on to try the colours-only formats. A file that
     * does claim a schema and is unusable must stop it, or a laxer decoder half-reads it.
     */
    @Test fun somebodyElsesFileIsNotOurFormatRatherThanAFailure() {
        assertEquals(KbThemeFile.ImportResult.NotOurFormat, KbThemeFile.decodeAndStore(context, "{nope"))
        assertEquals(
            KbThemeFile.ImportResult.NotOurFormat,
            KbThemeFile.decodeAndStore(context, """{"moreColors":2,"colors":{}}"""),
        )
    }

    @Test fun aFileClaimingAFutureSchemaStopsTheCaller() {
        val result = KbThemeFile.decodeAndStore(context, """{"schema":9,"accent":"#FFFFFF"}""")
        assertTrue(result is KbThemeFile.ImportResult.Failed, "expected Failed, got $result")
    }


    /**
     * The three refusal reasons live in strings.xml now, and [KbThemeFile.ImportResult.Failed]
     * says its reason is meant to be shown to the user. A missing or mis-formatted string resource
     * does not fail to compile: it surfaces as a literal "%1$d", or as a crash, in front of
     * whoever was importing a theme.
     */
    @Test fun everyRefusalReasonIsASentenceAndNotATemplate() {
        val reasons = listOf(
            failure("""{"schema":9,"accent":"#FFFFFF"}""").reason,
            failure("""{"schema":${KbThemeFile.SCHEMA}}""").reason,
            failure(specExample.replace("#ECE9F5", "red")).reason,
        )
        reasons.forEach { reason ->
            assertTrue(reason.isNotBlank(), "a refusal came back with no reason at all")
            assertFalse(reason.contains('%'), "unformatted placeholder left in \"$reason\"")
        }
        assertEquals(reasons.distinct().size, reasons.size, "two refusals give the same reason")
    }

    /** The only one of the three that takes arguments, so the only one a positional-argument slip
     *  can quietly reorder. */
    @Test fun theVersionRefusalNamesTheFilesVersionAndThisBuilds() {
        val reason = failure("""{"schema":9,"accent":"#FFFFFF"}""").reason
        assertTrue(reason.contains("9"), "the file's version is missing from \"$reason\"")
        assertTrue(
            reason.contains(KbThemeFile.SCHEMA.toString()),
            "this build's version is missing from \"$reason\"",
        )
    }

    @Test fun importingTwiceDoesNotOverwriteTheFirst() {
        val a = okName(specExample)
        val b = okName(specExample)
        assertNotEquals(a, b)
        assertNotNull(ThemeStore.get(context, a))
    }

    /**
     * `toColorInt` accepts named colours like "red", so the refusal message — which promises
     * #RRGGBB — would have been a lie for half the strings it let through. A format should accept
     * exactly what it documents.
     */
    @Test fun aColourThatIsNotHexIsRefused() {
        failure(specExample.replace("#ECE9F5", "red"))
        failure(specExample.replace("#ECE9F5", "#ABC"))
        failure(specExample.replace("#ECE9F5", "#GGGGGG"))
    }

    /** Eight digits are accepted and kept: the colour picker can make a key translucent, and
     *  masking alpha off on export would quietly flatten it. */
    @Test fun alphaSurvivesTheRoundTrip() {
        val translucent = 0x80123456.toInt()
        KeyboardTheme.writeUserColors(
            context.prefs(), "T",
            listOf(ColorSetting(KeyboardTheme.COLOR_KEYS, false, translucent)),
        )
        val encoded = KbThemeFile.encode(context, "T", night = false)
        assertTrue(encoded.contains("#80123456"), encoded)
        val name = okName(encoded)
        val restored = KeyboardTheme.readUserColors(context.prefs(), name)
            .firstOrNull { it.name == KeyboardTheme.COLOR_KEYS }
        assertEquals(translucent, restored?.color)
    }

    /**
     * `getUnusedThemeName` scans only the colour prefixes, so a bundle left behind without a
     * colour entry would be overwritten by an import that happened to share its name — against
     * the promise that an import never replaces anything.
     */
    @Test fun anOrphanedBundleIsNotOverwritten() {
        ThemeStore.put(context, "Soft Lavender", KbTheme(shape = ShapeTokens(keyRadiusDp = 3f)))
        val name = okName(specExample) // its name is "Soft Lavender"
        assertNotEquals("Soft Lavender", name)
        assertEquals(3f, ThemeStore.get(context, "Soft Lavender")?.shape?.keyRadiusDp)
    }

    @Test fun theImportedColoursReachUpstreamsStore() {
        val colors = KeyboardTheme.readUserColors(context.prefs(), okName(specExample))
        val background = colors.firstOrNull { it.name == KeyboardTheme.COLOR_BACKGROUND }
        assertEquals(0xFFECE9F5.toInt(), background?.color)
    }

    private val allTenColours = listOf(
        KeyboardTheme.COLOR_BACKGROUND, KeyboardTheme.COLOR_KEYS, KeyboardTheme.COLOR_FUNCTIONAL_KEYS,
        KeyboardTheme.COLOR_SPACEBAR, KeyboardTheme.COLOR_TEXT, KeyboardTheme.COLOR_HINT_TEXT,
        KeyboardTheme.COLOR_SUGGESTION_TEXT, KeyboardTheme.COLOR_SPACEBAR_TEXT,
        KeyboardTheme.COLOR_ACCENT, KeyboardTheme.COLOR_GESTURE,
    )

    private fun coloursOf(name: String): Map<String, String> {
        val stored = KeyboardTheme.readUserColors(context.prefs(), name)
        return allTenColours.associateWith {
            "#%08X".format(KeyboardTheme.determineUserColor(stored, context, it, false))
        }
    }

    /** The spacebar, its text, the suggestions and the gesture trail used to be left out of the file
     *  and derived on import, so seventeen of the twenty shipped themes came back looking different. */
    @Test fun everyShippedThemeKeepsAllItsColoursAndTokens() {
        ShippedThemes.resetAll(context)
        val changed = ShippedThemes.names.mapNotNull { name ->
            val copy = okName(KbThemeFile.encode(context, name, night = false))
            assertEquals(ThemeStore.get(context, name), ThemeStore.get(context, copy), name)
            val before = coloursOf(name)
            val after = coloursOf(copy)
            val lost = allTenColours.filter { before[it] != after[it] }
            if (lost.isEmpty()) null else "$name: $lost"
        }
        assertEquals(emptyList(), changed)
    }

    /** Files written before those four colours were in the format have to keep importing as they did. */
    @Test fun aFileWithoutTheFourLaterColoursStillDerivesThem() {
        val colours = coloursOf(okName(specExample))
        assertEquals("#FFFFFFFF", colours[KeyboardTheme.COLOR_SPACEBAR])
        assertEquals("#FF5D5875", colours[KeyboardTheme.COLOR_SPACEBAR_TEXT])
        assertEquals("#FF1F1B3A", colours[KeyboardTheme.COLOR_SUGGESTION_TEXT])
        assertEquals("#FFCFC7FF", colours[KeyboardTheme.COLOR_GESTURE])
    }

    @Test fun aMalformedLaterColourIsRefusedWithNothingWritten() {
        val before = context.prefs().all
        listOf(
            """{"schema":1,"accent":"#CFC7FF","surfaces":{"spacebar":"red"}}""",
            """{"schema":1,"accent":"#CFC7FF","text":{"spacebar":"red"}}""",
            """{"schema":1,"accent":"#CFC7FF","text":{"suggestion":"red"}}""",
            """{"schema":1,"accent":"#CFC7FF","gesture":"red"}""",
        ).forEach { failure(it) }
        assertEquals(before, context.prefs().all)
    }

    @Test fun aFileWithOnlyAGestureColourIsATheme() {
        val colours = coloursOf(okName("""{"schema":1,"gesture":"#6B5CE7"}"""))
        assertEquals("#FF6B5CE7", colours[KeyboardTheme.COLOR_GESTURE])
    }

    /**
     * A border width needs a border colour, and the token model deliberately holds no colour, so
     * the token came out rather than being finished. Files written while it existed must still
     * import: the reader has `ignoreUnknownKeys`, and this is what pins that.
     */
    @Test fun aFileStillCarryingBorderWidthImportsWithoutIt() {
        val json = specExample.replace("\"keyRadius\":12", "\"keyRadius\":12,\"borderWidthDp\":2")
        val shape = ThemeStore.get(context, okName(json))?.shape
        assertEquals(12f, shape?.keyRadiusDp)
        assertEquals(1.15f, shape?.keyGapScale)
    }

    /** `night` decides how an auto colour is derived, so the caller passes which slot it is
     *  exporting rather than having it guessed from slot assignment — a theme can sit in both
     *  slots, or neither. */
    @Test fun encodeTakesTheSlotFromItsCaller() {
        KeyboardTheme.writeUserColors(context.prefs(), "T", emptyList())
        val light = KbThemeFile.encode(context, "T", night = false)
        val dark = KbThemeFile.encode(context, "T", night = true)
        assertTrue(light.contains("\"mode\": \"light\""), light)
        assertTrue(dark.contains("\"mode\": \"dark\""), dark)
    }

    /** The shape a key takes while pressed (E1). */
    @Test fun thePressedShapeSurvivesTheRoundTrip() {
        ThemeStore.put(context, "pressed", KbTheme(feedback = FeedbackTokens(pressedRadiusDp = 2f, lightStrength = 0.3f)))
        val name = okName(KbThemeFile.encode(context, "pressed", night = false))
        assertEquals(2f, ThemeStore.get(context, name)?.feedback?.pressedRadiusDp)
        assertEquals(0.3f, ThemeStore.get(context, name)?.feedback?.lightStrength)
    }

    @Test fun aThemeWithoutAPressedShapeStaysWithoutOne() {
        ThemeStore.put(context, "plain", KbTheme(shape = ShapeTokens(keyRadiusDp = 12f)))
        val name = okName(KbThemeFile.encode(context, "plain", night = false))
        assertEquals(KbTheme(shape = ShapeTokens(keyRadiusDp = 12f)), ThemeStore.get(context, name))
    }

    @Test fun anImplausiblePressedShapeIsUnset() {
        val name = okName("""{"schema":1,"accent":"#CFC7FF","feedback":{"pressedRadius":900,"lightStrength":3}}""")
        assertNull(ThemeStore.get(context, name)?.feedback?.pressedRadiusDp)
        assertNull(ThemeStore.get(context, name)?.feedback?.lightStrength)
    }

    @Test fun aFileWithOnlyAPressedShapeIsATheme() {
        val name = okName("""{"schema":1,"feedback":{"pressedRadius":24}}""")
        assertEquals(24f, ThemeStore.get(context, name)?.feedback?.pressedRadiusDp)
    }
}
