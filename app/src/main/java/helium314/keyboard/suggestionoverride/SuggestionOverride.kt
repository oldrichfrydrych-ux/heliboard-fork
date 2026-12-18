// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.suggestionoverride

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import helium314.keyboard.latin.utils.prefs

/**
 * Which apps may have the suggestion strip forced on them.
 *
 * A field that sets [android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS] gets no suggestions:
 * `InputAttributes` reads the flag and clears `mShouldShowSuggestions`. That is usually right --
 * the flag marks a licence key, a voucher code, a field whose contents are not words -- but some
 * apps set it on fields that hold ordinary language, because they run a completion dropdown of
 * their own. The station boxes in IDOS are the case this was written for.
 *
 * Upstream's answer is one global switch, `PREF_ALWAYS_SHOW_SUGGESTIONS`, whose own summary says it
 * *may cause issues*. The reason is in `RichInputConnection.setComposingText`, which bothers to
 * check that composing text was actually set **only** for fields that decline suggestions, because
 * such fields rewrite it underneath the keyboard. One switch for every app buys IDOS at the price
 * of every real licence-key box on the phone, so this names the apps instead.
 *
 * **The decision is not made by rewriting the input type.** Clearing the flag in `InputAttributes`
 * would change what every other reader of `mInputType` sees -- the composing-text check above
 * included -- and would quietly extend auto-capitalisation into these fields, since
 * [helium314.keyboard.autocaps.AutoCapsOverride] skips fields carrying the flag. Instead this feeds
 * `SettingsValues.mOverrideShowingSuggestions`, the override path upstream already has, which keeps
 * `mMayOverrideShowingSuggestions` as its gate. Password and non-text fields are therefore still
 * never overridden, however the list reads.
 */
object SuggestionOverride {
    /** Package names, comma-joined, as `GestureDataGatheringSettings` stores its app exclusions. */
    const val PREF_FORCED_APPS = "suggestion_override_apps"

    /**
     * Whether [packageName] is one of [forcedApps].
     *
     * Takes plain data rather than [SharedPreferences] so the JVM test needs no Android, the same
     * trade [helium314.keyboard.autocaps.AutoCapsOverride.widen] makes. Membership, never a
     * substring match: `cz.mafra.jizdnirady` must not carry `cz.mafra.jizdnirady.pro` with it. A
     * null package is the no-editor-info case, and blank is what a stale `",,"` splits into;
     * neither may match anything.
     */
    fun isForced(forcedApps: Collection<String>, packageName: String?): Boolean =
        !packageName.isNullOrBlank() && packageName in forcedApps

    /** `@JvmStatic` because the caller is `SettingsValues.java`. */
    @JvmStatic
    fun forcedForApp(prefs: SharedPreferences, packageName: String?): Boolean =
        isForced(forcedApps(prefs), packageName)

    /**
     * The stored list.
     *
     * Deliberately not memoised, unlike `GestureDataGatheringSettings.getAppExclusions`: this is
     * read once per field focus, and a cache would have to be invalidated from the settings UI.
     */
    fun forcedApps(prefs: SharedPreferences): Collection<String> =
        (prefs.getString(PREF_FORCED_APPS, "") ?: "")
            .split(",")
            .filterNot { it.isBlank() }
            .toHashSet()

    fun setForcedApps(context: Context, apps: Collection<String>) {
        context.prefs().edit { putString(PREF_FORCED_APPS, apps.joinToString(",")) }
    }

    /**
     * The app last typed in, so the picker can offer it without the user knowing package names.
     *
     * A field, not a preference. `Settings.reloadOnChanged` returns true for any key off its short
     * list, so storing this would reload every setting on every focus change -- and the write would
     * happen inside the `SettingsValues` constructor that the reload path itself calls while
     * holding `mSettingsValuesLock`. The settings UI and the IME share one process (the manifest
     * declares no `android:process`), so a field reaches both; after a process restart the picker
     * simply has nothing to offer, which is the right way for this to fail.
     *
     * [ownPackageName] is the keyboard's own package: typing into the settings screen's search box
     * should not make the keyboard the app it offers.
     */
    @JvmStatic
    fun rememberApp(packageName: String?, ownPackageName: String) {
        if (packageName.isNullOrBlank() || packageName == ownPackageName) return
        lastApp = packageName
    }

    @Volatile
    var lastApp: String? = null
        private set
}
