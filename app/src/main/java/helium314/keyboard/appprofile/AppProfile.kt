// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.appprofile

import android.content.SharedPreferences
import androidx.core.content.edit
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.suggestionoverride.SuggestionOverride
import helium314.keyboard.theming.perapp.AppThemes
import kotlin.math.roundToInt

/** What one app does differently, for the list of apps. Null and false mean "as elsewhere". */
data class AppProfileSummary(
    val theme: Boolean = false,
    val heightPercent: Int? = null,
    val ownPinnedKeys: Boolean = false,
    val folder: String? = null,
    val forcedSuggestions: Boolean = false,
)

/**
 * What the keyboard does differently in one app (T6).
 *
 * Three things are stored here: height, pinned toolbar keys and the snippets panel's folder. The
 * rest of a profile lived elsewhere before there was one and stays there, under the keys it always
 * had: the themes in [AppThemes], forced suggestions in [SuggestionOverride], and the remembered
 * language in upstream's `saved_app_subtype_` keys. This only reads those to list the apps, and
 * clears them when a profile is removed.
 *
 * One key per app and value, with the meaning in the **prefix**, for the reason [AppThemes] gives:
 * an underscore is legal in a package name, so a suffix would be ambiguous.
 *
 * Which app is current is [AppThemes.current]. It is set before the settings read any of this, and
 * it is null in the keyboard's own settings, so a profile cannot leak into them.
 */
object AppProfile {
    const val PREF_HEIGHT_PREFIX = "app_height_"
    const val PREF_PINNED_PREFIX = "app_pinned_"
    const val PREF_FOLDER_PREFIX = "app_folder_"

    const val MIN_HEIGHT_PERCENT = 70
    const val MAX_HEIGHT_PERCENT = 130
    const val HEIGHT_STEP = 5
    const val USUAL_HEIGHT_PERCENT = 100

    /** What the global height setting allows, see `AppearanceScreen`. */
    private const val MIN_SCALE = 0.3f
    private const val MAX_SCALE = 1.5f

    /**
     * [app]'s height as a percentage of the usual one, or null for the usual one.
     *
     * Rounded to a whole [HEIGHT_STEP], because the slider that writes it works in floats and cuts
     * them off, and brought into range, because a restored backup may hold anything.
     */
    fun heightPercent(prefs: SharedPreferences, app: String?): Int? {
        if (app.isNullOrBlank()) return null
        return validHeight(prefs.getInt(PREF_HEIGHT_PREFIX + app, USUAL_HEIGHT_PERCENT))
    }

    /** [percent] on a whole step and in range, or null when that is the usual height. */
    fun validHeight(percent: Int): Int? =
        ((percent / HEIGHT_STEP.toFloat()).roundToInt() * HEIGHT_STEP)
            .coerceIn(MIN_HEIGHT_PERCENT, MAX_HEIGHT_PERCENT)
            .takeIf { it != USUAL_HEIGHT_PERCENT }

    /**
     * The height scale for the current app, from the [usual] one for this orientation.
     *
     * A share of the usual height rather than a height, so one number does for portrait, landscape
     * and unfolded, and follows a later change of the usual one.
     */
    @JvmStatic
    fun heightScale(prefs: SharedPreferences, usual: Float): Float {
        val percent = heightPercent(prefs, AppThemes.current) ?: return usual
        return (usual * percent / 100f).coerceIn(MIN_SCALE, MAX_SCALE)
    }

    /**
     * The preference holding the pinned toolbar keys that apply in [app]: its own when it has one,
     * otherwise the usual one.
     *
     * Reading, pinning and unpinning all go through this. Were the last two left on the usual list,
     * a long press in an app with its own keys would change every other app and not this one.
     */
    fun pinnedKeysPref(prefs: SharedPreferences, app: String? = AppThemes.current): String {
        val own = PREF_PINNED_PREFIX + app
        return if (!app.isNullOrBlank() && prefs.contains(own)) own else Settings.PREF_PINNED_TOOLBAR_KEYS
    }

    /** Every app's own list, for adding toolbar keys that did not exist when it was made. */
    fun ownPinnedKeysPrefs(prefs: SharedPreferences): List<String> =
        prefs.all.keys.filter { it.startsWith(PREF_PINNED_PREFIX) }

    /** The folder the snippets panel opens on in [app], or null when it has none of its own. */
    fun folder(prefs: SharedPreferences, app: String?): String? =
        if (app.isNullOrBlank()) null
        else prefs.getString(PREF_FOLDER_PREFIX + app, null)?.takeIf { it.isNotBlank() }

    /**
     * Every app that does something differently.
     *
     * A remembered language does not count: with remembering on, every app ever typed in has one.
     *
     * Reads `prefs.all`, so it is for the settings only and never for the keyboard's build path.
     */
    fun configuredApps(prefs: SharedPreferences): Map<String, AppProfileSummary> {
        val themes = AppThemes.configuredApps(prefs).keys
        val forced = SuggestionOverride.forcedApps(prefs)
        val own = prefs.all.keys.mapNotNull { key ->
            listOf(PREF_HEIGHT_PREFIX, PREF_PINNED_PREFIX, PREF_FOLDER_PREFIX)
                .firstOrNull { key.startsWith(it) }?.let { key.removePrefix(it) }
        }
        return (themes + forced + own).filter { it.isNotBlank() }.associateWith {
            AppProfileSummary(
                theme = it in themes,
                heightPercent = heightPercent(prefs, it),
                ownPinnedKeys = prefs.contains(PREF_PINNED_PREFIX + it),
                folder = folder(prefs, it),
                forcedSuggestions = it in forced,
            )
        }.filterValues { it != AppProfileSummary() }
    }

    /** Makes [app] behave as everywhere else, its remembered language included. */
    fun remove(prefs: SharedPreferences, app: String) {
        val forced = SuggestionOverride.forcedApps(prefs)
        prefs.edit {
            remove(PREF_HEIGHT_PREFIX + app)
            remove(PREF_PINNED_PREFIX + app)
            remove(PREF_FOLDER_PREFIX + app)
            remove(AppThemes.PREF_DAY_PREFIX + app)
            remove(AppThemes.PREF_NIGHT_PREFIX + app)
            remove(Settings.PREF_SAVED_APP_SUBTYPE_PREFIX + app)
            if (app in forced) putString(SuggestionOverride.PREF_FORCED_APPS, (forced - app).joinToString(","))
        }
    }
}
