// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import helium314.keyboard.latin.R
import java.util.concurrent.atomic.AtomicBoolean

/** Runs its action at most once, whatever the action does. A latch rather than a flag so a failed
 *  action does not reopen it: `onWindowShown` fires on every keyboard appearance, and a start the
 *  platform refuses must not be retried dozens of times an hour. */
internal class Once {
    private val done = AtomicBoolean(false)

    fun run(action: () -> Unit) {
        if (done.compareAndSet(false, true)) action()
    }
}

/**
 * Where the index walk runs, so Android leaves it alone while it does.
 *
 * Building the vocabulary costs **275 seconds per dictionary** on the phone this was measured on,
 * and the walk cannot be resumed — the native iteration token is an index into process-local state
 * that a new process rejects (see the design doc). A killed build is therefore a build lost
 * entirely, which makes "do not get killed" the whole strategy rather than one half of it.
 *
 * A foreground service and not `WorkManager`: the user has just turned a feature on and is waiting
 * for it, and a deferrable job may sit idle for hours.
 *
 * `START_NOT_STICKY` for the same reason the design has no checkpoint — there is nothing to resume,
 * so being restarted after a kill would only begin the 275 seconds again, unasked.
 */
class SwipeIndexBuildService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    /** Set while this service's own thread is walking, so a second start does not disturb it. */
    private val walking = AtomicBoolean(false)

    /** A start that arrived mid-walk: the walk loops once more rather than losing the request. */
    private val walkAgain = AtomicBoolean(false)

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Foreground first, and within a few seconds of the start, or the platform kills us for
        // not doing it. That means a start with no work to do still shows the notification for as
        // long as the fingerprint check takes; deciding first and going foreground afterwards
        // would race that deadline.
        val foreground = goForeground()
        when (startFor(foreground, alreadyBuilding = walking.get())) {
            Start.LET_THE_RUNNING_BUILD_FINISH -> {
                // Emphatically not stopSelf(): that stops the service outright, taking the
                // foreground status off a walk that has minutes to go, which is the one thing this
                // service exists to prevent. The running walk stops the service when it is done.
                walkAgain.set(true)
                SwipeLog.info(TAG, "a walk is already running; folded this request into it")
            }
            Start.BUILD_AFTER_STOPPING -> {
                // startForegroundService obliges us to enter the foreground within a few seconds
                // or stop. Catching the refusal does NOT discharge that -- the platform would
                // throw into the main thread and kill the IME process, taking the keyboard with
                // it. Stopping discharges it; then the walk runs unprotected, which is what the
                // keyboard did before this service existed.
                SwipeLog.error(TAG, "no foreground start; stopping the service, walking unprotected")
                stopSelf()
                walk(stopWhenDone = false)
            }
            Start.BUILD -> {
                SwipeLog.info(TAG, "running in the foreground")
                walk(stopWhenDone = true)
            }
        }
        return START_NOT_STICKY
    }

    private fun walk(stopWhenDone: Boolean) {
        walking.set(true)
        Thread({
            try {
                do {
                    walkAgain.set(false)
                    val worked = SwipeTyping.buildNow()
                    SwipeLog.info(TAG, if (worked) "the index build finished" else "nothing to build")
                } while (walkAgain.compareAndSet(true, false))
            } catch (t: Throwable) {
                SwipeLog.error(TAG, "the index build failed", t)
            } finally {
                walking.set(false)
                // Never outlive the work (the design's battery anti-goal). Already stopped on the
                // unprotected path, where stopping is what made the walk safe to start at all.
                if (stopWhenDone) stopSelf()
            }
        }, "swipe-index-service").start()
    }

    /**
     * True when the service is running in the foreground.
     *
     * Everything here can be refused by the platform — the notification channel, the permission,
     * the foreground start itself, which throws `ForegroundServiceStartNotAllowedException` from
     * API 34 when the app is not in a state allowed to start one. A throw out of here reaches
     * `onStartCommand` in the IME's own process, so it is caught and reported as a plain no.
     */
    internal fun goForeground(): Boolean = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) createChannel()
        startForeground(NOTIFICATION_ID, notification())
        true
    } catch (t: Throwable) {
        SwipeLog.error(TAG, "could not start in the foreground", t)
        false
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun createChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                getString(R.string.swipe_index_channel),
                // Low: this is housekeeping the user asked for, not news. No sound, no heads-up.
                NotificationManager.IMPORTANCE_LOW,
            )
        )
    }

    /**
     * No progress and no estimate, deliberately: per-word walk cost varies about threefold across
     * trie order, so anything extrapolated from early progress would be wrong by that much.
     */
    private fun notification(): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_settings_gesture)
            .setContentTitle(getString(R.string.swipe_index_channel))
            .setContentText(getString(R.string.swipe_index_preparing))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .build()

    /** What a start should do. Named so the reason each one exists survives in the call site. */
    internal enum class Start {
        /** Walk, protected by the foreground status. */
        BUILD,

        /**
         * Stop the service first, then walk unprotected.
         *
         * The stop is not optional: `startForegroundService` obliges the service to enter the
         * foreground or stop within a few seconds, and a caught refusal leaves that obligation
         * standing. Undischarged, the platform kills the IME process.
         */
        BUILD_AFTER_STOPPING,

        /** Do nothing at all — in particular do not stop the service out from under a live walk. */
        LET_THE_RUNNING_BUILD_FINISH,
    }

    companion object {
        private const val TAG = "SwipeIndexBuild"

        /** The start decision, separated from the `Service` so it can be tested without one. */
        internal fun startFor(foreground: Boolean, alreadyBuilding: Boolean): Start = when {
            alreadyBuilding -> Start.LET_THE_RUNNING_BUILD_FINISH
            foreground -> Start.BUILD
            else -> Start.BUILD_AFTER_STOPPING
        }
        private const val CHANNEL_ID = "swipe_index_build"
        private const val NOTIFICATION_ID = 0x5717

        /**
         * Asks for a build, returning whether the ask landed.
         *
         * Never throws: the caller is `onWindowShown`, on the main thread, and an exception there
         * takes the keyboard down with it. False means the caller should fall back to building on
         * its own thread — unprotected, but better than no vocabulary at all.
         *
         * A true is not a promise that the service ran in the foreground, only that the platform
         * accepted the start. Nothing synchronous can tell us more.
         */
        fun requestBuild(context: Context): Boolean = requestBuild {
            val intent = Intent(context, SwipeIndexBuildService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent)
            else context.startService(intent)
        }

        /** The catch, separated from the Android call so it can be tested without a framework. */
        internal fun requestBuild(start: () -> Unit): Boolean = try {
            start()
            true
        } catch (t: Throwable) {
            SwipeLog.error(TAG, "could not ask for an index build", t)
            false
        }
    }
}
