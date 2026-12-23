// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.sections

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Which rows draw a trailing chevron, read off the source.
 *
 * A chevron earns its place by telling one row from another. On the home screen it cannot: all ten
 * rows open a screen, so a chevron on every one of them marks nothing and is the chrome Olda asked
 * to lose. Inside a section it does earn its place -- on the appearance screen "Theme shape" and
 * "Theme per app" open a screen while "Colours" and "Style" open a dialog where they stand, and
 * the chevron is the only thing that says which is which. So it goes from one function and stays
 * in the other.
 *
 * This reads the source as text rather than rendering anything, for the same reason
 * [SectionStringsTest] reads the XML as text: this project has no Compose UI test infrastructure,
 * and the decision worth pinning is "which function draws one", which is right there in the code.
 * It is a guard against the chevron coming back in a later edit, not a test of what is drawn.
 */
class HomeChevronTest {

    private val source =
        File("src/main/java/helium314/keyboard/settings/sections/SectionSettings.kt").readText()

    private val reparentedBlock =
        source.substringAfter("fun createReparentedSettings").substringBefore("fun createSectionSettings")

    private val sectionBlock = source.substringAfter("fun createSectionSettings")

    @Test
    fun `the home screen's section rows carry no chevron`() {
        assertEquals(
            "createSectionSettings should draw no trailing chevron",
            0,
            Regex("NextScreenIcon").findAll(sectionBlock).count(),
        )
    }

    @Test
    fun `the rows inside sections keep their chevrons`() {
        val count = Regex("NextScreenIcon").findAll(reparentedBlock).count()
        assertTrue(
            "createReparentedSettings should still draw a chevron on each of its rows, found $count",
            count >= 5,
        )
    }
}
