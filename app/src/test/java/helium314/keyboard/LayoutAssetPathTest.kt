// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard

import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.utils.LayoutType
import helium314.keyboard.latin.utils.LayoutType.Companion.folder
import helium314.keyboard.latin.utils.LayoutUtils
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * That the paths the keyboard hands to `AssetManager` are asset paths.
 *
 * An asset path is separated by `/` on every platform -- it names an entry inside the APK, not a
 * file on a disk. Building one with `File.separator` is right by accident on Android, where the
 * separator happens to be `/`, and silently wrong anywhere else: `assets.list` answers an empty
 * array rather than throwing, so the failure surfaces far away as "no layout found".
 *
 * That is not only a tidiness point. It is why four `ParserTest` cases failed on a Windows
 * development machine and were written off as a Robolectric quirk: `layouts/main` lists 82 entries
 * and `layouts\main` lists none.
 *
 * These assert on behaviour rather than on the strings, so they hold wherever the suite runs --
 * on a host whose separator is already `/` they pass today and guard against the regression.
 */
@RunWith(RobolectricTestRunner::class)
class LayoutAssetPathTest {

    private val latinIME = Robolectric.setupService(LatinIME::class.java)

    @Test fun everyLayoutTypeNamesAFolderTheAssetManagerCanList() {
        LayoutType.entries.forEach { type ->
            val listing = latinIME.assets.list(type.folder)
            assertTrue(
                !listing.isNullOrEmpty(),
                "assets.list(\"${type.folder}\") found nothing for $type",
            )
        }
    }

    /** Covers the second half: the folder is joined to the file name to open it. */
    @Test fun aLayoutInsideSuchAFolderCanBeOpened() {
        LayoutType.entries.forEach { type ->
            val first = latinIME.assets.list(type.folder)!!.first().substringBefore(".")
            assertTrue(
                LayoutUtils.getContent(type, first, latinIME).isNotBlank(),
                "could not read $first from ${type.folder}",
            )
        }
    }
}
