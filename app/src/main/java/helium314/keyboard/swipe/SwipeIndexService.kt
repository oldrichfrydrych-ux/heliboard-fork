// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import android.content.Context
import helium314.keyboard.latin.dictionary.DictionaryInfoUtils
import helium314.keyboard.latin.settings.Settings

import java.io.File
import java.security.MessageDigest
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Where the vocabulary comes from, and the one seam that keeps the native walk testable.
 *
 * `BinaryDictionary` needs the native library, so [wordsFrom] cannot run in a unit test — but
 * everything around it can, and does.
 */
internal interface DictionarySource {
    /** The dictionary files to index, in whatever order the filesystem gives them. */
    fun files(): List<File>

    /** The most probable indexable words in one dictionary, with their frequencies. Slow: trie order, two JNI calls and a
     *  full `WordProperty` per word. */
    fun wordsFrom(file: File): SourceWords
}

/** The dictionaries the user actually has, from the per-locale cache directories the rest of the
 *  keyboard reads. No download, no bundled asset, no licensing question — and Czech arrives the
 *  moment its `.dict` is imported. */
internal class InstalledDictionaries(private val context: Context) : DictionarySource {
    override fun files(): List<File> =
        DictionaryInfoUtils.getCacheDirectories(context)
            .flatMap { dir -> dir.listFiles()?.filter { it.isFile && it.name.endsWith(".dict") }.orEmpty() }

    override fun wordsFrom(file: File): SourceWords = IndexBuilder.fromDictionaryFile(file)
}

/**
 * Builds, persists and hands out the decoder's vocabulary.
 *
 * Three facts shape this. The build **walks every dictionary word by word** and takes seconds, so
 * it never happens on a thread anyone is waiting on. An IME process is **killed often**, so paying
 * that cost on every start would be seconds of cold start for a vocabulary that has not changed —
 * hence the cache. And a cached index **outlives the dictionary it came from**, so it is tagged
 * with a fingerprint of the files it was built from and refused when they move.
 *
 * [index] is null until there is one, and that null is the honest answer to "what can be swiped
 * before the vocabulary exists": nothing. It is never a wait.
 */
class SwipeIndexService internal constructor(
    private val source: DictionarySource,
    private val cacheFile: File,
    private val executor: Executor,
    /**
     * Called on the index thread as soon as an index is published, so whatever decodes gestures can
     * prepare for it **off** the batch-input thread.
     *
     * Without it the decoder — and the letter buckets for a hundred thousand words — was built
     * lazily inside the first `decode` after an index appeared, which is the thread with the 50 ms
     * budget, during the user's first swipe.
     */
    private val onIndex: (WordIndex) -> Unit = {},
    /**
     * The words the base walk cannot see -- learned words, the Android personal dictionary,
     * contacts, app names -- or null for none.
     *
     * Deliberately **not** part of [source]. Its files move whenever the keyboard learns a word, so
     * [fingerprint] would invalidate the cache every time and buy a 275-second rebuild for one word.
     * See [PersonalWords].
     */
    private val personal: DictionarySource? = null,
    /**
     * How many words the merged vocabulary keeps — and therefore part of what [fingerprint]
     * describes.
     *
     * Raising [IndexBuilder.DEFAULT_CAP] changes the index a cache file holds without changing any
     * dictionary on disk, which is the one kind of staleness the stamps cannot see. A build that
     * left it out shipped a measured 7.2-point gain that never reached a phone with a warm cache.
     *
     * It is the cap on the **merge**, not on each walk: a [DictionarySource] caps its own output,
     * and in production both are this same constant.
     */
    private val cap: Int = IndexBuilder.DEFAULT_CAP,
) {
    constructor(context: Context, onIndex: (WordIndex) -> Unit = {}) : this(
        InstalledDictionaries(context),
        File(context.filesDir, CACHE_NAME),
        Executors.newSingleThreadExecutor { task ->
            Thread(task, "swipe-index").apply { isDaemon = true }
        },
        onIndex,
        PersonalDictionaries(
            context.filesDir,
            { Settings.getValues()?.mUsePersonalizedDicts ?: false },
            { Settings.getValues()?.mUseContactsDictionary ?: false },
            { Settings.getValues()?.mUseAppsDictionary ?: false },
        ),
    )

    @Volatile private var current: WordIndex? = null
    @Volatile private var builtFor: String? = null
    @Volatile private var buildState = SwipeBuildState.PREPARING

    /** The vocabulary, or null while there is not one yet. Never blocks, never builds. */
    fun index(): WordIndex? = current

    /**
     * Why there is no vocabulary, when there isn't one.
     *
     * The index alone cannot answer that: a gesture offers nothing whether the build has not
     * started, is running, found no dictionary, or failed — but only one of those is worth telling
     * the user about, and only one is a fault.
     */
    fun state(): SwipeBuildState = buildState

    /**
     * What the current set of dictionaries hashes to: each file's name, length and
     * [DictionaryStamp], sorted so the filesystem's order cannot change the answer.
     *
     * Deliberately **not** the modification time. That is a property of the copy on disk rather
     * than of the dictionary, and installing a build rewrites it on every bundled `.dict` -- which
     * made each install look like a dictionary change and threw away a cached index that was still
     * correct. The stamp hashes the file's header instead, so it moves when a dictionary is added,
     * removed or replaced.
     *
     * **It covers [cap] as well, and has to.** The dictionaries are only half of what decides the
     * vocabulary in the cache file; the other half is how much of them was kept. This KDoc used to
     * end the paragraph above with "the only kind of staleness that matters", and that sentence is
     * what let a tripled cap ship inert -- every stamp matched, so a 100 000-word index was
     * republished on every start as if it were current.
     *
     * Still cheap enough to compute on every start: a directory listing, a `stat` and a few
     * hundred header bytes per dictionary.
     */
    fun fingerprint(): String {
        val listing = source.files()
            .map { "${it.name}:${it.length()}:${DictionaryStamp.of(it) ?: "-"}" }
            .sorted()
            .joinToString("|") + "|cap:$cap"
        val digest = MessageDigest.getInstance("SHA-256").digest(listing.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }
    }

    /**
     * True when the vocabulary already matches the dictionaries on disk.
     *
     * Asked, through [whenStale], before the build service is started, because starting it is not
     * free: the service has to enter the foreground within a few seconds of being started, so the
     * notification is up before anything has looked at a fingerprint. A keyboard that shows with
     * nothing to build flashed a notification to decide that.
     *
     * [fingerprint] reads the disk, so never on the main thread.
     *
     * Fails open. If asking throws, the answer is "not up to date" and the build goes ahead: a
     * wasted walk costs battery, a skipped one costs the user their swipe typing.
     */
    internal fun isUpToDate(): Boolean =
        runCatching { current != null && builtFor == fingerprint() }.getOrDefault(false)

    /**
     * One walk at a time.
     *
     * [buildBlocking] has two callers that know nothing about each other — the build service and
     * the executor behind [refresh] — and the job is 275 seconds over a hundred thousand words.
     * Running it twice at once would double the time and the memory for nothing.
     */
    private val building = AtomicBoolean(false)

    /**
     * Publishes the cached index if there is one for the dictionaries now installed, and **never
     * walks a dictionary**.
     *
     * This is what starting the keyboard does. It used to build, which meant the 275-second walk
     * began on a daemon thread during `onCreate` — before the keyboard was visible, and so before
     * anything could ask for a foreground service to protect it. Loading a cache is milliseconds;
     * building is minutes, and minutes belong to the service.
     *
     * All the I/O, the fingerprint included, happens on the executor: computing it lists the
     * dictionary directories and stats every file, and the caller is on the main thread.
     */
    fun loadCached() {
        executor.execute {
            try {
                if (source.files().isEmpty()) {
                    // Said here too, not only in a build: this is the only thing that runs when
                    // the user opens settings in a process where the keyboard has not come up, and
                    // "preparing" there would promise something nothing is doing.
                    buildState = SwipeBuildState.NOTHING_TO_INDEX
                    return@execute
                }
                val wanted = fingerprint()
                if (builtFor == wanted && current != null) {
                    // The base is still good; only the personal words may have moved.
                    if (refreshOverlay()) relayer()
                    return@execute
                }
                refreshOverlay()
                SourcedIndex.read(cacheFile, wanted)?.let {
                    publish(it.index(WordPrior.SHIPPED), wanted)
                    buildState = SwipeBuildState.READY
                }
            } catch (t: Throwable) {
                SwipeLog.error(TAG, "could not load the cached swipe index", t)
            }
        }
    }

    /**
     * Puts words learned since the last look into the published vocabulary. Returns immediately.
     *
     * Reads only the user's own dictionaries and walks no installed one. Publishes nothing when the
     * list of words is the same, and does nothing before there is an index to add them to: loading
     * or building one reads them anyway.
     */
    fun refreshPersonalWords() {
        executor.execute {
            try {
                if (base != null && refreshOverlay()) relayer()
            } catch (t: Throwable) {
                SwipeLog.error(TAG, "could not refresh the personal words", t)
            }
        }
    }

    /**
     * Calls [ask] if the vocabulary has to be built, and never if there is nothing to build it from.
     *
     * The whole question goes to the index thread. The caller is the main thread showing the
     * keyboard, where listing directories and hashing headers does not belong, and a cache still
     * loading there would read as "stale": behind it in the queue, the answer is the real one.
     * [ask] runs on the index thread too.
     */
    internal fun whenStale(ask: () -> Unit) {
        executor.execute {
            try {
                if (source.files().isEmpty()) buildState = SwipeBuildState.NOTHING_TO_INDEX
                else if (!isUpToDate()) ask()
            } catch (t: Throwable) {
                SwipeLog.error(TAG, "could not check the swipe index", t)
            }
        }
    }

    /**
     * Builds the index **on the calling thread**, returning whether there was anything to do.
     *
     * For the build service, whose whole purpose is to be the thread that holds this work while
     * Android leaves it alone. False means the service can stop: the vocabulary is already
     * current, there are no dictionaries, or another walk is in flight.
     */
    internal fun buildBlocking(): Boolean {
        if (!building.compareAndSet(false, true)) return false
        return try {
            val wanted = fingerprint()
            if (builtFor == wanted && current != null) false else loadOrBuild(wanted)
        } catch (t: Throwable) {
            buildState = SwipeBuildState.FAILED
            SwipeLog.error(TAG, "could not build the swipe index", t)
            false
        } finally {
            building.set(false)
        }
    }

    /**
     * Builds in the background, for when the installed dictionaries may have changed.
     *
     * The unprotected path: a walk here is on a daemon thread in a process Android kills freely.
     * It is the fallback for when the build service cannot be asked for, and what the keyboard did
     * everywhere before the service existed.
     */
    fun refresh() {
        executor.execute { buildBlocking() }
    }

    /** True when a build happened, false when there was nothing to do. */
    private fun loadOrBuild(wanted: String): Boolean {
        refreshOverlay()
        try {
            val files = source.files()
            if (files.isEmpty()) {
                // Nothing is coming, and saying "preparing" would be a promise nothing can keep.
                // Not cached and not published: importing a dictionary moves the fingerprint and
                // the next refresh builds for real.
                buildState = SwipeBuildState.NOTHING_TO_INDEX
                return false
            }
            SourcedIndex.read(cacheFile, wanted)?.let {
                publish(it.index(WordPrior.SHIPPED), wanted)
                buildState = SwipeBuildState.READY
                return true
            }
            var failed = false
            val sources = files.mapNotNull { file ->
                // One bad dictionary must not cost the user every other one.
                try {
                    source.wordsFrom(file)
                } catch (t: Throwable) {
                    failed = true
                    SwipeLog.error(TAG, "could not index ${file.name}; skipping it", t)
                    null
                }
            }
            val built = SourcedIndex.of(sources, WordPrior.SHIPPED, cap)
            if (built.words.isEmpty()) {
                // Dictionaries were installed and nothing came out of them. Either every walk
                // failed or they hold nothing indexable, and both are faults rather than answers.
                //
                // Neither published nor cached, and the two are equally important. Caching it
                // would make every later *process* trust the emptiness; publishing it sets
                // `builtFor`, which makes every later build in *this* process return early -- the
                // same hazard, in memory, which is why NOTHING_TO_INDEX does not publish either.
                // A transient failure would otherwise leave gestures dead for the life of an IME
                // process, which can be hours.
                buildState = SwipeBuildState.FAILED
                SwipeLog.error(TAG, "${files.size} dictionaries produced no words; not caching")
                return true
            }
            publish(built.index(WordPrior.SHIPPED), wanted)
            if (failed) {
                // Never persist a build that lost a dictionary. An empty or short index written
                // under the real fingerprint is read back and trusted on every later start, so a
                // walk that failed once would never be attempted again -- gesture typing silently
                // dead until the user re-imports a dictionary.
                buildState = SwipeBuildState.FAILED
                SwipeLog.error(TAG, "a dictionary failed to index; not caching this build")
                return true
            }
            buildState = SwipeBuildState.READY
            try {
                built.write(cacheFile, wanted)
            } catch (t: Throwable) {
                // A cache we could not write costs a slow next start, nothing more.
                SwipeLog.error(TAG, "could not persist the swipe index", t)
            }
            return true
        } catch (t: Throwable) {
            buildState = SwipeBuildState.FAILED
            SwipeLog.error(TAG, "could not build the swipe index; gestures will offer nothing", t)
            return true
        }
    }

    /** One assignment, so a decode in flight sees either the old index or the new one. The order
     *  matters: `builtFor` last, or a concurrent [refresh] could skip a build that never finished. */
    /**
     * The base, kept apart from what is published, so the personal words can be re-layered without
     * reading the cache or walking anything.
     */
    @Volatile private var base: WordIndex? = null
    @Volatile private var overlay: List<String> = emptyList()
    @Volatile private var overlayFor: String? = null

    /**
     * Rereads the personal words if their own fingerprint has moved.
     *
     * Returns whether the words themselves changed, so a caller holding a perfectly good base can
     * re-layer. The history file moves after nearly every use of the keyboard, mostly to count words
     * it already holds, and re-layering sorts the whole vocabulary.
     *
     * Synchronized, as are [relayer] and [publish]: the build service publishes from a thread of its
     * own, and re-layering an old base over its new one would undo the build.
     */
    @Synchronized private fun refreshOverlay(): Boolean {
        val source = personal ?: return false
        val wanted = PersonalWords.fingerprint(source)
        if (overlayFor == wanted) return false
        val words = PersonalWords.words(source)
        overlayFor = wanted
        if (words.toSet() == overlay.toSet()) return false
        overlay = words
        return true
    }

    /** Publishes the personal words onto an unchanged base. */
    @Synchronized private fun relayer() {
        val current = base ?: return
        publishLayered(PersonalWords.layered(current, overlay))
    }

    @Synchronized private fun publish(index: WordIndex, fingerprint: String) {
        base = index
        builtFor = fingerprint
        publishLayered(PersonalWords.layered(index, overlay))
    }

    private fun publishLayered(index: WordIndex) {
        current = index
        // Still on the index thread: whoever decodes gets to prepare here rather than inside the
        // first gesture.
        try {
            onIndex(index)
        } catch (t: Throwable) {
            SwipeLog.error(TAG, "preparing the index for decoding failed", t)
        }
    }

    private companion object {
        const val TAG = "SwipeIndexService"
        const val CACHE_NAME = "swipe-index.bin"
    }
}
