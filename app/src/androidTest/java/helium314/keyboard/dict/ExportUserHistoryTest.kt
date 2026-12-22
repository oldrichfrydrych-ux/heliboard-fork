// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.dict

import androidx.test.platform.app.InstrumentationRegistry
import com.android.inputmethod.latin.BinaryDictionary
import helium314.keyboard.latin.makedict.DictIO
import org.junit.Test
import java.io.BufferedWriter
import java.io.File
import java.io.FileWriter
import java.util.Locale
import kotlin.test.assertTrue

/**
 * Exports the Czech user-history dictionary off the phone, so the built next-word table can be
 * measured against what Olda actually typed.
 *
 * This is the keyboard's own Debug → "Export dynamic dictionaries" button, as a test, because the
 * history lives in `/data/data/cz.olda.keyboard.debug/files/` and no installable variant here is
 * debuggable -- `adb` cannot read it, but the instrumented build runs *as* the app and can.
 *
 * It writes counts, never content. The export itself is a record of one person's typing: it belongs
 * outside the repository and is never folded into a built dictionary, only measured against. See
 * `tools/dict/README.md`.
 */
class ExportUserHistoryTest {

    @Test fun exportsTheCzechUserHistory() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext

        // A dynamic dictionary is a directory of two files, named <type>.<language-tag>.dict.
        val all = context.filesDir.listFiles { file ->
            file.isDirectory && file.name.startsWith("$HISTORY.") && file.name.endsWith(".dict")
        }.orEmpty().sortedBy { it.name }

        val report = StringBuilder("# Exported user history\n")
        report.appendLine("history dictionaries present: ${all.map { it.name }}")

        val czech = all.filter { it.name.removePrefix("$HISTORY.").lowercase().startsWith("cs") }
        report.appendLine("Czech among them: ${czech.map { it.name }}")

        val outDir = File(context.getExternalFilesDir(null), "history").also { it.mkdirs() }
        val written = czech.map { dir ->
            // Mirrors DebugScreen: of the constructor arguments only the path matters for reading.
            val dict = BinaryDictionary(dir.absolutePath, 0, dir.length(), false, Locale.ROOT, "", false)
            val target = File(outDir, "${dir.name}.combined")
            try {
                BufferedWriter(FileWriter(target)).use { DictIO.writeCombinedDictionary(it, dict) }
            } finally {
                dict.close()
            }
            val lines = target.readLines()
            report.appendLine(
                "${dir.name}: ${lines.count { it.startsWith(" word=") }} words, " +
                    "${lines.count { it.startsWith("  bigram=") }} pairs, " +
                    "${target.length()} bytes -> history/${target.name}"
            )
            target
        }

        File(context.getExternalFilesDir(null), REPORT).writeText(report.toString())

        assertTrue(
            written.isNotEmpty() && written.all { it.length() > 0 },
            "nothing was exported -- see $REPORT for what the keyboard actually holds",
        )
    }

    private companion object {
        /** `UserHistoryDictionary.NAME`, which is that class's own simple name. */
        const val HISTORY = "UserHistoryDictionary"
        const val REPORT = "history-export-report.txt"
    }
}
