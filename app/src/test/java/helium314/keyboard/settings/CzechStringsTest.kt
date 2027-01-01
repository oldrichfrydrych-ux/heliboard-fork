// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings

import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The Czech of what this fork added. Upstream's own strings are left to its translators, so a merge
 * that brings new ones does not fail here.
 */
class CzechStringsTest {

    @Test fun `every text of this fork is in Czech too`() {
        val czech = strings("values-cs").keys
        assertEquals(emptyList(), strings("values").keys.filter { isOurs(it) && it !in czech })
    }

    @Test fun `the user is addressed formally`() {
        assertEquals(emptyList(), strings("values-cs").filter { (name, text) -> isOurs(name) && familiar.containsMatchIn(text) }.keys.toList())
    }

    @Test fun `a snippet has one name`() {
        // "zkratka" is the abbreviation that a snippet is typed with, not the snippet
        val wrong = Regex("(složka|žádnou) zkrat|^zkratky (jen|zůstávají)|lišta a zkratky", RegexOption.IGNORE_CASE)
        assertEquals(emptyList(), strings("values-cs").filterValues { wrong.containsMatchIn(it) }.keys.toList())
    }

    private val familiar = Regex("""(?<!\p{L})(\p{L}{3,}(eš|íš|áš)|jsi|máš|nemáš|tvůj|tvoje|tvé|první vypni)(?!\p{L})""", RegexOption.IGNORE_CASE)

    private fun isOurs(name: String) = ours.any { name.startsWith(it) }

    private val ours = listOf(
        "tactus_", "theming_", "expander_", "snippet", "swipe_", "auto_backup_", "typing_stats_", "app_profile_",
        "voice_input_", "clip_", "text_edit_", "setup_languages_", "settings_screen_expander", "clipboard_entry_to_snippet",
    )

    private fun strings(folder: String): Map<String, String> = listOf("strings.xml", "strings_tactus.xml")
        .map { File("src/main/res/$folder/$it") }
        .flatMap { file ->
            val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).documentElement
            (0 until root.childNodes.length).map { root.childNodes.item(it) }.filterIsInstance<Element>()
        }
        .filter { it.getAttribute("translatable") != "false" }
        .associate { it.getAttribute("name") to it.textContent.trim() }
}
