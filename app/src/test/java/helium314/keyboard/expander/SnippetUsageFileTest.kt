// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.latin.utils.DeviceProtectedUtils
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** What happens to the counts on their way to the file and back. */
@RunWith(RobolectricTestRunner::class)
class SnippetUsageFileTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val file = File(DeviceProtectedUtils.getFilesDir(context), "snippet-usage.json")
    private val inTheWay = File(file.path + ".tmp")

    @AfterTest fun clear() {
        SnippetUsage.resetForTest()
        file.delete()
        inTheWay.deleteRecursively()
    }

    @Test fun countsSurviveTheProcess() {
        SnippetUsage.onExpanded(";adr", now = 1000)
        SnippetUsage.flush(context)
        SnippetUsage.resetForTest()
        SnippetUsage.onExpanded(";adr", now = 2000)
        assertEquals(Usage(2, 2000), SnippetUsage.read(context)[";adr"])
    }

    /** Cut short, the file reads as empty, and the next write used to make that final. */
    @Test fun aWriteThatFailsLosesNothing() {
        SnippetUsage.onExpanded(";adr", now = 1000)
        SnippetUsage.flush(context)
        val before = file.readText()
        File(inTheWay, "x").mkdirs()

        SnippetUsage.onExpanded(";adr", now = 2000)
        SnippetUsage.flush(context)

        assertEquals(before, file.readText())
        assertEquals(2, SnippetUsage.read(context)[";adr"]?.count)
        inTheWay.deleteRecursively()
        SnippetUsage.flush(context)
        SnippetUsage.resetForTest()
        assertEquals(2, SnippetUsage.read(context)[";adr"]?.count, "the count was not written later")
    }

    /** The panel asks for the counts at every key, on the thread that draws the keyboard. */
    @Test fun theFileIsReadOnce() {
        SnippetUsage.onExpanded(";adr", now = 1000)
        SnippetUsage.flush(context)
        SnippetUsage.resetForTest()
        SnippetUsage.read(context)
        file.delete()
        assertEquals(1, SnippetUsage.read(context)[";adr"]?.count)
    }

    @Test fun aRenamedAndADeletedSnippetAreSeenAtOnce() {
        SnippetUsage.onExpanded(";a", now = 1000)
        SnippetUsage.onExpanded(";b", now = 1000)
        SnippetUsage.flush(context)
        SnippetUsage.rename(context, ";a", ";c")
        SnippetUsage.forget(context, ";b")
        assertEquals(setOf(";c"), SnippetUsage.read(context).keys)
        SnippetUsage.resetForTest()
        assertEquals(setOf(";c"), SnippetUsage.read(context).keys)
    }
}
