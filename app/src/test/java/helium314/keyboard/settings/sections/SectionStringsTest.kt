// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.sections

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * What the strings these screens show actually say, read off disk.
 *
 * Robolectric resolves `values/`, and `aapt2` will happily compile any text as a string value, so
 * a green suite and two clean builds coexisted with the first heading on the home screen reading
 * "values/strings.xml" in every `values-en-r*` file -- which is what Olda's phone resolves `en_CZ`
 * to, so it is what he would have seen. A script that writes strings leaked its own loop variable
 * into the body, and nothing in the project could see it.
 *
 * This reads the XML as text on purpose. Resolving it through resources is what hid the defect.
 */
class SectionStringsTest {

    private val res = File("src/main/res")

    private val regionalEnglish =
        listOf("values-en-rGB", "values-en-rAU", "values-en-rCA", "values-en-rIN")

    /** The strings this redesign added, which no upstream translation covers. */
    private val ownStrings = listOf(
        "settings_group_typing", "settings_group_look",
        "settings_group_behaviour", "settings_group_system",
        "settings_section_suggestions", "settings_section_theme",
        "settings_section_keys", "settings_section_feedback", "settings_section_clipboard",
        "settings_category_popups",
    )

    private fun valueOf(dir: String, name: String): String? =
        Regex("""<string name="$name">(.*?)</string>""")
            .find(File(res, "$dir/strings.xml").readText())
            ?.groupValues?.get(1)

    @Test
    fun `every regional English file has every string this redesign added`() {
        regionalEnglish.forEach { dir ->
            ownStrings.forEach { name ->
                assertTrue("$dir/strings.xml has no $name", valueOf(dir, name) != null)
            }
        }
    }

    /** The defect itself: a value that is a path, a filename, or empty. */
    @Test
    fun `no string's value is a file path`() {
        (regionalEnglish + listOf("values", "values-cs")).forEach { dir ->
            ownStrings.forEach { name ->
                val value = valueOf(dir, name) ?: return@forEach
                assertTrue("$dir/$name is blank", value.isNotBlank())
                assertTrue("$dir/$name reads \"$value\"", '/' !in value && !value.endsWith(".xml"))
            }
        }
    }

    /**
     * British English is what the phone resolves `en_CZ` to, and the three other regional files
     * exist so a string is not left to fall back to American spelling. They say the same thing,
     * so a value that differs between them is a slip, not a dialect.
     */
    @Test
    fun `the regional English files agree with each other`() {
        ownStrings.forEach { name ->
            val values = regionalEnglish.associateWith { valueOf(it, name) }
            assertEquals("$name differs across the regional files: $values", 1, values.values.toSet().size)
        }
    }
}
