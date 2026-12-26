// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import helium314.keyboard.latin.R
import org.junit.Test
import java.io.File
import java.util.concurrent.Executor
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * What the keyboard knows about its own vocabulary, and what it is therefore allowed to promise.
 *
 * Before this, the index was present or `null`, and `null` was made to carry four different
 * meanings: not started yet, building, built from nothing, and every dictionary failed. The last
 * two are the ones that strand the feature — a build that failed was still written to the cache
 * under the real dictionary fingerprint, so it was read back and trusted on every later start and
 * the walk was never attempted again.
 */
class SwipeBuildStateTest {

    private class FakeDictionaries(private val files: List<File>) : DictionarySource {
        override fun files(): List<File> = files
        override fun wordsFrom(file: File): SourceWords =
            SourceWords("cs", listOf(file.nameWithoutExtension to 100))
    }

    /** One dictionary the walk cannot read, among others it can. */
    private class FailingOn(
        private val unreadable: String,
        private val files: List<File>,
    ) : DictionarySource {
        override fun files(): List<File> = files
        override fun wordsFrom(file: File): SourceWords {
            if (file.name.startsWith(unreadable)) throw IllegalStateException("cannot read it")
            return SourceWords("cs", listOf(file.nameWithoutExtension to 100))
        }
    }

    private val now = Executor { it.run() }

    /** Stands in for a build still running: the work is accepted and never finishes. */
    private val blocked = Executor { }

    private fun dict(name: String): File =
        File.createTempFile(name, ".dict").apply { deleteOnExit(); writeText(name) }

    private fun cache(): File =
        File.createTempFile("swipe-index", ".bin").apply { delete(); deleteOnExit() }

    /**
     * The defect this task exists for. `fromDictionaryFile` caught `Throwable` and returned an
     * empty list, so a walk that could not run was indistinguishable from a dictionary with nothing
     * worth indexing in it — and `SwipeIndexService`'s "do not cache a failed build" branch became
     * unreachable from production code, tested only against a fake that throws where the real
     * source could not.
     *
     * There is no native library on the JVM, so the walk genuinely cannot run here. It must say so.
     */
    @Test fun aWalkThatCannotRunDoesNotLookLikeAnEmptyDictionary() {
        assertFailsWith<Throwable> { IndexBuilder.fromDictionaryFile(dict("main_cs")) }
    }

    @Test fun aBuildWithNoDictionariesAtAllSaysSoRatherThanFailing() {
        val service = SwipeIndexService(FakeDictionaries(emptyList()), cache(), now)
        service.refresh()
        assertEquals(SwipeBuildState.NOTHING_TO_INDEX, service.state())
    }

    @Test fun oneUnreadableDictionaryStillIndexesTheOthersAndReportsFailed() {
        val source = FailingOn("broken_xx", listOf(dict("main_cs"), dict("broken_xx")))
        val service = SwipeIndexService(source, cache(), now)
        service.refresh()
        assertEquals(SwipeBuildState.FAILED, service.state())
        assertTrue(
            service.index()!!.words.any { it.word.startsWith("main_cs") },
            "one bad dictionary cost the user a good one",
        )
    }

    /**
     * The real unreadable dictionary, which the first attempt at this fix missed.
     *
     * Removing `fromDictionaryFile`'s outer `catch` was not enough: it still returns an empty list
     * when `getDictionaryFileHeaderOrNull` answers null (a corrupt or truncated `.dict`, whose
     * `IOException` that helper swallows) and when `isValidDictionary` is false (`openNative`
     * returns 0 without throwing). Both are the *likely* shapes of an unreadable dictionary on a
     * device, and both left `failed` false — so an empty index was published READY and written to
     * the cache under the live fingerprint, which is the failure goal 3 exists to remove.
     *
     * Neither early return can be reached on the JVM, where the native library is missing and the
     * header read dies first. So the property is pinned where it is reachable and where it matters:
     * dictionaries present, no words out, nothing cached.
     */
    @Test fun dictionariesThatYieldNoWordsAtAllAreAFailureAndNotCached() {
        val cacheFile = cache()
        val source = object : DictionarySource {
            override fun files(): List<File> = listOf(dict("main_cs"))
            override fun wordsFrom(file: File): SourceWords = SourceWords("cs", emptyList())
        }
        val service = SwipeIndexService(source, cacheFile, now)
        service.refresh()
        assertEquals(SwipeBuildState.FAILED, service.state())
        assertFalse(cacheFile.exists(), "an empty build was cached under the live fingerprint")
    }

    /** The headline of the commit that introduced the states, pinned at last. */
    @Test fun aFailedBuildWritesNoCacheFile() {
        val cacheFile = cache()
        val source = FailingOn("broken_xx", listOf(dict("main_cs"), dict("broken_xx")))
        SwipeIndexService(source, cacheFile, now).refresh()
        assertFalse(cacheFile.exists(), "a build that lost a dictionary was cached")
    }

    /**
     * A build where *everything* failed must not remember its own emptiness.
     *
     * `publish` sets `builtFor`, so every later build in the process returns early — emptiness
     * cached in memory, which is the same hazard that stopped `NOTHING_TO_INDEX` from publishing.
     * A transient failure (the file replaced under the walker, a momentary OOM) would otherwise
     * leave gesture typing dead for the life of an IME process, which can be hours.
     */
    @Test fun aBuildWhereEverythingFailedIsTriedAgainInTheSameProcess() {
        val files = listOf(dict("main_cs"))
        var broken = true
        val source = object : DictionarySource {
            override fun files(): List<File> = files
            override fun wordsFrom(file: File): SourceWords {
                if (broken) throw IllegalStateException("transient")
                return SourceWords("cs", listOf("ahoj" to 100))
            }
        }
        val service = SwipeIndexService(source, cache(), now)
        service.refresh()
        assertEquals(SwipeBuildState.FAILED, service.state())

        broken = false
        service.refresh()
        assertEquals(SwipeBuildState.READY, service.state(), "the failure was remembered as an answer")
    }

    /** Loading the cache must also be able to say there is nothing to load from. */
    @Test fun loadingTheCacheWithNoDictionariesSaysSo() {
        val service = SwipeIndexService(FakeDictionaries(emptyList()), cache(), now)
        service.loadCached()
        assertEquals(SwipeBuildState.NOTHING_TO_INDEX, service.state())
    }

    @Test fun aCleanBuildIsReady() {
        val service = SwipeIndexService(FakeDictionaries(listOf(dict("main_cs"))), cache(), now)
        service.refresh()
        assertEquals(SwipeBuildState.READY, service.state())
    }

    @Test fun theStateIsPreparingBeforeAnythingIsPublished() {
        val service = SwipeIndexService(FakeDictionaries(listOf(dict("main_cs"))), cache(), blocked)
        service.refresh()
        assertEquals(SwipeBuildState.PREPARING, service.state())
    }

    @Test fun everyStateHasSomethingToSay() {
        SwipeBuildState.entries.forEach {
            assertNotEquals(0, it.messageRes(), "$it has nothing to tell the user")
        }
    }

    /**
     * The design's anti-goal: a message that promises a feature which is not coming. "Preparing"
     * is a promise, so only the state that can keep it may make it.
     */
    @Test fun onlyPreparingPromisesThatGestureTypingIsComing() {
        assertEquals(R.string.swipe_index_preparing, SwipeBuildState.PREPARING.messageRes())
        SwipeBuildState.entries.filter { it != SwipeBuildState.PREPARING }.forEach {
            assertNotEquals(
                R.string.swipe_index_preparing, it.messageRes(),
                "$it promises gesture typing is coming when it is not",
            )
        }
    }

    /**
     * A regression guard, not a new behaviour: `SourcedIndex.read` reads the words sequentially, so a
     * short file throws `EOFException` and is already rejected. Pinned because the states above are
     * only honest if a half-written cache cannot be read back as a finished index.
     */
    @Test fun aTruncatedCacheFileIsNotTrustedAsAnIndex() {
        val file = cache()
        SourcedIndex.of(listOf(SourceWords("cs", listOf("ahoj" to 100))), WordPrior.SHIPPED, 10).write(file, "fp")
        file.writeBytes(file.readBytes().dropLast(4).toByteArray())
        assertNull(SourcedIndex.read(file, "fp"))
    }
}
