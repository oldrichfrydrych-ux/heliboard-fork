// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.theming.motion

import android.content.Context
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.theming.KbTheme
import helium314.keyboard.theming.MotionTokens
import helium314.keyboard.theming.ThemeStore
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class MotionSpecTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    /** Robolectric resets neither HeliBoard's SharedPreferences nor Settings.Global between test
     *  methods, so clear both. Same reason as [helium314.keyboard.theming.ThemeStoreTest]. */
    @BeforeTest fun clearMotionState() {
        val prefs = context.prefs()
        prefs.edit {
            prefs.all.keys
                .filter { it.startsWith("theme_bundle_") || it == Settings.PREF_THEME_COLORS }
                .forEach { remove(it) }
        }
        android.provider.Settings.Global.putFloat(
            context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    }

    @Test fun profileNamesResolve() {
        assertEquals(MotionProfile.EXPRESSIVE, MotionSpec.profileOf("expressive"))
        assertEquals(MotionProfile.STANDARD, MotionSpec.profileOf("standard"))
        assertEquals(MotionProfile.NONE, MotionSpec.profileOf("none"))
    }

    // the presets already on Olda's phone write "soft"
    @Test fun softIsAnAliasForExpressive() {
        assertEquals(MotionProfile.EXPRESSIVE, MotionSpec.profileOf("soft"))
    }

    // Review Focus 1: a .kbtheme is a text file somebody can edit by hand
    @Test fun profileNamesAreCaseAndSpaceInsensitive() {
        assertEquals(MotionProfile.STANDARD, MotionSpec.profileOf(" Standard "))
        assertEquals(MotionProfile.EXPRESSIVE, MotionSpec.profileOf("SOFT"))
    }

    @Test fun unknownAndMissingProfilesFallBackToExpressive() {
        assertEquals(MotionProfile.EXPRESSIVE, MotionSpec.profileOf("bouncy"))
        assertEquals(MotionProfile.EXPRESSIVE, MotionSpec.profileOf(null))
        assertEquals(MotionProfile.EXPRESSIVE, MotionSpec.profileOf(""))
    }

    // Review Focus 2: stiffness / 0f is infinite, stiffness / NaN is NaN, and
    // SpringAnimation with either never settles
    @Test fun multiplierIsClampedAndNonFiniteBecomesOne() {
        assertEquals(1.0f, MotionSpec.multiplierOf(null))
        assertEquals(1.0f, MotionSpec.multiplierOf(Float.NaN))
        assertEquals(1.0f, MotionSpec.multiplierOf(Float.POSITIVE_INFINITY))
        assertEquals(0.5f, MotionSpec.multiplierOf(0f))
        assertEquals(0.5f, MotionSpec.multiplierOf(-2f))
        assertEquals(3.0f, MotionSpec.multiplierOf(99f))
        assertEquals(1.75f, MotionSpec.multiplierOf(1.75f))
    }

    // the numbers are material3's own generated tokens, v0_14_0
    @Test fun expressiveTableMatchesTheTokens() {
        val m = Motion(MotionProfile.EXPRESSIVE, 1f, true)
        assertEquals(SpringSpec(0.6f, 800f), m.spec(SpringRole.SPATIAL_FAST))
        assertEquals(SpringSpec(0.8f, 380f), m.spec(SpringRole.SPATIAL_DEFAULT))
        assertEquals(SpringSpec(0.8f, 200f), m.spec(SpringRole.SPATIAL_SLOW))
        assertEquals(SpringSpec(1.0f, 3800f), m.spec(SpringRole.EFFECTS_FAST))
        assertEquals(SpringSpec(1.0f, 1600f), m.spec(SpringRole.EFFECTS_DEFAULT))
        assertEquals(SpringSpec(1.0f, 800f), m.spec(SpringRole.EFFECTS_SLOW))
    }

    @Test fun standardDiffersOnlyInSpatialSprings() {
        val m = Motion(MotionProfile.STANDARD, 1f, true)
        assertEquals(SpringSpec(0.9f, 1400f), m.spec(SpringRole.SPATIAL_FAST))
        assertEquals(SpringSpec(0.9f, 700f), m.spec(SpringRole.SPATIAL_DEFAULT))
        assertEquals(SpringSpec(0.9f, 300f), m.spec(SpringRole.SPATIAL_SLOW))
        assertEquals(SpringSpec(1.0f, 3800f), m.spec(SpringRole.EFFECTS_FAST))
    }

    // period goes as 1/sqrt(stiffness), so k times slower is stiffness / k^2
    @Test fun multiplierDividesStiffnessByItsSquare() {
        val m = Motion(MotionProfile.EXPRESSIVE, 2f, true)
        assertEquals(SpringSpec(0.8f, 95f), m.spec(SpringRole.SPATIAL_DEFAULT))
        assertEquals(0.8f, m.spec(SpringRole.SPATIAL_DEFAULT).dampingRatio) // character is untouched
    }

    // Olda's call, 2026-11-27: the key must be under the finger whatever the knob says
    @Test fun pressDownIgnoresTheMultiplier() {
        listOf(0.5f, 1f, 3f).forEach { multiplier ->
            val spec = Motion(MotionProfile.EXPRESSIVE, multiplier, true).spec(SpringRole.PRESS_DOWN)
            assertEquals(SpringSpec(1.0f, 3800f), spec)
        }
    }

    @Test fun staggerDelaysScaleLinearlyAndThenCap() {
        val m = Motion(MotionProfile.EXPRESSIVE, 2f, true)
        assertEquals(0L, m.staggerMs(0))
        assertEquals(90L, m.staggerMs(1))
        assertEquals(180L, m.staggerMs(2))
        assertEquals(270L, m.staggerMs(3))
        assertEquals(270L, m.staggerMs(9)) // capped at MAX_STAGGER_INDEX
    }

    @Test fun themeProfileAndMultiplierAreResolved() {
        ThemeStore.put(context, "T", KbTheme(motion = MotionTokens("standard", 1.5f)))
        context.prefs().edit { putString(Settings.PREF_THEME_COLORS, "T") }
        val m = MotionSpec.of(context)
        assertEquals(MotionProfile.STANDARD, m.profile)
        assertEquals(1.5f, m.multiplier)
        assertTrue(m.enabled)
    }

    @Test fun noThemeMeansExpressiveAtOne() {
        val m = MotionSpec.of(context)
        assertEquals(MotionProfile.EXPRESSIVE, m.profile)
        assertEquals(1.0f, m.multiplier)
        assertTrue(m.enabled)
    }

    @Test fun profileNoneDisablesMotion() {
        ThemeStore.put(context, "T", KbTheme(motion = MotionTokens("none", 1f)))
        context.prefs().edit { putString(Settings.PREF_THEME_COLORS, "T") }
        assertFalse(MotionSpec.of(context).enabled)
    }

    // Android's "Remove animations" accessibility setting, and the developer-options scale
    @Test fun removeAnimationsDisablesMotion() {
        android.provider.Settings.Global.putFloat(
            context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        assertFalse(MotionSpec.of(context).enabled)
    }
}
