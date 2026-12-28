// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import java.io.File
import java.util.concurrent.Executor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The vocabulary index's lifecycle.
 *
 * Building it walks every installed dictionary in trie order through two JNI calls per word, which
 * takes seconds and cannot happen on the UI thread — and cannot happen in a unit test either, since
 * `BinaryDictionary` needs the native library. So the walk sits behind one seam,
 * [DictionarySource], and everything around it — when a build starts, when a cached index may be
 * trusted, what a gesture sees before either has finished — is tested here.
 *
 * The **fingerprint** is what makes a cached index safe to reuse. Without it an index outlives the
 * dictionary it came from and offers words the user has deleted.
 */
class SwipeIndexServiceTest {

    private val now = Executor { it.run() }
    private val never = Executor { }

    /**
     * [listed] and [walks] are separate counters on purpose: listing the files is the cheap half
     * that still touches the filesystem, and which thread it happens on is its own requirement.
     */
    private class FakeDictionaries(var files: List<File>, var wordsEach: Int = 1) : DictionarySource {
        var walks = 0
        var listed = 0
        var fail = false
        override fun files(): List<File> {
            listed++
            return files
        }
        override fun wordsFrom(file: File): SourceWords {
            walks++
            if (fail) throw IllegalStateException("the walk failed")
            return SourceWords("cs",
                (1..wordsEach).map { "${file.nameWithoutExtension}$it" to maxOf(1, 200 - it) })
        }
    }

    private fun dict(name: String, bytes: String): File =
        File.createTempFile(name, ".dict").apply { deleteOnExit(); writeText(bytes) }

    private fun cache(): File =
        File.createTempFile("swipe-index", ".bin").apply { delete(); deleteOnExit() }

    // ------- the fingerprint -------

    /**
     * A cached index built to a smaller cap is a different vocabulary, not the same one.
     *
     * [IndexBuilder.DEFAULT_CAP] went from 100 000 to 300 000 on 2026-12-20, for 7.2 points of
     * top-1 that a review found never reached the phone. Nothing noticed the change: the cache
     * still held a 100 000-word index, every dictionary stamp still matched, and `loadCached`
     * republished it on every start -- so the measured gain shipped and sat inert until a
     * dictionary happened to be added or replaced.
     *
     * The cap belongs in the fingerprint for the same reason the stamps do. It describes the
     * vocabulary in the file rather than the files it was built from, which is the one kind of
     * staleness [fingerprint]'s own KDoc did not account for.
     */
    @Test fun theFingerprintChangesWhenTheIndexCapChanges() {
        val source = FakeDictionaries(listOf(dict("main_cs", "one")))
        val small = SwipeIndexService(source, cache(), now, cap = 50_000).fingerprint()
        val large = SwipeIndexService(source, cache(), now, cap = 300_000).fingerprint()
        assertTrue(small != large, "the cap is not in the fingerprint: both read $small")
    }

    @Test fun theFingerprintChangesWhenADictionaryFileChanges() {
        val file = dict("main_cs", "one")
        val source = FakeDictionaries(listOf(file))
        val service = SwipeIndexService(source, cache(), now)
        val before = service.fingerprint()
        file.writeText("a different length entirely")
        assertTrue(before != service.fingerprint())
    }


    /**
     * The gate that keeps a keyboard appearance from starting the build service for nothing.
     *
     * The service has to enter the foreground within seconds of being started, so its notification
     * is up before anything has looked at a fingerprint -- a start with no work to do flashed one
     * to find that out. [SwipeIndexService.isUpToDate] is the cheap answer asked first.
     */
    @Test fun nothingIsUpToDateBeforeTheFirstBuild() {
        val service = SwipeIndexService(FakeDictionaries(listOf(dict("main_cs", "one"))), cache(), now)
        assertFalse(service.isUpToDate(), "claimed to be up to date with no index at all")
    }

    @Test fun aFinishedBuildIsUpToDate() {
        val service = SwipeIndexService(FakeDictionaries(listOf(dict("main_cs", "one"))), cache(), now)
        assertTrue(service.buildBlocking(), "the build did nothing, so there is nothing to assert")
        assertTrue(service.isUpToDate(), "built, and still says the work is outstanding")
    }

    @Test fun aChangedDictionaryIsNotUpToDate() {
        val file = dict("main_cs", "one")
        val source = FakeDictionaries(listOf(file))
        val service = SwipeIndexService(source, cache(), now)
        service.buildBlocking()

        source.files = listOf(file, dict("main_en", "two"))

        assertFalse(service.isUpToDate(), "a dictionary was added and it still says it is current")
    }

    @Test fun theFingerprintChangesWhenADictionaryIsAddedOrRemoved() {
        val one = dict("main_cs", "one")
        val source = FakeDictionaries(listOf(one))
        val service = SwipeIndexService(source, cache(), now)
        val before = service.fingerprint()
        source.files = listOf(one, dict("main_en", "two"))
        assertTrue(before != service.fingerprint())
    }

    @Test fun theFingerprintDoesNotDependOnTheOrderTheFilesAreListedIn() {
        val one = dict("main_cs", "one")
        val two = dict("main_en", "two")
        val source = FakeDictionaries(listOf(one, two))
        val service = SwipeIndexService(source, cache(), now)
        val before = service.fingerprint()
        source.files = listOf(two, one)
        assertEquals(before, service.fingerprint())
    }


    /**
     * The install case, and the reason the stamp exists.
     *
     * Installing a build re-extracts every bundled dictionary: same bytes, same name, same length,
     * new modification time. A fingerprint that read `lastModified()` moved on every install, the
     * cached index was refused, and the keyboard spent minutes rebuilding a vocabulary that had
     * not changed.
     */
    @Test fun theFingerprintSurvivesADictionaryBeingWrittenAgainUnchanged() {
        val file = dict("main_cs", "one")
        val source = FakeDictionaries(listOf(file))
        val service = SwipeIndexService(source, cache(), now)
        val before = service.fingerprint()
        file.writeBytes(file.readBytes())
        file.setLastModified(file.lastModified() + 500_000)
        assertEquals(before, service.fingerprint())
    }

    /**
     * The other half: dropping the modification time must not make the fingerprint blind.
     *
     * Name and length alone cannot tell two releases of the same dictionary apart -- same file
     * name, and a word list that grew by a few entries can land on the same byte count. The header
     * can: it carries the dictionary's version and date.
     */
    @Test fun theFingerprintChangesWhenADictionaryIsReplacedByOneOfTheSameSize() {
        val file = File.createTempFile("main_cs", ".dict")
            .apply { deleteOnExit(); writeBytes(dictionaryBytes(attributes = "version=54")) }
        val service = SwipeIndexService(FakeDictionaries(listOf(file)), cache(), now)
        val before = service.fingerprint()
        val stamped = file.lastModified()
        file.writeBytes(dictionaryBytes(attributes = "version=55"))
        file.setLastModified(stamped)
        assertTrue(before != service.fingerprint())
    }
    // ------- building -------

    /** Review Focus 2: the build takes seconds, and a gesture before it finishes sees nothing. */
    @Test fun theIndexIsNullUntilTheBuildFinishes() {
        val service = SwipeIndexService(FakeDictionaries(listOf(dict("main_cs", "one"))), cache(), never)
        service.refresh()
        assertNull(service.index())
    }

    @Test fun aFinishedBuildPublishesTheIndex() {
        val source = FakeDictionaries(listOf(dict("main_cs", "one"), dict("main_en", "two")))
        val service = SwipeIndexService(source, cache(), now)
        service.refresh()
        assertEquals(2, service.index()?.words?.size)
        assertEquals(2, source.walks)
    }

    /** Review Focus 5: no dictionaries at all is "ready, and empty" rather than "never ready",
     *  so a caller can tell the two apart. */
    /**
     * No dictionaries is a **state**, not an empty vocabulary.
     *
     * This used to assert an empty index rather than null, so callers would not have to null-check.
     * Publishing an empty index also sets `builtFor`, though, which makes every later `refresh()`
     * in the process return early — emptiness cached in memory, which is the failure the design's
     * goal 3 exists to remove. The index stays null, the state says why, and the engine already
     * answers a null index with no candidates.
     */
    @Test fun noDictionariesLeaveNoIndexAndSayWhy() {
        val service = SwipeIndexService(FakeDictionaries(emptyList()), cache(), now)
        service.refresh()
        assertNull(service.index())
        assertEquals(SwipeBuildState.NOTHING_TO_INDEX, service.state())
    }

    /** And it is not remembered as an answer: importing a dictionary later still gets a build. */
    @Test fun aDictionaryArrivingAfterAnEmptyStartIsStillIndexed() {
        val source = FakeDictionaries(emptyList())
        val service = SwipeIndexService(source, cache(), now)
        service.refresh()
        source.files = listOf(dict("main_cs", "one"))
        service.refresh()
        assertEquals(SwipeBuildState.READY, service.state())
        assertNotNull(service.index())
    }

    @Test fun aDictionaryThatCannotBeWalkedIsSkippedRatherThanFailingTheBuild() {
        val good = dict("main_cs", "one")
        val source = object : DictionarySource {
            override fun files() = listOf(dict("main_broken", "x"), good)
            override fun wordsFrom(file: File): SourceWords =
                if (file.name.contains("broken")) throw IllegalStateException("bad header")
                else SourceWords("cs", listOf("ok" to 100))
        }
        val service = SwipeIndexService(source, cache(), now)
        service.refresh()
        assertEquals(1, assertNotNull(service.index()).words.size)
    }

    // ------- the cache -------

    /**
     * The point of persisting it. An IME process is killed often, and walking every dictionary on
     * each start would cost seconds of cold start for a vocabulary that has not changed.
     */
    @Test fun aCachedIndexUnderTheSameFingerprintIsUsedWithoutWalkingAnything() {
        val source = FakeDictionaries(listOf(dict("main_cs", "one")))
        val file = cache()
        val first = SwipeIndexService(source, file, now)
        first.refresh()
        val walksAfterBuild = source.walks

        val second = SwipeIndexService(source, file, now)
        second.refresh()
        assertEquals(walksAfterBuild, source.walks, "the second service walked the dictionaries again")
        assertEquals(1, assertNotNull(second.index()).words.size)
    }

    /**
     * What an update meets on the phone: an index from before frequencies were stored, under a
     * fingerprint that still matches because no dictionary changed.
     */
    @Test fun anIndexInTheOldFormatIsReplacedByABuildAndOffersNothingUntilThen() {
        val file = cache()
        val service = SwipeIndexService(FakeDictionaries(listOf(dict("main_cs", "one"))), file, now)
        java.io.DataOutputStream(file.outputStream()).use {
            it.writeInt(0x53574950); it.writeInt(1); it.writeUTF(service.fingerprint())
            it.writeInt(1); it.writeUTF("old"); it.writeFloat(1f)
        }

        service.loadCached()
        assertNull(service.index())
        assertFalse(service.isUpToDate(), "nothing would ask for the rebuild")

        assertTrue(service.buildBlocking())
        assertTrue(assertNotNull(service.index()).words.none { it.word == "old" })
        assertNotNull(SourcedIndex.read(file, service.fingerprint()), "the old file was left in place")
    }

    /** Review Focus 3: a dictionary changed under a cached index. The words in that file may no
     *  longer exist, so the cache must be refused and rebuilt. */
    @Test fun aCachedIndexUnderAnotherFingerprintIsRefusedAndRebuilt() {
        val file = dict("main_cs", "one")
        val source = FakeDictionaries(listOf(file))
        val cacheFile = cache()
        SwipeIndexService(source, cacheFile, now).refresh()
        val walksAfterBuild = source.walks

        file.writeText("the dictionary was replaced with a longer one")
        val after = SwipeIndexService(source, cacheFile, now)
        after.refresh()
        assertTrue(source.walks > walksAfterBuild, "the stale cache was trusted")
    }

    @Test fun aSecondRefreshForTheSameDictionariesDoesNotRebuild() {
        val source = FakeDictionaries(listOf(dict("main_cs", "one")))
        val service = SwipeIndexService(source, cache(), now)
        service.refresh()
        val walks = source.walks
        service.refresh()
        assertEquals(walks, source.walks)
    }

    @Test fun aChangedDictionarySetReplacesTheIndex() {
        val source = FakeDictionaries(listOf(dict("main_cs", "one")))
        val service = SwipeIndexService(source, cache(), now)
        service.refresh()
        val first = service.index()
        source.files = source.files + dict("main_en", "two")
        service.refresh()
        assertTrue(first !== service.index())
        assertEquals(2, assertNotNull(service.index()).words.size)
    }

    @Test fun anUnreadableCacheFileIsNotFatal() {
        val source = FakeDictionaries(listOf(dict("main_cs", "one")))
        val corrupt = cache().apply { writeText("this is not an index") }
        val service = SwipeIndexService(source, corrupt, now)
        service.refresh()
        assertEquals(1, assertNotNull(service.index()).words.size)
    }

    // ------- what runs on which thread -------

    /**
     * `refresh()` computed the fingerprint — a directory listing, a `stat` per dictionary and a
     * SHA-256 provider lookup — on the **caller's** thread, and the caller is `LatinIME.onCreate`
     * on the main thread. An earlier ruling claimed all I/O was already on the executor; it was
     * not, which is why this asserts the listing rather than the walk.
     */
    @Test fun refreshTouchesNoFilesOnTheCallersThread() {
        val source = FakeDictionaries(listOf(dict("main_cs", "one")))
        SwipeIndexService(source, cache(), never).refresh()
        assertEquals(0, source.listed, "the dictionaries were listed on the calling thread")
    }

    /**
     * The index is handed over **ready to decode**.
     *
     * The decoder — and with it the letter buckets for a hundred thousand words — used to be built
     * lazily inside `decode`, on the batch-input thread, during the user's first swipe after the
     * index appeared. That is the thread with the 50 ms budget.
     */
    @Test fun theIndexIsHandedOverReadyToDecode() {
        val source = FakeDictionaries(listOf(dict("main_cs", "one")), wordsEach = 4)
        var warmed: WordIndex? = null
        SwipeIndexService(source, cache(), now, onIndex = { warmed = it }).refresh()
        assertNotNull(warmed, "nothing was given the chance to prepare the index off-thread")
        assertEquals(4, warmed.words.size)
    }

    // ------- a failed build is not an answer -------

    /**
     * A failed walk returned an empty list, indistinguishable from a genuinely empty dictionary —
     * and the empty index was then written to the cache **under the real dictionaries'
     * fingerprint**. Every later start read it back, matched the fingerprint and never tried
     * again: gesture typing silently dead until the dictionary is re-imported.
     */
    @Test fun aFailedWalkIsNotCachedSoTheNextStartTriesAgain() {
        val source = FakeDictionaries(listOf(dict("main_cs", "one")))
        source.fail = true
        val cacheFile = cache()
        SwipeIndexService(source, cacheFile, now).refresh()

        source.fail = false
        val walksBefore = source.walks
        SwipeIndexService(source, cacheFile, now).refresh()
        assertTrue(source.walks > walksBefore, "the failure was cached and never retried")
    }

    /** And the other half of that, so the fix cannot be "never cache anything". */
    @Test fun aSuccessfulBuildIsStillCached() {
        val source = FakeDictionaries(listOf(dict("main_cs", "one")))
        val cacheFile = cache()
        SwipeIndexService(source, cacheFile, now).refresh()
        val walksBefore = source.walks
        SwipeIndexService(source, cacheFile, now).refresh()
        assertEquals(walksBefore, source.walks, "a good build was not cached")
    }

    // ------- F4: the personal overlay -------

    /**
     * The 275-second regression, which is why this test is here and not further down.
     *
     * The cache is keyed by the base fingerprint. If the personal dictionaries were folded into the
     * indexed files, learning a single word would move it, invalidate the cache and trigger a
     * word-by-word walk of every dictionary. This asserts they are kept apart.
     */
    @Test fun learningAWordDoesNotMoveTheBaseFingerprint() {
        val learned = dict("UserHistoryDictionary.cs", "one")
        val service = SwipeIndexService(
            FakeDictionaries(listOf(dict("main_cs", "words"))), cache(), now, {},
            FakeDictionaries(listOf(learned)),
        )
        val before = service.fingerprint()

        learned.writeText("the file after learning a word, which is longer")

        assertEquals(before, service.fingerprint(), "learning a word would have cost a full rebuild")
    }

    @Test fun aWordOnlyInThePersonalDictionariesIsPublished() {
        val service = SwipeIndexService(
            FakeDictionaries(listOf(dict("main_cs", "words"))), cache(), now, {},
            FakeDictionaries(listOf(dict("UserHistoryDictionary.cs", "one"))),
        )

        service.refresh()

        val words = assertNotNull(service.index()).words.map { it.word }
        assertTrue(words.any { it.startsWith("UserHistoryDictionary") }, "got $words")
        assertTrue(words.any { it.startsWith("main_cs") }, "the base words went missing: $words")
    }

    /**
     * `swipe-index.bin` is a plain file of words in the clear. Persisting the overlay would put a
     * second copy of the user's contacts on disk, outliving any change to the contacts setting.
     */
    @Test fun thePersonalWordsAreNeverWrittenToTheCache() {
        val cacheFile = cache()
        val base = FakeDictionaries(listOf(dict("main_cs", "words")))
        val service = SwipeIndexService(
            base, cacheFile, now, {},
            FakeDictionaries(listOf(dict("contacts.cs", "one"))),
        )

        service.refresh()

        val cached = assertNotNull(
            SourcedIndex.read(cacheFile, service.fingerprint()),
            "nothing was cached, so this proves nothing",
        )
        assertTrue(
            cached.words.none { it.startsWith("contacts") },
            "a contact name was written to disk: ${cached.words}",
        )
        assertTrue(cached.words.any { it.startsWith("main_cs") })
    }

    @Test fun aCachedBaseStillLoadsAndGetsThePersonalWordsOnTop() {
        val cacheFile = cache()
        val file = dict("main_cs", "words")
        val personal = FakeDictionaries(listOf(dict("apps.cs", "one")))
        SwipeIndexService(FakeDictionaries(listOf(file)), cacheFile, now).refresh()

        val second = SwipeIndexService(FakeDictionaries(listOf(file)), cacheFile, now, {}, personal)
        second.loadCached()

        val words = assertNotNull(second.index()).words.map { it.word }
        assertTrue(words.any { it.startsWith("apps") }, "the overlay was skipped on the cached path: $words")
        assertTrue(words.any { it.startsWith("main_cs") })
    }

    /** The overlay used to be read once per process, so a word learned today arrived tomorrow. */
    @Test fun aWordLearnedSinceTheStartArrivesWhenThePersonalWordsAreRefreshed() {
        val base = FakeDictionaries(listOf(dict("main_cs", "words")))
        val personal = FakeDictionaries(emptyList())
        val service = SwipeIndexService(base, cache(), now, {}, personal)
        service.refresh()
        val walks = base.walks

        personal.files = listOf(dict("UserHistoryDictionary.cs", "one"))
        service.refreshPersonalWords()

        val words = assertNotNull(service.index()).words.map { it.word }
        assertTrue(words.any { it.startsWith("UserHistoryDictionary") }, "got $words")
        assertEquals(walks, base.walks, "a learned word cost a walk of the installed dictionaries")
    }

    /**
     * The history file is rewritten after nearly every use of the keyboard, mostly to count words it
     * already holds. Publishing again costs a sort of the whole vocabulary, so only a changed list
     * of words may do it.
     */
    @Test fun aRewrittenHistoryWithTheSameWordsPublishesNothing() {
        val history = dict("UserHistoryDictionary.cs", "one")
        var published = 0
        val service = SwipeIndexService(FakeDictionaries(listOf(dict("main_cs", "words"))), cache(), now,
            { published++ }, FakeDictionaries(listOf(history)))
        service.refresh()
        val before = service.index()

        history.writeText("the same words, counted again")
        service.refreshPersonalWords()

        assertTrue(before === service.index())
        assertEquals(1, published)
    }

    @Test fun refreshingThePersonalWordsBeforeThereIsAnIndexDoesNothing() {
        val personal = FakeDictionaries(listOf(dict("UserHistoryDictionary.cs", "one")))
        val service = SwipeIndexService(FakeDictionaries(emptyList()), cache(), now, {}, personal)

        service.refreshPersonalWords()

        assertNull(service.index())
        assertEquals(0, personal.listed)
    }

    // ------- deciding whether a build is needed -------

    /** An executor that holds its tasks, as the index thread does while the main thread goes on. */
    private class Held : Executor {
        private val tasks = ArrayDeque<Runnable>()
        override fun execute(task: Runnable) { tasks.add(task) }
        fun runAll() { while (tasks.isNotEmpty()) tasks.removeFirst().run() }
    }

    /** The caller is `onWindowShown`, on the main thread, with the user waiting for the keyboard. */
    @Test fun askingWhetherABuildIsNeededTouchesNoFilesOnTheCallersThread() {
        val source = FakeDictionaries(listOf(dict("main_cs", "one")))
        val thread = Held()
        val service = SwipeIndexService(source, cache(), thread)
        service.refresh()
        thread.runAll()
        val listed = source.listed

        service.whenStale { }

        assertEquals(listed, source.listed, "the dictionaries were listed on the calling thread")
    }

    /** Asked before the cache had loaded, the answer was "stale", and a notification flashed. */
    @Test fun aCacheStillLoadingIsNotStale() {
        val source = FakeDictionaries(listOf(dict("main_cs", "one")))
        val file = cache()
        SwipeIndexService(source, file, now).refresh()
        val thread = Held()
        val service = SwipeIndexService(source, file, thread)
        var asked = false

        service.loadCached()
        service.whenStale { asked = true }
        thread.runAll()

        assertNotNull(service.index())
        assertFalse(asked, "a build was asked for although the cache was good")
    }

    @Test fun aMissingOrOutdatedIndexIsStale() {
        val source = FakeDictionaries(listOf(dict("main_cs", "one")))
        val service = SwipeIndexService(source, cache(), now)
        var asked = 0
        service.whenStale { asked++ }
        assertEquals(1, asked)

        service.refresh()
        service.whenStale { asked++ }
        assertEquals(1, asked)

        source.files = source.files + dict("main_en", "two")
        service.whenStale { asked++ }
        assertEquals(2, asked)
    }

    /** With nothing to index a build would show its notification and find nothing to do. */
    @Test fun noDictionariesAskForNoBuild() {
        var asked = false
        val service = SwipeIndexService(FakeDictionaries(emptyList()), cache(), now)
        service.whenStale { asked = true }
        assertFalse(asked)
        assertEquals(SwipeBuildState.NOTHING_TO_INDEX, service.state())
    }
}
