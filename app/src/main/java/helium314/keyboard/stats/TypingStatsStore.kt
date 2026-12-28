// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.stats

import android.content.Context
import helium314.keyboard.latin.utils.DeviceProtectedUtils
import helium314.keyboard.latin.utils.Log
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Calendar
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * One day's counts: a date and seven numbers.
 *
 * Nothing here can hold text, and that is the point rather than an accident. The hooks this feature
 * fills in are handed the committed word, the typed word and the previous-words context; the
 * counters take the boolean and drop the rest. `TypingStatsStoreTest.theStoredFormHoldsNoText`
 * asserts it from the serialised text, so a field added later has to pass the same test.
 */
@Serializable
data class DayCounts(
    val day: String,
    val swipes: Int = 0,
    val swipesUndone: Int = 0,
    val autocorrectsReverted: Int = 0,
    val snippetsExpanded: Int = 0,
    val snippetsReverted: Int = 0,
    val wordsTyped: Int = 0,
) {
    operator fun plus(other: DayCounts) = DayCounts(
        day = day,
        swipes = swipes + other.swipes,
        swipesUndone = swipesUndone + other.swipesUndone,
        autocorrectsReverted = autocorrectsReverted + other.autocorrectsReverted,
        snippetsExpanded = snippetsExpanded + other.snippetsExpanded,
        snippetsReverted = snippetsReverted + other.snippetsReverted,
        wordsTyped = wordsTyped + other.wordsTyped,
    )

    val isEmpty get() = this == DayCounts(day)
}

/**
 * Where the counts are kept: one small file, ninety days at most.
 *
 * ### Why a file and not a preference
 *
 * #23 made Android's backup an allow-list, and it names exactly
 * `<include domain="device_sharedpref" path="." />` -- the whole preferences directory. So counts
 * kept in any `SharedPreferences` file would travel to the cloud and to a new phone, which F2
 * forbids, while counts kept in a file are excluded by both rules files with no change to either.
 * `TypingStatsBackupTest` asserts that against the rules themselves.
 *
 * It is the opposite of where [helium314.keyboard.backup.AutoBackup] keeps its own state, and the
 * reason only shows up when you read those rules.
 */
object TypingStatsStore {

    const val KEEP_DAYS = 90

    private const val FILE_NAME = "typing-stats.json"
    private const val TAG = "TypingStats"

    private val json = Json { ignoreUnknownKeys = true }

    /** Where the counts are written. One thread, so that two writes cannot each read the file before
     *  the other has written it and lose the other's counts. */
    internal val writer: ExecutorService =
        Executors.newSingleThreadExecutor { task -> Thread(task, "typing-stats").apply { isDaemon = true } }

    /**
     * Today as `yyyy-MM-dd`.
     *
     * `Calendar` rather than `java.time`, and no `SimpleDateFormat`: core library desugaring is not
     * enabled in this project -- the `desugar_jdk_libs` dependency is declared but
     * `isCoreLibraryDesugaringEnabled` is not set -- so `LocalDate` would be an API 26 call at
     * minSdk 24. `Placeholders.kt` and `ThemeSlots.kt` already made the same choice. Formatting by
     * hand also keeps this allocation-free enough to be called once per committed word.
     */
    fun today(): String = format(Calendar.getInstance())

    private fun format(c: Calendar) = "%04d-%02d-%02d".format(
        c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH),
    )

    /**
     * The day [days] before [from], as a key, or null if [from] is not one.
     *
     * Via `Calendar`, so month and year ends are the calendar's problem rather than arithmetic on a
     * string.
     */
    internal fun dayBack(from: String, days: Int): String? {
        val parts = from.split("-").mapNotNull { it.toIntOrNull() }
        if (parts.size != 3) return null
        val c = Calendar.getInstance().apply {
            clear()
            set(parts[0], parts[1] - 1, parts[2])
            add(Calendar.DAY_OF_MONTH, -days)
        }
        return format(c)
    }

    /** Everything kept, oldest first. Unreadable for any reason reads as empty. */
    fun read(context: Context): List<DayCounts> =
        decode(runCatching { file(context).takeIf { it.isFile }?.readText() }.getOrNull() ?: "")

    /**
     * Adds [delta] to its day, drops anything past [KEEP_DAYS] and writes.
     *
     * Pruning on every write rather than in a pass of its own: the ninety days are then a property
     * of the only code that can grow the file, and cannot silently stop applying because nobody ran
     * the pass.
     *
     * Through a temporary file and a rename, as the swipe index does: a process killed half-way
     * through a direct write leaves JSON that reads as empty, and the next write makes that final.
     */
    @Synchronized
    fun record(context: Context, delta: DayCounts) {
        if (delta.isEmpty) return
        runCatching {
            val updated = pruned(merged(read(context), delta), today())
            val file = file(context)
            val temp = File(file.parentFile, file.name + ".tmp")
            temp.writeText(encode(updated))
            if (!temp.renameTo(file)) {
                temp.copyTo(file, overwrite = true)
                temp.delete()
            }
        }.onFailure { Log.w(TAG, "could not write the typing statistics", it) }
    }

    @Synchronized
    fun clear(context: Context) {
        runCatching { file(context).delete() }
            .onFailure { Log.w(TAG, "could not delete the typing statistics", it) }
    }

    private fun file(context: Context) = File(DeviceProtectedUtils.getFilesDir(context), FILE_NAME)

    internal fun pruned(days: List<DayCounts>, today: String): List<DayCounts> {
        val oldest = dayBack(today, KEEP_DAYS - 1) ?: return days
        return days.filter { it.day >= oldest }
    }

    internal fun merged(days: List<DayCounts>, delta: DayCounts): List<DayCounts> =
        if (days.none { it.day == delta.day }) (days + delta).sortedBy { it.day }
        else days.map { if (it.day == delta.day) it + delta else it }

    internal fun encode(days: List<DayCounts>): String = json.encodeToString(days)

    internal fun decode(text: String): List<DayCounts> =
        runCatching { json.decodeFromString<List<DayCounts>>(text) }.getOrDefault(emptyList())
}
