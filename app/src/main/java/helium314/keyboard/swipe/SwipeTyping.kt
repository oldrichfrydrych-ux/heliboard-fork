// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import android.content.Context
import helium314.keyboard.keyboard.Keyboard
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
    private val builtIn: SwipeEngine = BuiltInSwipeEngine { service?.index() }

    /** Starts the vocabulary building, once per process. Returns immediately; the build happens on
     *  its own thread and the index appears when it is ready. */
    fun start(context: Context) {
        if (service != null) return
        val application = context.applicationContext
        appContext = application
        val started = SwipeIndexService(application)
        service = started
        started.refresh()
    }

    /** Called when the installed dictionaries may have changed. Does nothing unless they really
     *  have — the fingerprint decides. */
    fun refresh() {
        service?.refresh()
    }

    /** The engine, which offers nothing until there is a vocabulary. */
    fun engine(): SwipeEngine = builtIn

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
    ): SuggestionResults? {
        if (!composedData.mIsBatchMode) return null
        if (!choice().builtInAnswers(nativeAnswered)) return null
        val pointers = composedData.mInputPointers
        val points = GesturePoints.pointsFrom(
            pointers.xCoordinates, pointers.yCoordinates, pointers.times,
            pointers.pointerIds, pointers.pointerSize,
        )
        if (points.size < 2) return null
        val candidates = builtIn.decode(points, keyboard, SwipeSuggestions.CAPACITY)
        if (candidates.isEmpty()) return null
        return SwipeSuggestions.resultsFrom(candidates, ngramContext, locale)
    }
}
