// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe.harness

import com.github.luben.zstd.ZstdInputStream
import java.io.File

/**
 * Reading a zstd-compressed batch, on the JVM only.
 *
 * Deliberately **not** in the shared source set: zstd-jni ships desktop native libraries and would
 * not load on a device, and the whole point of the shared set is that the on-device measurement
 * runs the same harness. The gesture-data project ships every batch compressed; nothing is ever
 * expanded beside the input, which is also how the licensed data stays out of this repository.
 */
fun parseZstBatch(file: File): List<RecordedGesture> =
    ZstdInputStream(file.inputStream().buffered()).use { SwipeHarness.parse(it) }
