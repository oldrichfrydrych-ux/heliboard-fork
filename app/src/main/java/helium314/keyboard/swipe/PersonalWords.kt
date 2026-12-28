// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import java.io.File
import java.security.MessageDigest

/**
 * The words the index could not see.
 *
 * Gesture typing walks `filesDir/dicts/<locale>` for `.dict` files. Every
 * `ExpandableBinaryDictionary` -- learned words, the Android personal dictionary, contacts and app
 * names -- writes instead to the **root** of `filesDir`, one level up and outside that walk. It was
 * never a filter: nothing ever looked in the directory those words are in, so none of them could be
 * swiped.
 *
 * ### Why they are a layer and not just more files to index
 *
 * `SwipeIndexService.fingerprint` is `name:length:lastModified` over the files it indexes, and the
 * cache is keyed by it. The user-history file is rewritten whenever the keyboard learns a word, so
 * adding it to that list would invalidate the cached index on **every new word** -- and the rebuild
 * it triggers is a word-by-word walk of every dictionary, 275 seconds over a hundred thousand
 * words. Minutes of CPU, repeatedly, for one word.
 *
 * So these live apart: their own small fingerprint, their own refresh, layered onto the base when an
 * index is published, and never written to the cache file. That last part is not an optimisation --
 * `swipe-index.bin` is a plain file of words in the clear, and persisting this would put a second
 * copy of the user's contacts on disk, outliving any change to the contacts setting.
 *
 * Nothing here needs to re-implement incognito. `InputLogic.performAdditionToUserHistoryDictionary`
 * returns before learning anything while incognito is on, so no word typed in incognito ever enters
 * the user-history dictionary, and none can reach this.
 */
internal object PersonalWords {

    /**
     * Every personal word, with one file's failure costing only that file.
     *
     * The design accepted a real risk in reading these files directly rather than adding a way to
     * enumerate the live dictionaries upstream: the app writes to them, and
     * `ExpandableBinaryDictionary` flushes asynchronously and can replace one under us. A torn read
     * is survivable precisely because this overlay is cheap to rebuild and is never cached -- unlike
     * the base, where a lost dictionary must never be written to disk.
     */
    fun words(source: DictionarySource): List<String> {
        val files = try {
            source.files()
        } catch (t: Throwable) {
            SwipeLog.error(TAG, "could not list the personal dictionaries", t)
            return emptyList()
        }
        val out = ArrayList<String>()
        for (file in files) {
            try {
                source.wordsFrom(file).words.mapTo(out) { it.first }
            } catch (t: Throwable) {
                SwipeLog.error(TAG, "could not read ${file.name}; skipping it", t)
            }
        }
        return out
    }

    /**
     * What the personal dictionaries hash to -- the same shape as the base's fingerprint, over its
     * own files only. Kept separate on purpose: see the note above about 275 seconds.
     */
    fun fingerprint(source: DictionarySource): String {
        val listing = try {
            source.files()
        } catch (t: Throwable) {
            SwipeLog.error(TAG, "could not list the personal dictionaries", t)
            emptyList()
        }
            .flatMap { dictionary ->
                // A directory's own time moves when a file is added, not when one is rewritten, so
                // it is the files inside that are stamped.
                val files = dictionary.listFiles()?.toList() ?: listOf(dictionary)
                files.map { "${dictionary.name}/${it.name}:${it.length()}:${it.lastModified()}" }
            }
            .sorted()
            .joinToString("|")
        return MessageDigest.getInstance("SHA-256").digest(listing.toByteArray())
            .joinToString("") { "%02x".format(it) }
    }

    /**
     * The base index plus the personal words it does not already hold.
     *
     * **Additive, and past the cap on purpose**: they evict no dictionary word and none evicts them,
     * so the index grows by the size of the user's own vocabulary.
     *
     * **Their own frequencies are not used.** A learned dictionary holds a few hundred words, so on
     * its own scale its top word would stand level with the most common word in Czech. A word the
     * dictionary knows keeps the dictionary's prior; any other gets [WordIndex.learnedPrior].
     */
    fun layered(base: WordIndex, overlay: List<String>): WordIndex = base.withLearned(overlay)

    private const val TAG = "PersonalWords"
}

/**
 * The four dictionaries the keyboard writes for itself, in the root of `filesDir`.
 *
 * Each is a **directory** named like a `.dict` file, holding a header and a body: that is how the
 * native code writes a dictionary it can update (`ver4_dict_buffers.cpp`), and it opens one by the
 * directory's path. An imported dictionary is a single file, which is what the base index looks for.
 *
 * Listed by name rather than by walking, so `dicts/` -- the directory the base index owns -- cannot
 * be swept in by accident, and so a file the user dropped into `filesDir` is never indexed either.
 *
 * Each is behind the setting that governs it. Contacts and app names are opt-in, and a user who has
 * turned contacts off has said they do not want them in the keyboard; putting them in the swipe
 * vocabulary would be the same leak by another route.
 */
internal class PersonalDictionaries(
    private val filesDir: File,
    private val usePersonalized: () -> Boolean,
    private val useContacts: () -> Boolean,
    private val useApps: () -> Boolean,
) : DictionarySource {

    override fun files(): List<File> {
        val wanted = buildList {
            if (usePersonalized()) {
                add(HISTORY_PREFIX)
                add(PERSONAL_PREFIX)
            }
            if (useContacts()) add(CONTACTS_PREFIX)
            if (useApps()) add(APPS_PREFIX)
        }
        if (wanted.isEmpty()) return emptyList()
        return filesDir.listFiles()
            ?.filter { file ->
                file.isDirectory && file.name.endsWith(".dict") && wanted.any { file.name.startsWith(it) }
            }
            .orEmpty()
    }

    override fun wordsFrom(file: File): SourceWords = IndexBuilder.fromDictionaryFile(file)

    private companion object {
        /**
         * The names do not match the words, which is worth spelling out.
         * `UserBinaryDictionary.NAME` is `"userunigram"` and that one is the *Android personal
         * dictionary*; the learned words sit under `UserHistoryDictionary.class.getSimpleName()`.
         * The backup patterns in `CLAUDE.md` list the two separately for the same reason.
         */
        const val HISTORY_PREFIX = "UserHistoryDictionary."
        const val PERSONAL_PREFIX = "userunigram."
        const val CONTACTS_PREFIX = "contacts."
        const val APPS_PREFIX = "apps."
    }
}
