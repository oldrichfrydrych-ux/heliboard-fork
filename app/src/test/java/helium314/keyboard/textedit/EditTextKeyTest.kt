// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.textedit

import kotlin.test.Test
import kotlin.test.assertEquals

/** A toolbar saved before there were text edits gets their key, switched on, exactly once. */
class EditTextKeyTest {

    @Test fun `the key goes behind the one that selects a word`() = assertEquals(
        "UNDO:true|SELECT_WORD:true|EDIT_TEXT:true|COPY:true|CUT:false",
        addEditTextKeyOnce("UNDO:true|SELECT_WORD:true|COPY:true|CUT:false"))

    @Test fun `where selecting a word is switched off it goes behind the last key in use`() = assertEquals(
        "UNDO:true|COPY:true|EDIT_TEXT:true|SELECT_WORD:false",
        addEditTextKeyOnce("UNDO:true|COPY:true|SELECT_WORD:false"))

    @Test fun `a key the user switched off stays off`() {
        val saved = "SELECT_WORD:true|EDIT_TEXT:false"
        assertEquals(saved, addEditTextKeyOnce(saved))
    }
}
