// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander.panel

import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Review Focus: snippets are the user's own stored text — addresses, phone numbers, whatever they
 * found worth saving — so the panel must not open on a lock screen. That is the same reason the
 * clipboard panel is blocked there, and it is one line to get wrong.
 */
class SnippetPanelKeyCodeTest {
    @Test fun thePanelIsBlockedWhenTheDeviceIsLocked() {
        assertTrue(KeyCode.isIsBlockedWhenLocked(KeyCode.SNIPPETS))
    }
}
