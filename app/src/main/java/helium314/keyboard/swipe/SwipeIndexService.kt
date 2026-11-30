// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import android.content.Context
import helium314.keyboard.latin.dictionary.DictionaryInfoUtils

import java.io.File
import java.security.MessageDigest
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/**
 * Where the vocabulary comes from, and the one seam that keeps the native walk testable.
 *
 * `BinaryDictionary` needs the native library, so [wordsFrom] cannot run in a unit test — but
 * everything around it can, and does.
 */
internal interface DictionarySource {
    /** The dictionary files to index, in whatever order the filesystem gives them. */
    fun files(): List<File>

    /** The most probable indexable words in one dictionary. Slow: trie order, two JNI calls and a
     *  full `WordProperty` per word. */
    fun wordsFrom(file: File): List<IndexedWord>
}

/** The dictionaries the user actually has, from the per-locale cache directories the rest of the
 *  keyboard reads. No download, no bundled asset, no licensing question — and Czech arrives the
 *  moment its `.dict` is imported. */
internal class InstalledDictionaries(private val context: Context) : DictionarySource {
    override fun files(): List<File> =
        DictionaryInfoUtils.getCacheDirectories(context)
            .flatMap { dir -> dir.listFiles()?.filter { it.isFile && it.name.endsWith(".dict") }.orEmpty() }

    override fun wordsFrom(file: File): List<IndexedWord> = IndexBuilder.fromDictionaryFile(file)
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
) {
    constructor(context: Context, onIndex: (WordIndex) -> Unit = {}) : this(
        InstalledDictionaries(context),
        File(context.filesDir, CACHE_NAME),
        Executors.newSingleThreadExecutor { task ->
            Thread(task, "swipe-index").apply { isDaemon = true }
        },
        onIndex,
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
     * What the current set of dictionaries hashes to: each file's name, length and modification
     * time, sorted so the filesystem's order cannot change the answer.
     *
     * Cheap enough to compute on every start, and it moves whenever a dictionary is added, removed
     * or replaced — which is the only kind of staleness that matters.
     */
    fun fingerprint(): String {
        val listing = source.files()
            .map { "${it.name}:${it.length()}:${it.lastModified()}" }
            .sorted()
            .joinToString("|")
        val digest = MessageDigest.getInstance("SHA-256").digest(listing.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }
    }

    /**
     * Makes sure the index matches the dictionaries, loading or building it in the background.
     *
     * Does nothing when the vocabulary has not moved since the last build, so it is safe to call on
     * every start and whenever a dictionary changes. All the I/O — the cache read included — happens
     * on the executor, so no caller ever waits.
     */
    fun refresh() {
        // Everything, the fingerprint included, on the executor. Computing it means listing the
        // dictionary directories, a `stat` per file and a SHA-256 provider lookup, and the caller
        // is `LatinIME.onCreate` on the main thread.
        executor.execute {
            val wanted = fingerprint()
            if (builtFor == wanted && current != null) return@execute
            loadOrBuild(wanted)
        }
    }

    private fun loadOrBuild(wanted: String) {
        try {
            val files = source.files()
            if (files.isEmpty()) {
                // Nothing is coming, and saying "preparing" would be a promise nothing can keep.
                // Not cached and not published: importing a dictionary moves the fingerprint and
                // the next refresh builds for real.
                buildState = SwipeBuildState.NOTHING_TO_INDEX
                return
            }
            WordIndex.read(cacheFile, wanted)?.let {
                publish(it, wanted)
                buildState = SwipeBuildState.READY
                return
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
            val built = IndexBuilder.merge(sources)
            publish(built, wanted)
            if (failed) {
                // Never persist a build that lost a dictionary. An empty or short index written
                // under the real fingerprint is read back and trusted on every later start, so a
                // walk that failed once would never be attempted again -- gesture typing silently
                // dead until the user re-imports a dictionary.
                buildState = SwipeBuildState.FAILED
                SwipeLog.error(TAG, "a dictionary failed to index; not caching this build")
                return
            }
            buildState = SwipeBuildState.READY
            try {
                built.write(cacheFile, wanted)
            } catch (t: Throwable) {
                // A cache we could not write costs a slow next start, nothing more.
                SwipeLog.error(TAG, "could not persist the swipe index", t)
            }
        } catch (t: Throwable) {
            buildState = SwipeBuildState.FAILED
            SwipeLog.error(TAG, "could not build the swipe index; gestures will offer nothing", t)
        }
    }

    /** One assignment, so a decode in flight sees either the old index or the new one. The order
     *  matters: `builtFor` last, or a concurrent [refresh] could skip a build that never finished. */
    private fun publish(index: WordIndex, fingerprint: String) {
        current = index
        builtFor = fingerprint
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
