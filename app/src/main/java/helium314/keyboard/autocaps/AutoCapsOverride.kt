// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.autocaps

import android.text.InputType
import helium314.keyboard.latin.utils.InputTypeUtils

/**
 * Forces sentence capitalisation onto fields that do not ask for it.
 *
 * `CapsModeUtils.getCapsMode` gives up immediately when the editor requests no caps mode of its
 * own:
 *
 * ```java
 * if ((reqModes & (TextUtils.CAP_MODE_WORDS | TextUtils.CAP_MODE_SENTENCES)) == 0) {
 *     return TextUtils.CAP_MODE_CHARACTERS & reqModes;
 * }
 * ```
 *
 * `reqModes` is the raw `inputType` from the editor, so a search box -- which deliberately does not
 * set `textCapSentences`, because a query is not a sentence -- never capitalises. Rather than
 * reimplement sentence detection, this widens the `inputType` before upstream reads it, and every
 * rule about where a sentence begins (including that `e.g.` is not the end of one) stays upstream's.
 *
 * **A username field is indistinguishable from a search field.** `autoCapitalize="none"` in a
 * layout produces the *absence* of a caps flag, not a flag of its own, so both arrive as
 * `TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_NORMAL`. Handles and logins therefore get a capital
 * first letter too. There is no signal in `EditorInfo` that separates those; this is the price of
 * the feature and the setting's summary says so.
 *
 * Where a field *does* carry a signal, it is honoured: `TYPE_TEXT_FLAG_NO_SUGGESTIONS` means the
 * field is not natural-language text, and such fields are excluded below.
 */
object AutoCapsOverride {
    const val PREF_AUTO_CAP_OVERRIDE = "auto_cap_override"
    const val DEFAULT = true

    /** Any request by the field to decide capitalisation for itself. */
    private val ANY_CAPS_MODE = InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or
            InputType.TYPE_TEXT_FLAG_CAP_WORDS or
            InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS

    /**
     * [inputType] with [InputType.TYPE_TEXT_FLAG_CAP_SENTENCES] added, where that is wanted and
     * safe; otherwise [inputType] unchanged.
     *
     * `@JvmStatic` because the callers are `InputLogic.java` and `SettingsValues.java`.
     */
    @JvmStatic
    fun widen(inputType: Int, autoCap: Boolean, overrideEnabled: Boolean): Int {
        // The override extends auto-capitalisation; with the feature off there is nothing to extend.
        if (!overrideEnabled || !autoCap) return inputType
        // The class is checked before any flag on purpose: TYPE_NUMBER_FLAG_DECIMAL and
        // TYPE_TEXT_FLAG_CAP_WORDS are the same bit, so a decimal field would otherwise look like
        // one that had opinions about capitalisation.
        if ((inputType and InputType.TYPE_MASK_CLASS) != InputType.TYPE_CLASS_TEXT) return inputType
        if (InputTypeUtils.isAnyPasswordInputType(inputType)) return inputType
        if (InputTypeUtils.isUriOrEmailType(inputType)) return inputType
        // A field that declines suggestions is saying it does not hold natural-language text --
        // a licence key, an alphanumeric code. HeliBoard already reads the flag that way, to
        // suppress the strip and autocorrect (InputAttributes). Capitalising such a field fails a
        // submission for a reason the user cannot see, which is the password argument again.
        if ((inputType and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) != 0) return inputType
        // The field already decided. Layering sentence rules on top of CAP_WORDS or CAP_CHARACTERS
        // would apply two capitalisation policies to one field.
        if ((inputType and ANY_CAPS_MODE) != 0) return inputType
        return inputType or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
    }
}
