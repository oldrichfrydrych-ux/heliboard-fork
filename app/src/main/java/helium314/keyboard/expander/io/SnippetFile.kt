// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander.io

import helium314.keyboard.expander.Snippet
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive

/** What [SnippetFile.decode] made of a file's text. */
sealed interface SnippetFileRead {
    /** The file was read. May be empty: a file holding no snippets is a valid file. */
    data class Snippets(val snippets: List<Snippet>) : SnippetFileRead

    /** The file names format version [version], which this build does not know how to read. */
    data class TooNew(val version: Int) : SnippetFileRead

    /** Nothing could be made of the file, so nothing is imported from it. */
    data object Unreadable : SnippetFileRead
}

/**
 * The snippet file a person can carry between devices, hand to someone else, or open in a text
 * editor: [Snippet]'s own field names, pretty-printed, wrapped in a format version.
 *
 * ```json
 * { "version": 2, "snippets": [ { "trigger": ";zj", "expansion": "Zjištění: " } ] }
 * ```
 *
 * A **bare array** of snippets is read too, as version 1 — that is the shape the preference itself
 * holds, and the shape someone writing one by hand is likeliest to produce.
 *
 * A file whose version is **higher** than [VERSION] is refused rather than read with its unknown
 * fields dropped: dropping them would turn a newer export into a lossy import, and the person would
 * have no way to tell. Anything else that cannot be read imports **nothing** — half a library and
 * a shrug is worse than a refusal, because re-importing then collides with itself.
 */
object SnippetFile {
    /** The file format's version, not the app's. Raise it only for a change that an older build
     *  could not read faithfully.
     *
     *  2: [Snippet.apps], which an older build would drop, turning a snippet kept to one app into
     *  one that expands everywhere. */
    const val VERSION = 2

    /** Only for writing: reading takes `snippets` straight off the parsed object, so a hand-written
     *  file that forgot `version` is still read rather than refused for a missing field. */
    @Serializable
    private data class Wrapper(val version: Int, val snippets: List<Snippet>)

    private val json = Json {
        prettyPrint = true
        prettyPrintIndent = "  "
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = false
    }

    fun encode(snippets: List<Snippet>): String = json.encodeToString(Wrapper(VERSION, snippets))

    fun decode(text: String): SnippetFileRead = try {
        when (val root = json.parseToJsonElement(text)) {
            is JsonArray -> SnippetFileRead.Snippets(json.decodeFromJsonElement(root))
            is JsonObject -> {
                val version = root["version"]?.jsonPrimitive?.int ?: VERSION
                val array = root["snippets"]
                when {
                    version > VERSION -> SnippetFileRead.TooNew(version)
                    array == null -> SnippetFileRead.Unreadable
                    else -> SnippetFileRead.Snippets(json.decodeFromJsonElement(array))
                }
            }
            else -> SnippetFileRead.Unreadable
        }
    } catch (_: Exception) {
        // Every way a file can be malformed arrives here as an exception of kotlinx's choosing, and
        // they all mean the same thing to the person: this file was not imported.
        SnippetFileRead.Unreadable
    }
}
