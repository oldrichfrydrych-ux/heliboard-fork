// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.theming

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import helium314.keyboard.latin.utils.prefs
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.concurrent.ConcurrentHashMap

/**
 * Stores one [KbTheme] per theme name, as JSON.
 *
 * Kept in HeliBoard's own device-protected SharedPreferences (via [prefs], the same store
 * [helium314.keyboard.latin.settings.Settings] and [helium314.keyboard.expander.SnippetStore]
 * use) rather than a prefs file of its own. That is deliberate: the settings backup serialises
 * only `prefs().all` and `protectedPrefs().all`, so a separate file would be silently dropped by
 * a restore while the theme's colours survived — leaving half a theme behind. It also stays
 * readable before the device is unlocked, which an IME needs. Nothing ever leaves the device
 * (see CLAUDE.md: no INTERNET permission, ever).
 *
 * Bundles are keyed by the colour theme's name, so renaming or deleting a colour theme has to
 * bring its bundle along; those hooks live at the two upstream call sites that do it.
 *
 * Every operation comes in two forms. The [SharedPreferences] one is primary, because the
 * upstream call sites that have to stay in step — `KeyboardTheme.renameUserColors` and the delete
 * block in `ColorThemePickerDialog` — both hold a `SharedPreferences` and no `Context`, and
 * widening their signatures would mean plumbing a `Context` through a Compose text-field callback
 * for no gain. The [Context] one is a convenience for callers that have one.
 */
object ThemeStore {
    private const val KEY_PREFIX = "theme_bundle_"
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Parsed bundles, keyed on the stored string so there is no invalidation to get wrong.
     *
     * One settings load asked for the active theme eight times -- `Settings.java` six and
     * `SettingsValues.java` two, all through `ThemeResolver.active` -- and parsed the same JSON
     * every time.
     *
     * Keying on the raw string rather than clearing on write is the pattern [SnippetStore] uses,
     * and for the same reason: `SharedPreferences` serves the string from memory, so every writer
     * is covered without having to be told, including the settings screen and a backup restore.
     *
     * Per theme name rather than one slot, because `ThemeThumbnail` asks for a different name for
     * every entry in the theme picker and a single slot would thrash across the list. A map that
     * grows with the number of themes the user has made is not a leak worth guarding.
     *
     * A value that will not parse is deliberately not cached: it is rare, and remembering the
     * failure would mean a corrupt string could never recover by being rewritten.
     */
    private class Cached(val raw: String, val theme: KbTheme)

    private val cache = ConcurrentHashMap<String, Cached>()

    /** The bundle for [themeName], or null if it has none — or if what is stored cannot be read.
     *  Unreadable JSON resolves to null rather than throwing: a corrupt value must not stop the
     *  keyboard from being created, and a theme with no bundle is the normal case anyway. */
    fun get(prefs: SharedPreferences, themeName: String): KbTheme? {
        val raw = prefs.getString(KEY_PREFIX + themeName, null)
        if (raw == null) {
            cache.remove(themeName)
            return null
        }
        cache[themeName]?.let { if (it.raw == raw) return it.theme }
        val theme = runCatching { json.decodeFromString<KbTheme>(raw) }.getOrNull() ?: return null
        cache[themeName] = Cached(raw, theme)
        return theme
    }

    fun put(prefs: SharedPreferences, themeName: String, theme: KbTheme) {
        prefs.edit { putString(KEY_PREFIX + themeName, json.encodeToString(theme)) }
    }

    fun delete(prefs: SharedPreferences, themeName: String) {
        prefs.edit { remove(KEY_PREFIX + themeName) }
    }

    /** Moves [from]'s bundle to [to]. A name with no readable bundle is a no-op, which is the
     *  common case: most colour themes have no bundle at all. */
    fun rename(prefs: SharedPreferences, from: String, to: String) {
        val theme = get(prefs, from) ?: return
        prefs.edit {
            putString(KEY_PREFIX + to, json.encodeToString(theme))
            remove(KEY_PREFIX + from)
        }
    }

    fun names(prefs: SharedPreferences): Set<String> =
        prefs.all.keys
            .filter { it.startsWith(KEY_PREFIX) }
            .map { it.removePrefix(KEY_PREFIX) }
            .toSet()

    fun get(context: Context, themeName: String): KbTheme? = get(context.prefs(), themeName)

    fun put(context: Context, themeName: String, theme: KbTheme) = put(context.prefs(), themeName, theme)

    fun delete(context: Context, themeName: String) = delete(context.prefs(), themeName)

    fun rename(context: Context, from: String, to: String) = rename(context.prefs(), from, to)

    fun names(context: Context): Set<String> = names(context.prefs())
}
