// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard

import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.dictionary.DictionaryInfoUtils
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * That the paths to the bundled dictionaries are asset paths, the same point
 * [LayoutAssetPathTest] makes about layouts.
 *
 * This one hides better. `extractAssetsDictionary` catches the `IOException` and returns null, so
 * a wrong path is not a crash but a keyboard that quietly has no main dictionary -- and
 * `getAssetsDictionaryList`, which lists the folder without joining a separator to it, keeps
 * answering all eighteen names, so nothing upstream of it looks wrong either.
 */
@RunWith(RobolectricTestRunner::class)
class DictionaryAssetPathTest {

    private val latinIME = Robolectric.setupService(LatinIME::class.java)

    @Test fun everyBundledDictionaryCanBeExtracted() {
        val names = DictionaryInfoUtils.getAssetsDictionaryList(latinIME)
        assertTrue(!names.isNullOrEmpty(), "no dictionaries are bundled at all")

        names.forEach { name ->
            val locale = DictionaryInfoUtils.extractLocaleFromAssetsDictionaryFile(name)
            val extracted = DictionaryInfoUtils.extractAssetsDictionary(name, locale, latinIME)
            assertNotNull(extracted, "could not extract $name")
            assertTrue(extracted.length() > 0, "extracted $name but it came out empty")
        }
    }

    /**
     * The expression the gesture-data screen uses to hash a bundled dictionary, which is private
     * to that file and cannot be reached from here. `assets.open` throws rather than returning
     * null, and that one is not inside a `runCatching`, so a wrong path there is a crash on
     * opening the screen rather than a silent null.
     */
    @Test fun everyBundledDictionaryCanBeOpenedAtThePathTheAppBuilds() {
        DictionaryInfoUtils.getAssetsDictionaryList(latinIME)!!.forEach { name ->
            val bytes = latinIME.assets.open(DictionaryInfoUtils.assetsDictionaryPath(name))
                .use { it.readBytes().size }
            assertTrue(bytes > 0, "opened $name but read nothing")
        }
    }
}
