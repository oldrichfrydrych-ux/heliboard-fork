// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import android.content.Context
import android.os.Handler
import android.os.Looper
import helium314.keyboard.keyboard.Keyboard
import helium314.keyboard.latin.dictionary.Dictionary
import helium314.keyboard.latin.NgramContext
import helium314.keyboard.latin.common.ComposedData
import helium314.keyboard.latin.settings.Defaults
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.suggestions.SuggestionResults
import helium314.keyboard.latin.utils.prefs
import java.util.Locale

/**
 * Where the engine and its vocabulary live for the life of the process.
 *
 * A holder, because `Suggest` is constructed with nothing but a `DictionaryFacilitator` and has no
 * `Context`. Threading one through would mean changing `InputLogic`'s two constructors and
 * everything that calls them; `CLAUDE.md` asks for the smallest possible edit to shared files, and
 * this makes it two lines — one to start it, one to ask it. The keyboard already holds `Settings`
 * and `KeyboardSwitcher` this way.
 *
 * It holds the **application** context, not the service's, so it cannot outlive and leak one.
 *
 * Everything here is safe before [start]: the index is null until it is built, and the engine
 * answers a null index with no candidates. A gesture early in a cold start offers nothing, which is
 * the honest answer.
 */
object SwipeTyping {

    @Volatile private var service: SwipeIndexService? = null

    /** The application context, never the service's, so this cannot outlive and leak one. */
    @Volatile private var appContext: Context? = null

    /** One engine for the process. It reads the index through a function, so replacing the index
     *  does not replace the engine — and the engine keeps the decoder, which keeps the letter
     *  buckets and the cached path lengths that a gesture depends on being warm. */
    private val builtIn = BuiltInSwipeEngine(
        blockOffensive = { Settings.getValues()?.mBlockPotentiallyOffensive ?: true },
    ) { service?.index() }

    /**
     * Loads the vocabulary, once per process. Returns immediately.
     *
     * **Loads, not builds.** A cached index is milliseconds; building one is 275 seconds per
     * dictionary, and this runs in `onCreate`, before the keyboard is visible — too early for
     * anything to ask Android for a foreground service to protect that walk. The walk belongs to
     * [onKeyboardShown] and the build service.
     */
    fun start(context: Context) {
        if (service != null) return
        val application = context.applicationContext
        appContext = application
        // The engine prepares the new index on the index thread, not inside the first gesture.
        val started = SwipeIndexService(application) { builtIn.warm(it) }
        service = started
        started.loadCached()
    }

    /** Asked once per process, from every keyboard appearance. */
    private val buildRequested = Once()

    /**
     * The keyboard has become visible.
     *
     * This is the moment the index build is asked for, and not `onCreate`: from API 31 an app may
     * only start a foreground service while it is in a state the platform considers foreground, and
     * a showing keyboard is the closest an IME comes to one. Fires on every appearance — dozens of
     * times an hour — so the ask is latched.
     */
    fun onKeyboardShown(context: Context) {
        buildRequested.run { askForABuild(context.applicationContext) }
    }

    private val main by lazy { Handler(Looper.getMainLooper()) }

    private val refreshPersonalWords = Runnable { service?.refreshPersonalWords() }

    /**
     * The keyboard has gone away, which is when what was learned while it was up can join the swipe
     * vocabulary without anyone waiting.
     *
     * After a delay: the dictionaries are written to disk in the background at this same moment,
     * and looking at once would mostly find them as they were.
     */
    fun onKeyboardHidden() {
        main.removeCallbacks(refreshPersonalWords)
        main.postDelayed(refreshPersonalWords, PERSONAL_WORDS_DELAY_MILLIS)
    }

    /** Called when the installed dictionaries may have changed. Does nothing unless they really
     *  have — the fingerprint decides, inside the build. Not latched: a dictionary that changes
     *  mid-process is new work, however many times the keyboard has been shown. */
    fun refresh() {
        appContext?.let { askForABuild(it) }
    }

    /**
     * The service if it will take the work, this process's own thread if it will not.
     *
     * The fallback is what the keyboard did before the service existed — a daemon thread Android
     * may kill at any moment — so a device that refuses foreground services is no worse off than
     * it was, rather than left without a vocabulary entirely.
     */
    private fun askForABuild(application: Context) {
        // Asked here rather than inside the walk, because starting the service is not free: it
        // must go foreground within seconds of the start, so the notification is up before
        // anything has looked at a fingerprint. The question is answered on the index thread and
        // only a yes comes back to this one.
        val service = service ?: return
        service.whenStale {
            main.post { if (!SwipeIndexBuildService.requestBuild(application)) service.refresh() }
        }
    }

    /** Runs one build on the caller's thread, for the build service. True when there was work. */
    internal fun buildNow(): Boolean = service?.buildBlocking() ?: false

    /** The engine, which offers nothing until there is a vocabulary. */
    fun engine(): SwipeEngine = builtIn

    /**
     * Why gestures are offering nothing, for the settings screen to say.
     *
     * `PREPARING` before [start] — in a process where the keyboard has never run, nothing has been
     * built yet, and "preparing" is the honest answer rather than a fault.
     */
    fun state(): SwipeBuildState = service?.state() ?: SwipeBuildState.PREPARING

    /**
     * Which engine the user picked.
     *
     * Read per gesture rather than cached: `SharedPreferences` is an in-memory map once loaded, so
     * this is a lookup, and caching it would mean another thing to invalidate when the setting
     * changes. Defaults if it cannot be read at all — before [start], or if preferences are
     * unavailable — because the honest default is "decode when nothing else does", not "never".
     */
    private fun choice(): SwipeEngineChoice = try {
        val stored = appContext?.prefs()
            ?.getString(Settings.PREF_SWIPE_ENGINE, Defaults.PREF_SWIPE_ENGINE)
        SwipeEngineChoice.from(stored)
    } catch (t: Throwable) {
        SwipeEngineChoice.AUTO
    }

    /**
     * Whether the native decoder may be handed this gesture.
     *
     * The preference lives here, so this is where the question is answered — `Suggest.kt` is an
     * upstream file on the decode path and gets a one-expression change rather than a copy of the
     * preference read, its default and its `catch`.
     *
     * The flags are parameters rather than read here: `JniUtils.sHaveGestureLib` loads a native
     * library the moment it is touched, which a unit test cannot do, and the caller is already past
     * that boundary.
     */
    fun nativeMayBeCalled(policyPresent: Boolean, libraryPresent: Boolean): Boolean =
        choice().nativeMayBeCalled(policyPresent, libraryPresent)

    /**
     * Gesture suggestions for this gesture, or null when there are none.
     *
     * Null rather than an empty result so the caller can tell "the decoder had nothing" from "the
     * decoder was not asked", and fall back to what it had either way. Never throws: the engine
     * swallows its own failures, and this adds the conversion, which cannot.
     */
    fun resultsFor(
        composedData: ComposedData,
        keyboard: Keyboard,
        ngramContext: NgramContext,
        locale: Locale,
        nativeAnswered: Boolean,
        probability: (String) -> Int = { Dictionary.NOT_A_PROBABILITY },
    ): SuggestionResults? {
        if (!composedData.mIsBatchMode) return null
        val choice = choice()
        val builtInAnswers = choice.builtInAnswers(nativeAnswered)
        // One line per gesture, because from outside the keyboard four quite different situations
        // look identical -- the suggestion strip is empty in all of them. The engine was not asked;
        // the engine was asked and found nothing; the vocabulary is still being built; the native
        // policy answered with silence. Without this, telling them apart means guessing, and the
        // spec's three measurement runs would have nothing to key on either.
        //
        // No decoded text here, ever: logcat is readable by anyone with adb, and what someone typed
        // is theirs. Counts and states only.
        SwipeLog.debug(TAG) {
            "gesture: engine=${choice.stored} nativeAnswered=$nativeAnswered" +
                " builtInAnswers=$builtInAnswers state=${state()} locale=$locale"
        }
        if (!builtInAnswers) return null
        val pointers = composedData.mInputPointers
        val points = GesturePoints.pointsFrom(
            pointers.xCoordinates, pointers.yCoordinates, pointers.times,
            pointers.pointerIds, pointers.pointerSize,
        )
        val results = resultsWith(builtIn, points, keyboard, ngramContext, locale, probability)
        // How many candidates survived, not which: a count says whether the decoder had anything,
        // and "nothing" is the answer we keep failing to distinguish from "never ran".
        SwipeLog.debug(TAG) { "gesture: builtIn offered ${results?.size ?: 0} from ${points.size} points" }
        return results
    }

    /**
     * The decode and the conversion, with nothing allowed out.
     *
     * Separated so it can be tested with an engine that throws. **`Throwable`, not `Exception`**:
     * the IME's own net one level up is `catch (Exception)`, so an `OutOfMemoryError` from these
     * allocations or a class-initialisation failure would kill the keyboard rather than cost a
     * gesture. That net is the stated invariant of this whole module, and it was missing from its
     * only entry point.
     */
    internal fun resultsWith(
        engine: SwipeEngine,
        points: List<SwipePoint>,
        keyboard: Keyboard,
        ngramContext: NgramContext,
        locale: Locale,
        probability: (String) -> Int = { Dictionary.NOT_A_PROBABILITY },
    ): SuggestionResults? = try {
        if (points.size < 2) null
        else {
            val candidates = engine.decode(points, keyboard, SwipeSuggestions.DECODE_WIDTH)
            if (candidates.isEmpty()) null
            else {
                // Re-ranked wide, handed over whole: resultsFrom builds a TreeSet of CAPACITY that
                // keeps the best by score, so the cut to three happens there, on the adjusted
                // numbers, and nothing here has to do it.
                val ranked = SwipeContextRanker.reranked(candidates, ngramContext.isValid, probability)
                SwipeSuggestions.resultsFrom(ranked, ngramContext, locale)
            }
        }
    } catch (t: Throwable) {
        SwipeLog.error(TAG, "could not turn a gesture into suggestions", t)
        null
    }

    private const val TAG = "SwipeTyping"

    private const val PERSONAL_WORDS_DELAY_MILLIS = 2_000L
}
