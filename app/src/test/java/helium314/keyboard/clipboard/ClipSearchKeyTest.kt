// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.clipboard

import kotlin.test.Test
import kotlin.test.assertEquals

/** A toolbar saved before the search existed gets its key, switched on, exactly once. */
class ClipSearchKeyTest {

    @Test fun `the key goes in front of the closing key`() = assertEquals(
        "COPY:true|SEARCH_CLIPBOARD:true|CLOSE_HISTORY:true|LEFT:false",
        addSearchKeyOnce("COPY:true|CLOSE_HISTORY:true|LEFT:false"))

    @Test fun `without a closing key it goes first`() =
        assertEquals("SEARCH_CLIPBOARD:true|COPY:true", addSearchKeyOnce("COPY:true"))

    @Test fun `a key the user switched off stays off`() {
        val saved = "COPY:true|SEARCH_CLIPBOARD:false|CLOSE_HISTORY:true"
        assertEquals(saved, addSearchKeyOnce(saved))
    }
}
