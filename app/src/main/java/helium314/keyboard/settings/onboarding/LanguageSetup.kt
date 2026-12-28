// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.onboarding

import android.content.Context
import android.view.inputmethod.InputMethodSubtype
import helium314.keyboard.latin.common.Constants.Separators
import helium314.keyboard.latin.common.Constants.Subtype.ExtraValue
import helium314.keyboard.latin.common.Links
import helium314.keyboard.latin.dictionary.getDictionaryLocales
import helium314.keyboard.latin.dictionary.getKnownDictionariesForLocale
import helium314.keyboard.latin.settings.SettingsSubtype.Companion.toSettingsSubtype
import helium314.keyboard.latin.utils.ScriptUtils
import helium314.keyboard.latin.utils.ScriptUtils.script
import helium314.keyboard.latin.utils.SubtypeSettings
import helium314.keyboard.latin.utils.SubtypeUtilsAdditional
import helium314.keyboard.latin.utils.getSecondaryLocales
import helium314.keyboard.latin.utils.locale
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.settings.screens.dictsAvailable
import java.util.Locale

/**
 * What a new install has to sort out before the user's own languages suggest anything.
 *
 * The installed build carries English dictionaries only, and a language taken over from the system
 * passes no screen that would say its own is missing. Everything here can also be done in the
 * language settings; this is the part worth asking about once.
 */
internal object LanguageSetup {

    /** Whether there is anything to ask. An install with English alone, or restored, has nothing. */
    fun isNeeded(context: Context): Boolean =
        withoutDictionary(context) != null || besideEnglish(context)?.let { !hasEnglishBeside(it) } == true

    /** The first of the user's languages that has no dictionary, or null. */
    fun withoutDictionary(context: Context): Locale? =
        SubtypeSettings.getEnabledSubtypes(true).map { it.locale() }.firstOrNull { !dictsAvailable(it, context) }

    /** The language English can be written beside, or null: the first one that is not English and
     *  shares its script, which is what the language settings ask of a second language too. */
    fun besideEnglish(context: Context): InputMethodSubtype? {
        if (english(context) == null) return null
        return SubtypeSettings.getEnabledSubtypes(true).firstOrNull {
            it.locale().language != ENGLISH && it.locale().script() == ScriptUtils.SCRIPT_LATIN
        }
    }

    fun hasEnglishBeside(subtype: InputMethodSubtype): Boolean =
        getSecondaryLocales(subtype.extraValue).any { it.language == ENGLISH }

    fun setEnglishBeside(context: Context, subtype: InputMethodSubtype, on: Boolean) {
        val others = getSecondaryLocales(subtype.extraValue).filter { it.language != ENGLISH }
        setSecondary(context, subtype, if (on) others + listOfNotNull(english(context)) else others)
    }

    internal fun setSecondary(context: Context, subtype: InputMethodSubtype, locales: List<Locale>) {
        // Until a language is enabled by name the list follows the system, and a changed subtype
        // would replace nothing in it. Writing the list down first is what makes the change hold.
        if (SubtypeSettings.getEnabledSubtypes(false).isEmpty())
            SubtypeSettings.getEnabledSubtypes(true).toList()
                .forEach { SubtypeSettings.addEnabledSubtype(context.prefs(), it) }
        if (!SubtypeSettings.getEnabledSubtypes(false).contains(subtype))
            SubtypeSettings.addEnabledSubtype(context.prefs(), subtype)
        val from = subtype.toSettingsSubtype()
        val to = if (locales.isEmpty()) from.without(ExtraValue.SECONDARY_LOCALES)
            else from.with(ExtraValue.SECONDARY_LOCALES, locales.joinToString(Separators.KV) { it.toLanguageTag() })
        SubtypeUtilsAdditional.changeAdditionalSubtype(from, to, context)
    }

    /** The English that has a dictionary here, preferably the one the user or the system already uses. */
    private fun english(context: Context): Locale? {
        val available = getDictionaryLocales(context).filter { it.language == ENGLISH }
        val used = SubtypeSettings.getEnabledSubtypes(true).map { it.locale() } + SubtypeSettings.getSystemLocales()
        return used.firstOrNull { it in available } ?: Locale.US.takeIf { it in available } ?: available.firstOrNull()
    }

    /** Where [locale]'s main dictionary can be downloaded, or the list of all of them if none is known.
     *  Opened in the browser: the keyboard has no internet access of its own. */
    fun downloadLink(locale: Locale, context: Context): String {
        val main = getKnownDictionariesForLocale(locale, context).map { it.second }
            .filter { it.substringAfterLast('/').startsWith("main_") }
        // The user's own region first, then the tested ones before those marked experimental.
        val own = "main_${locale.toString().lowercase(Locale.ROOT)}.dict"
        return main.firstOrNull { it.endsWith("/$own") } ?: main.minByOrNull { "__" in it } ?: Links.DICTIONARY_URL
    }

    private const val ENGLISH = "en"
}
