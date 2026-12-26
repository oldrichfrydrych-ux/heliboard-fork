// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe.harness

/**
 * The one definition of what a real-index measurement is measured at.
 *
 * The phone builds the index and sweeps the caps; the JVM sweeps the scoring weights over the same
 * file at the same caps, and the two reports are then read row against row. That comparison is only
 * meaningful while both sides agree on the cap list, so the list lives here rather than once per
 * source set, where it could drift without either run noticing.
 *
 * [FINGERPRINT] carries [CAPS].max() for the same reason in the other direction. A serialised index
 * is only reusable for a sweep that stops at or below the cap it was built to, and an index built to
 * a smaller one would otherwise be read back, reused, and quietly leave the new cap's row out of the
 * report -- the cheapest possible way to publish a measurement that did not happen.
 */
object RealIndexFixture {

    /** The planned cap and the smaller ones a 50 ms p95 might demand, plus the one above it: recall
     *  was still climbing at 150 000 when it was measured on 2026-12-20, so the sweep has to see
     *  past where it stopped. */
    val CAPS = listOf(25_000, 50_000, 75_000, 100_000, 150_000, 300_000)

    /** How many gestures the measurement discards before counting, so a JIT or a cold cache is not
     *  charged to the decoder. Shared for the same reason as [CAPS]: the device report and the JVM
     *  sweep are read row against row, and a different warm-up makes them different measurements. */
    const val WARMUP = 150

    /** Ties `real-index.bin` to the cap it was built to. Not `recorded-batch-replay`, which is the
     *  fixture written from a batch's own vocabulary and is a different file and a different claim. */
    val FINGERPRINT = "on-device-measurement-cap-${CAPS.max()}"

    /** The index with frequencies and languages, uncut, that `SourcedIndexOnDeviceTest` leaves. */
    const val SOURCED_FINGERPRINT = "on-device-measurement-sourced-uncut"
}
