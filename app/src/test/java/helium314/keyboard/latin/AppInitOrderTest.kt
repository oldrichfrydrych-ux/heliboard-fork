// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.SubtypeSettings
import helium314.keyboard.latin.utils.prefs
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.RealObject
import org.robolectric.shadow.api.Shadow
import org.robolectric.util.ReflectionHelpers.ClassParameter
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertNotNull

/**
 * That [App] does not start loading subtypes before [Settings] has its context.
 *
 * The static initializer of `SettingsSubtype` asks [Settings] whether the device is a tablet. When
 * the two inits ran in parallel and [Settings] came second, the initializer threw, the class stayed
 * unusable for the life of the process, and the first thing to ask for a subtype crashed it.
 *
 * The shadows make [Settings] come second whenever [App] allows it, so the race has one outcome.
 */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [LateSettings::class, ObservedSubtypeSettings::class])
class AppInitOrderTest {

    @Test fun subtypesAreUsableHoweverLateSettingsAre() {
        // Robolectric has run App.onCreate by now
        val prefs = ApplicationProvider.getApplicationContext<App>().prefs()
        assertNotNull(SubtypeSettings.getSelectedSubtype(prefs))
    }
}

private val subtypesStarted = CountDownLatch(1)
private val subtypesDone = CountDownLatch(1)

/** Lets the subtypes go first, if they are not waiting for this. */
@Implements(Settings::class)
class LateSettings {
    companion object {
        @Implementation
        @JvmStatic
        fun init(context: Context) {
            if (subtypesStarted.await(1, TimeUnit.SECONDS))
                subtypesDone.await(30, TimeUnit.SECONDS)
            Shadow.directlyOn<Unit, Settings>(Settings::class.java, "init", ClassParameter.from(Context::class.java, context))
        }
    }
}

@Implements(SubtypeSettings::class)
class ObservedSubtypeSettings {
    @RealObject private lateinit var real: SubtypeSettings

    @Implementation
    fun init(context: Context) {
        subtypesStarted.countDown()
        try {
            Shadow.directlyOn<Unit, SubtypeSettings>(real, SubtypeSettings::class.java, "init", ClassParameter.from(Context::class.java, context))
        } finally {
            subtypesDone.countDown()
        }
    }
}
