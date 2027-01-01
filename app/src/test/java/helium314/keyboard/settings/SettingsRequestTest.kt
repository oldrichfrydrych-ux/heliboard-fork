// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** What the keyboard asks the settings for is handed over once. */
class SettingsRequestTest {
    @AfterTest fun empty() { SettingsRequest.take() }

    @Test fun `it is taken once`() {
        SettingsRequest.offer(SettingsRequest.NewSnippet("ahoj"))
        assertEquals(SettingsRequest.NewSnippet("ahoj"), SettingsRequest.take())
        assertNull(SettingsRequest.take())
    }

    @Test fun `the last one counts`() {
        SettingsRequest.offer(SettingsRequest.NewSnippet("ahoj"))
        SettingsRequest.offer(SettingsRequest.EditSnippet(";a"))
        assertEquals(SettingsRequest.EditSnippet(";a"), SettingsRequest.take())
        assertNull(SettingsRequest.take())
    }

    @Test fun `a long text arrives whole`() {
        val long = "a".repeat(20_000)
        SettingsRequest.offer(SettingsRequest.NewSnippet(long))
        assertEquals(SettingsRequest.NewSnippet(long), SettingsRequest.take())
    }
}
