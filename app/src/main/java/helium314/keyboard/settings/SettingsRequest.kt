// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings

/**
 * What the keyboard asks the settings to open with.
 *
 * It travels in a field and not in the intent. Both settings activities are exported, so an extra
 * would let any app fill in a snippet, and the user's text would pass through the system on its
 * way. The keyboard and the settings share one process, so a field is enough.
 *
 * [take] empties it: what is not used by the settings that open next is gone.
 */
sealed interface SettingsRequest {
    /** The screen it opens on. */
    val destination: String

    /** A new snippet, with [text] already in it. */
    data class NewSnippet(val text: String) : SettingsRequest {
        override val destination get() = SettingsDestination.Expander
    }

    /** The snippet with this trigger. */
    data class EditSnippet(val trigger: String) : SettingsRequest {
        override val destination get() = SettingsDestination.Expander
    }

    data object Toolbar : SettingsRequest {
        override val destination get() = SettingsDestination.Toolbar
    }

    companion object {
        // Written on the keyboard's thread, read on the activity's.
        @Volatile private var pending: SettingsRequest? = null

        fun offer(request: SettingsRequest) {
            pending = request
        }

        fun take(): SettingsRequest? = pending.also { pending = null }
    }
}
