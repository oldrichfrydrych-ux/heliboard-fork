// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.autocaps

import android.text.InputType
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Which fields may have the sentence-capitalisation flag forced on them.
 *
 * The whole feature is this decision. `CapsModeUtils.getCapsMode` gives up the moment a field
 * requests no caps mode of its own, so a search box never capitalises; widening its `inputType`
 * is what makes it. Widening the wrong field is worse than not widening at all -- a capitalised
 * password is a failed login the user cannot see.
 *
 * These are plain JVM tests: `InputType`'s members are `static final int` constants, so the
 * compiler inlines them and no Android framework call happens here.
 */
class AutoCapsOverrideTest {
    private val TEXT = InputType.TYPE_CLASS_TEXT
    private val NORMAL = InputType.TYPE_TEXT_VARIATION_NORMAL
    private val SENTENCES = InputType.TYPE_TEXT_FLAG_CAP_SENTENCES

    private fun widen(inputType: Int, autoCap: Boolean = true, overrideEnabled: Boolean = true) =
        AutoCapsOverride.widen(inputType, autoCap, overrideEnabled)

    // The point of the feature: a search box asks for no caps mode, and now gets one.
    @Test fun `a plain search field gains the sentences flag`() {
        assertEquals(TEXT or NORMAL or SENTENCES, widen(TEXT or NORMAL))
    }

    @Test fun `the override off changes nothing`() {
        assertEquals(TEXT or NORMAL, widen(TEXT or NORMAL, overrideEnabled = false))
    }

    /**
     * The override *extends* auto-capitalisation. With the feature itself switched off there is
     * nothing to extend, and forcing the flag would resurrect a behaviour the user turned off.
     */
    @Test fun `auto-capitalisation off is not resurrected`() {
        assertEquals(TEXT or NORMAL, widen(TEXT or NORMAL, autoCap = false))
    }

    @Test fun `a field that already asks for sentences is untouched`() {
        assertEquals(TEXT or NORMAL or SENTENCES, widen(TEXT or NORMAL or SENTENCES))
    }

    /**
     * A person-name field asks for `CAP_WORDS`, which capitalises every word. Adding sentence
     * rules on top would layer two different capitalisation policies on one field.
     */
    @Test fun `a person-name field asking for words is untouched`() {
        val nameField = TEXT or InputType.TYPE_TEXT_VARIATION_PERSON_NAME or
                InputType.TYPE_TEXT_FLAG_CAP_WORDS
        assertEquals(nameField, widen(nameField))
    }

    // A field that wants every letter capitalised, such as a voucher code, has already decided.
    @Test fun `an all-caps field is untouched`() {
        val allCaps = TEXT or NORMAL or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
        assertEquals(allCaps, widen(allCaps))
    }

    @Test fun `a password field is never widened`() {
        val password = TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        assertEquals(password, widen(password))
    }

    // A password that happens to be readable is still a password, and it is a separate constant.
    @Test fun `a visible password field is never widened`() {
        val visible = TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        assertEquals(visible, widen(visible))
    }

    @Test fun `a web password field is never widened`() {
        val webPassword = TEXT or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
        assertEquals(webPassword, widen(webPassword))
    }

    /**
     * A field that declines suggestions is declaring it does not hold natural-language text --
     * a licence key, an alphanumeric 2FA code. HeliBoard already reads the flag that way, to
     * suppress the suggestion strip and autocorrect (`InputAttributes`). Unlike a username field,
     * this one *does* carry a signal, so the spec's "no way to tell them apart" does not cover it:
     * capitalising `a1b2-c3d4` to `A1b2-c3d4` fails a submission for a reason the user cannot see.
     */
    @Test fun `a field that declines suggestions is never widened`() {
        val noSuggestions = TEXT or NORMAL or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        assertEquals(noSuggestions, widen(noSuggestions))
    }

    @Test fun `a URI field is never widened`() {
        val uri = TEXT or InputType.TYPE_TEXT_VARIATION_URI
        assertEquals(uri, widen(uri))
    }

    @Test fun `an email field is never widened`() {
        val email = TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
        assertEquals(email, widen(email))
    }

    @Test fun `a web email field is never widened`() {
        val webEmail = TEXT or InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS
        assertEquals(webEmail, widen(webEmail))
    }

    /**
     * `TYPE_NUMBER_FLAG_DECIMAL` and `TYPE_TEXT_FLAG_CAP_WORDS` are the same bit. Reading a flag
     * before checking the class would mistake a decimal number field for one asking about caps,
     * so the class check has to come first.
     */
    @Test fun `a number field is untouched`() {
        val number = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        assertEquals(number, widen(number))
    }

    @Test fun `a phone field is untouched`() {
        assertEquals(InputType.TYPE_CLASS_PHONE, widen(InputType.TYPE_CLASS_PHONE))
    }

    // A web text field is ordinary prose -- a comment box, a message. It is widened.
    @Test fun `a generic web text field is widened`() {
        val webText = TEXT or InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT
        assertEquals(webText or SENTENCES, widen(webText))
    }
}
