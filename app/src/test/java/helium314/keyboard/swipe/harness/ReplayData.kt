// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe.harness

import java.io.File

/**
 * Where the recorded gesture batches are, or null to skip.
 *
 * `SWIPE_DATA_DIR` is the documented way, but a Gradle test JVM inherits its environment from
 * whichever daemon happens to be alive, so a variable exported for one invocation may never reach
 * it. [POINTER] is the reliable way: a git-ignored one-line file holding the path. Tests run with
 * `app/` as their working directory, hence the `../`.
 *
 * Null keeps the recordings out of this repository and `./gradlew test` fast: every test that reads
 * them is off until someone says where they are.
 */
internal const val POINTER = "../.superpowers/swipe-data-dir.txt"

internal fun recordedDataDir(): File? {
    System.getenv("SWIPE_DATA_DIR")?.takeIf { it.isNotBlank() }?.let { return File(it) }
    val pointer = File(POINTER)
    if (!pointer.isFile) return null
    return pointer.readLines().firstOrNull { it.isNotBlank() }?.trim()?.let(::File)
}

/** The batches in [dir], newest-named last. */
internal fun batchesIn(dir: File): List<File> =
    dir.listFiles { f: File -> f.name.endsWith(".json.zst") }?.sortedBy { it.name }.orEmpty()
