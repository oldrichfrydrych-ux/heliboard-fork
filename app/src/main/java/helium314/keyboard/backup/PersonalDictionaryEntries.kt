// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.backup

import android.content.Context
import android.provider.UserDictionary
import helium314.keyboard.latin.common.LocaleUtils.constructLocale
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * One word of the personal dictionary, as the backup carries it.
 *
 * [locale] is the provider's own locale string -- `Locale.toString()`, so `cs_CZ` and not the `cs-CZ`
 * of a language tag -- because that is what the `LOCALE` column holds and a backup should hand back
 * exactly what it took. `null` means every locale, which is the provider's historical spelling of
 * "all" and is never the empty string.
 */
@Serializable
data class PersonalWord(
    val word: String,
    val shortcut: String? = null,
    val frequency: Int = DEFAULT_FREQUENCY,
    val locale: String? = null,
) {
    companion object {
        /** What `UserDictionary.Words.addWord` uses when nothing else is said. */
        const val DEFAULT_FREQUENCY = 250
    }
}

/**
 * The personal dictionary, as one entry in the encrypted backup.
 *
 * It is here rather than in the file-pattern list because it is not in the keyboard's files at all:
 * the words the user adds by hand live in Android's own `UserDictionary.Words` provider, and what
 * sits in `filesDir` is `userunigram.<locale>.dict/`, a cache the keyboard rebuilds from that
 * provider. Restoring a stale copy of a cache onto a new phone would be worse than restoring
 * nothing, so the backup carries the words themselves.
 *
 * The provider calls mirror `settings/screens/PersonalDictionaryScreen.kt`, which reads and writes
 * the same rows for the settings screen. This is a copy in the fork's own file rather than an export
 * of that screen's private functions, so a merge from upstream cannot take it with it.
 */
object PersonalDictionaryEntries {

    /** The entry a restore looks for. Part of the file format: do not rename it. */
    const val ENTRY_NAME = "personal_dictionary.json"

    private val json = Json { ignoreUnknownKeys = true }

    fun toJson(words: List<PersonalWord>): String = json.encodeToString(words)

    /** @throws kotlinx.serialization.SerializationException if this is not a word list. */
    fun fromJson(text: String): List<PersonalWord> = json.decodeFromString(text)

    /**
     * Those of [incoming] the provider does not already hold, by word, shortcut and locale.
     *
     * The frequency is left out of that comparison on purpose: it is the keyboard's own weighting,
     * not something the user typed, so a word whose weight has merely moved is the same word and
     * re-adding it would leave two rows where there was one.
     */
    fun missing(existing: List<PersonalWord>, incoming: List<PersonalWord>): List<PersonalWord> {
        val have = existing.mapTo(mutableSetOf()) { Triple(it.word, it.shortcut, it.locale) }
        return incoming.filter { Triple(it.word, it.shortcut, it.locale) !in have }
    }

    /** Every word in the provider, whatever its locale. Empty when it cannot be read. */
    fun read(context: Context): List<PersonalWord> {
        val projection = arrayOf(
            UserDictionary.Words.WORD,
            UserDictionary.Words.SHORTCUT,
            UserDictionary.Words.FREQUENCY,
            UserDictionary.Words.LOCALE,
        )
        val cursor = runCatching {
            context.contentResolver.query(UserDictionary.Words.CONTENT_URI, projection, null, null, null)
        }.getOrNull() ?: return emptyList()

        return cursor.use {
            val word = it.getColumnIndexOrThrow(UserDictionary.Words.WORD)
            val shortcut = it.getColumnIndexOrThrow(UserDictionary.Words.SHORTCUT)
            val frequency = it.getColumnIndexOrThrow(UserDictionary.Words.FREQUENCY)
            val locale = it.getColumnIndexOrThrow(UserDictionary.Words.LOCALE)
            buildList {
                while (it.moveToNext()) {
                    val text = it.getString(word) ?: continue
                    add(
                        PersonalWord(
                            word = text,
                            shortcut = it.getString(shortcut)?.ifEmpty { null },
                            frequency = it.getInt(frequency),
                            locale = it.getString(locale)?.ifEmpty { null },
                        )
                    )
                }
            }
        }
    }

    /**
     * Adds those of [words] the provider does not already hold.
     *
     * @return how many were added, which is what the screen reports to the user.
     */
    fun write(context: Context, words: List<PersonalWord>): Int {
        val toAdd = missing(read(context), words)
        for (entry in toAdd) {
            UserDictionary.Words.addWord(
                context,
                entry.word,
                entry.frequency,
                entry.shortcut,
                entry.locale?.constructLocale(),
            )
        }
        return toAdd.size
    }
}
