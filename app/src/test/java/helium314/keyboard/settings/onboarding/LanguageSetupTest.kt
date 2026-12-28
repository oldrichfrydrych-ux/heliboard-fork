// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.onboarding

import helium314.keyboard.ShadowInputMethodManager2
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.common.LocaleUtils.constructLocale
import helium314.keyboard.latin.dictionary.DictionaryInfoUtils
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.SubtypeSettings
import helium314.keyboard.latin.utils.getSecondaryLocales
import helium314.keyboard.latin.utils.locale
import helium314.keyboard.latin.utils.prefs
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What first run has to sort out before the user's own languages suggest anything. */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowInputMethodManager2::class])
class LanguageSetupTest {
    private val ime = Robolectric.setupService(LatinIME::class.java)
    private val czech = "cs".constructLocale()

    @Before fun nothingEnabled() {
        ime.prefs().edit().putString(Settings.PREF_ADDITIONAL_SUBTYPES, "")
            .putString(Settings.PREF_ENABLED_SUBTYPES, "").commit()
        SubtypeSettings.reloadEnabledSubtypes(ime)
    }

    private fun enable(vararg languages: String) = languages.forEach {
        SubtypeSettings.addEnabledSubtype(
            ime.prefs(), SubtypeSettings.getResourceSubtypesForLocale(it.constructLocale()).first())
    }

    private fun importCzechDictionary() {
        val dir = File(assertNotNull(DictionaryInfoUtils.getCacheDirectoryForLocale(czech, ime)))
        File(dir, "main_" + DictionaryInfoUtils.USER_DICTIONARY_SUFFIX).writeText("a dictionary")
    }

    private fun secondaryOf(language: String): List<Locale> = getSecondaryLocales(
        SubtypeSettings.getEnabledSubtypes(false).single { it.locale().language == language }.extraValue)

    @Test fun aLanguageWithoutADictionaryIsNamedUntilOneIsImported() {
        enable("en-US", "cs")
        assertEquals(czech, LanguageSetup.withoutDictionary(ime))
        importCzechDictionary()
        assertNull(LanguageSetup.withoutDictionary(ime))
    }

    @Test fun englishAloneNeedsNoStep() {
        enable("en-US")
        assertFalse(LanguageSetup.isNeeded(ime))
    }

    @Test fun czechWithItsDictionaryStillGetsTheEnglishSwitchOnce() {
        enable("cs")
        importCzechDictionary()
        assertTrue(LanguageSetup.isNeeded(ime))
        LanguageSetup.setEnglishBeside(ime, assertNotNull(LanguageSetup.besideEnglish(ime)), true)
        assertFalse(LanguageSetup.isNeeded(ime))
    }

    @Test fun theSwitchMakesEnglishTheSecondLanguageAndTakesItBack() {
        enable("cs", "en-US")
        val before = SubtypeSettings.getEnabledSubtypes(false)

        LanguageSetup.setEnglishBeside(ime, assertNotNull(LanguageSetup.besideEnglish(ime)), true)
        assertEquals(listOf(Locale.US), secondaryOf("cs"))
        assertTrue(LanguageSetup.hasEnglishBeside(assertNotNull(LanguageSetup.besideEnglish(ime))))

        LanguageSetup.setEnglishBeside(ime, assertNotNull(LanguageSetup.besideEnglish(ime)), false)
        assertEquals(before, SubtypeSettings.getEnabledSubtypes(false))
    }

    /** A new install has no language enabled by name: the list follows the system. */
    @Test fun theSwitchHoldsForALanguageTakenFromTheSystem() {
        val fromSystem = SubtypeSettings.getEnabledSubtypes(true).map { it.locale() }
        val czechSubtype = SubtypeSettings.getResourceSubtypesForLocale(czech).first()
        assertTrue(SubtypeSettings.getEnabledSubtypes(false).isEmpty())

        LanguageSetup.setEnglishBeside(ime, czechSubtype, true)

        assertEquals(listOf(Locale.US), secondaryOf("cs"))
        assertTrue(SubtypeSettings.getEnabledSubtypes(false).map { it.locale() }.containsAll(fromSystem),
            "a language the system gave was lost")
    }

    @Test fun aSecondLanguageAlreadyChosenIsKept() {
        enable("cs")
        val plain = assertNotNull(LanguageSetup.besideEnglish(ime))
        LanguageSetup.setSecondary(ime, plain, listOf("sk".constructLocale()))
        LanguageSetup.setEnglishBeside(ime, assertNotNull(LanguageSetup.besideEnglish(ime)), true)
        assertEquals(listOf("sk".constructLocale(), Locale.US), secondaryOf("cs"))
        LanguageSetup.setEnglishBeside(ime, assertNotNull(LanguageSetup.besideEnglish(ime)), false)
        assertEquals(listOf("sk".constructLocale()), secondaryOf("cs"))
    }

    /** The two languages have to share a script, as in the language's own settings. */
    @Test fun aLanguageInAnotherScriptGetsNoSwitch() {
        enable("ru")
        assertNull(LanguageSetup.besideEnglish(ime))
    }

    @Test fun theLinkLeadsStraightToTheMainDictionary() {
        assertTrue(LanguageSetup.downloadLink(czech, ime).endsWith("/main_cs.dict"))
        assertTrue(LanguageSetup.downloadLink(Locale.US, ime).endsWith("/main_en_us.dict"))
    }
}
