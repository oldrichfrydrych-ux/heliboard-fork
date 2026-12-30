// SPDX-License-Identifier: Apache-2.0 AND GPL-3.0-only
package helium314.keyboard.latin

import android.app.Application
import android.content.Context
import android.os.Build
import helium314.keyboard.keyboard.emoji.SupportedEmojis
import helium314.keyboard.backup.AutoBackup
import helium314.keyboard.latin.define.DebugFlags
import helium314.keyboard.latin.dictionary.ExpandableDictionaryUtils
import helium314.keyboard.latin.settings.Defaults
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.FoldableUtils
import helium314.keyboard.latin.utils.LayoutUtilsCustom
import helium314.keyboard.latin.utils.Log
import helium314.keyboard.latin.utils.SubtypeSettings
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.latin.utils.upgradeToolbarPrefs
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        app = this
        val ctx: Context = this
        DebugFlags.init(this) // needed by several other inits, so do it first

        // The handler is what keeps the process's shared worker pool alive.
        //
        // Without one, an exception from any job below reaches the worker thread's
        // UncaughtExceptionHandler. Under Robolectric that handler belongs to a sandbox that may
        // already have been torn down and throws NPE itself, and the worker thread dies.
        // `Dispatchers.Default` sizes its pool from the processor count, so on a four-core machine
        // four such deaths empty it -- and every later `joinAll` below blocks forever. That is the
        // CI hang: output stops about a minute into the suite and the job sits until GitHub's
        // six-hour timeout kills it, leaving orphaned java processes. Reproduced on a 22-core
        // machine with -PfourCores, which is in app/build.gradle.kts for exactly that purpose.
        //
        // It is not only a test concern. On a device the same exception would kill one of the
        // process's shared Default workers for good, and nothing here needs that to happen:
        // these jobs are init work whose failure is already survivable, since `launch` + `join`
        // never rethrew it in the first place.
        val failures = CoroutineExceptionHandler { _, t -> Log.w("App", "init job failed", t) }
        val scope = CoroutineScope(Dispatchers.Default + failures)
        // other inits can be in parallel, except what depends on SubtypeSettings
        val jobs = listOf(
            scope.launch {
                // Tactus: first, because loading subtypes asks Settings whether this is a tablet. In a job
                // of its own it could come second, which left SettingsSubtype unusable and crashed.
                Settings.init(ctx)
                SubtypeSettings.init(ctx)
                RichInputMethodManager.init(ctx)
                checkVersionUpgrade(ctx)
            },
            scope.launch { FoldableUtils.init(ctx) },
            // upgrade toolbar on every debug apk start because we may work on adding a new toolbar key
            scope.launch { if (BuildConfig.DEBUG) upgradeToolbarPrefs(prefs()) },
            scope.launch { transferOldPinnedClips(ctx) }, // todo: remove in a few months, maybe end 2026
            scope.launch { Defaults.initDynamicDefaults(ctx) }
        )
        runBlocking { jobs.joinAll() } // word should be finished before anything else is started

        scope.launch { // do some uncritical work in background for faster startup
            // Tactus: after the init jobs above on purpose. checkVersionUpgrade writes preferences,
            // and watching from before it would schedule a backup on every upgraded start.
            AutoBackup.watch(this@App)
            SupportedEmojis.load(this@App)
            ExpandableDictionaryUtils.initUpToDateDicts(this@App)
            LayoutUtilsCustom.removeMissingLayouts(this@App)
            val packageInfo = packageManager.getPackageInfo(packageName, 0)
            @Suppress("DEPRECATION")
            Log.i(
                "startup", "Starting ${applicationInfo.processName} version ${packageInfo.versionName} (${
                    packageInfo.versionCode
                }) on Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})"
            )
        }
    }

    companion object {
        private var app: App? = null
        // Tactus: upstream clears this on the first read, because JniUtils was the only reader and
        // needs it once. The automatic backup and the typing statistics ask every time, and got
        // null. Holding the Application is not a leak: it lives exactly as long as the process.
        fun getApp(): App? = app
    }
}
