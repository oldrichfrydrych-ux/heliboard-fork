// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.clipboard

import android.view.inputmethod.EditorInfo
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@RunWith(RobolectricTestRunner::class)
class PickedClipTest {

    private fun field(app: String, id: Int) = EditorInfo().apply {
        packageName = app
        fieldId = id
        inputType = 1
    }

    private val mail = field("mail", 7)
    private val search = field("cz.olda.keyboard", 0)
    private var now = 0L

    @BeforeTest fun open() {
        PickedClip.clock = { now }
        PickedClip.searchOpened(mail)
    }

    @Test fun `the field the search was opened from gets the clip once`() {
        PickedClip.pick(42)
        assertEquals(42L, PickedClip.takeFor(field("mail", 7)))
        assertNull(PickedClip.takeFor(field("mail", 7)))
    }

    @Test fun `another app gets nothing, and neither does the right one afterwards`() {
        PickedClip.pick(42)
        assertNull(PickedClip.takeFor(field("chat", 7)))
        assertNull(PickedClip.takeFor(mail))
    }

    @Test fun `another field of the same app gets nothing`() {
        PickedClip.pick(42)
        assertNull(PickedClip.takeFor(field("mail", 8)))
    }

    /** The search's own field starts before anything is picked, and must not end the search. */
    @Test fun `the search field starting does not lose the origin`() {
        assertNull(PickedClip.takeFor(search))
        PickedClip.pick(42)
        assertEquals(42L, PickedClip.takeFor(mail))
    }

    /** Android may start it again while the window closes, after the choice was made. */
    @Test fun `the search field starting again keeps the choice`() {
        PickedClip.pick(42)
        assertNull(PickedClip.takeFor(field("cz.olda.keyboard", 1).apply { privateImeOptions = PickedClip.SEARCH_FIELD }))
        assertEquals(42L, PickedClip.takeFor(mail))
    }

    @Test fun `closing the search without a choice pastes nothing`() = assertNull(PickedClip.takeFor(mail))

    @Test fun `a clip picked long ago is not pasted`() {
        PickedClip.pick(42)
        now += 60_000
        assertNull(PickedClip.takeFor(mail))
    }

    @Test fun `a missing field gets nothing`() {
        PickedClip.searchOpened(null)
        PickedClip.pick(42)
        assertNull(PickedClip.takeFor(null))
    }
}
