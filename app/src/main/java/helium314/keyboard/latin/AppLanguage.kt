// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin

import android.annotation.SuppressLint
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList

/**
 * The keyboard in the language that was chosen for this app alone in the system's settings.
 *
 * Android gives that language to the app's screens, but a keyboard gets its resources from the
 * window it is shown in, and those are in the language of the phone. The application context is no
 * help either: it has the chosen language only if a screen of the app has been open in the process.
 * So the system is asked, which takes a call to another process, and only when told to by [refresh].
 */
class AppLanguage(private val chosen: (Context) -> LocaleList = ::chosenInSystem) {
    private var languages: LocaleList? = null
    private var translated: Resources? = null
    private var madeFor: Configuration? = null

    /** The choice may have changed since the last time. */
    fun refresh(keyboard: Context) {
        languages = chosen(keyboard)
    }

    /** What [keyboard] should take its texts from, where [own] are the resources Android gave it. */
    @SuppressLint("AppBundleLocaleChanges") // for app bundles, which leave languages out; this is one APK with all
    fun resources(keyboard: Context, own: Resources): Resources {
        if (languages == null) {
            if (keyboard.applicationContext == null) return own
            languages = LocaleList.getEmptyLocaleList() // asking may itself need resources
            refresh(keyboard)
        }
        val wanted = languages?.takeUnless { it.isEmpty }?.get(0) ?: return own
        val phone = own.configuration.locales
        if (wanted == phone[0]) return own
        val configuration = Configuration(own.configuration)
        configuration.setLocales(LocaleList(wanted, *Array(phone.size()) { phone[it] }.filter { it != wanted }.toTypedArray()))
        // The keyboard is built again whenever its resources are others, so they stay while they can.
        translated?.let { if (madeFor?.diff(configuration) == 0) return it }
        return keyboard.createConfigurationContext(configuration).resources.also {
            translated = it
            madeFor = configuration
        }
    }
}

private fun chosenInSystem(context: Context): LocaleList {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return LocaleList.getEmptyLocaleList()
    return context.getSystemService(LocaleManager::class.java)?.applicationLocales ?: LocaleList.getEmptyLocaleList()
}
