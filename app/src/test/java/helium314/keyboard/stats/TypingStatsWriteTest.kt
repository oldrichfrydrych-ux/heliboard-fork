// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.stats

import android.content.Context
import android.text.InputType
import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.latin.App
import helium314.keyboard.latin.utils.DeviceProtectedUtils
import helium314.keyboard.latin.utils.StatsUtils
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** That the counts reach the file, and that hiding the keyboard does not wait for it. */
@RunWith(RobolectricTestRunner::class)
class TypingStatsWriteTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val dir: File get() = DeviceProtectedUtils.getFilesDir(context)

    @Before fun clear() {
        TypingStats.resetForTest()
        TypingStatsStore.clear(context)
        dir.listFiles()?.filter { it.name.startsWith("typing-stats") }?.forEach { it.deleteRecursively() }
    }

    private fun typeAWord() {
        TypingStats.onInputStarted(InputType.TYPE_CLASS_TEXT, incognito = false)
        TypingStats.onWordCommitted(isBatchMode = false)
    }

    /** Everything queued so far has been written once this returns. */
    private fun waitForWrites() {
        TypingStatsStore.writer.submit { }.get(10, TimeUnit.SECONDS)
    }

    private fun wordsKept() = TypingStatsStore.read(context).sumOf { it.wordsTyped }

    /** `App.getApp()` answered once and then never again, so every count after that was dropped. */
    @Test fun hidingTheKeyboardWritesTheCountsEveryTime() {
        App.getApp() // what JniUtils does when the keyboard loads
        repeat(2) {
            typeAWord()
            StatsUtils.onFinishInputView()
        }
        waitForWrites()

        assertEquals(2, wordsKept())
    }

    @Test fun hidingTheKeyboardDoesNotWaitForTheWrite() {
        val diskIsBusy = CountDownLatch(1)
        TypingStatsStore.writer.execute { diskIsBusy.await(10, TimeUnit.SECONDS) }
        typeAWord()

        TypingStats.onInputFinished(context)

        assertEquals(0, wordsKept(), "the counts were written on the thread that hides the keyboard")
        diskIsBusy.countDown()
        waitForWrites()
        assertEquals(1, wordsKept())
    }

    /**
     * The file is replaced, not written over: a process killed half-way through a direct write
     * leaves JSON that reads as empty, and with it up to ninety days gone.
     *
     * A directory where the temporary file goes makes the first half of the write fail, which is
     * the same as being killed there.
     */
    @Test fun aWriteThatDoesNotFinishLeavesTheOldCounts() {
        val today = TypingStatsStore.today()
        TypingStatsStore.record(context, DayCounts(today, wordsTyped = 5))
        File(dir, "typing-stats.json.tmp/in-the-way").mkdirs()

        TypingStatsStore.record(context, DayCounts(today, wordsTyped = 1))

        assertEquals(5, wordsKept())
        assertTrue(File(dir, "typing-stats.json").isFile)
    }
}
