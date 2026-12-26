// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe.harness

import helium314.keyboard.swipe.SourcedIndex
import helium314.keyboard.swipe.WordIndex
import helium314.keyboard.swipe.WordPrior
import java.io.File

/**
 * The real-index sweep's two inputs, and the two ways it refuses to run blind.
 *
 * Both are named by environment variable and neither has a pointer-file fallback, unlike
 * [recordedDataDir]: a recorded-batch directory is configured once and lives for months, while
 * these two files are produced by one device run and replaced by the next. A stale path here would
 * not be a convenience, it would be a measurement of last week's index under this week's name.
 */
private fun namedFile(variable: String): File? =
    System.getenv(variable)?.takeIf { it.isNotBlank() }?.let(::File)

/** The serialised index `SwipeIndexOnDeviceTest` built on the phone, or null to skip. */
internal fun realIndexFile(): File? = namedFile("SWIPE_REAL_INDEX")

/** The recorded gestures that device run replayed, or null to skip. */
internal fun realGesturesFile(): File? = namedFile("SWIPE_REAL_GESTURES")

/**
 * The index in [file], or a thrown [IllegalStateException] naming it.
 *
 * [SourcedIndex.read] answers `null` for a file that does not exist, does not parse, was truncated, or
 * was written under another fingerprint — and an index built to a smaller cap carries another
 * fingerprint by construction, see [RealIndexFixture]. Every one of those is a fixture problem, and
 * a fixture problem that reads as "no data" becomes a sweep that reports nothing and passes. That
 * is not hypothetical: the on-device suite returned `OK (3 tests)` in 0.05 s twice on 2026-12-20,
 * because its own guard was a bare `return`.
 */
internal fun loadRealIndex(file: File): WordIndex =
    SourcedIndex.read(file, RealIndexFixture.FINGERPRINT)?.index(WordPrior.SHIPPED) ?: error(
        "${file.name} is not an index this sweep can read: missing, truncated, or built under a " +
            "fingerprint other than ${RealIndexFixture.FINGERPRINT}"
    )

/**
 * The records a recall figure may be computed from: active mode, and carrying a target word.
 *
 * Throwing on an empty result rather than returning it keeps a file of unlabelled gestures from
 * reporting top-1 `0.0`, which reads as a total regression rather than as an empty input.
 */
internal fun usableRecords(records: List<RecordedGesture>): List<RecordedGesture> {
    val usable = SwipeHarness.usable(records)
    check(usable.isNotEmpty()) {
        "none of the ${records.size} records is both in active mode and labelled with a target word"
    }
    return usable
}
