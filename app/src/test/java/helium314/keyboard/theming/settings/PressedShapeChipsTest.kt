// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.theming.settings

import android.content.Context
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.core.content.edit
import androidx.core.view.children
import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.keyboard.KeyboardTheme
import helium314.keyboard.latin.R
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.Theme
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.theming.KbTheme
import helium314.keyboard.theming.ShapeTokens
import helium314.keyboard.theming.ThemeStore
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode
import java.time.Duration
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Choosing in the theme editor how a key changes its corners under the finger. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PressedShapeChipsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var activity: ComponentActivity

    @AfterTest fun clear() = context.prefs().edit { clear() }

    private val stored get() = ThemeStore.get(context, "mine")?.feedback?.pressedRadiusDp

    @Test fun `each choice is stored in the theme`() {
        show(radius = 12f, borders = true)
        assertTrue(chip(R.string.theming_pressed_shape_unchanged).isSelected())
        tap(R.string.theming_pressed_shape_squarer)
        assertEquals(2f, stored)
        assertTrue(chip(R.string.theming_pressed_shape_squarer).isSelected())
        tap(R.string.theming_pressed_shape_rounder)
        assertEquals(24f, stored)
        tap(R.string.theming_pressed_shape_unchanged)
        assertNull(stored)
        assertEquals(12f, ThemeStore.get(context, "mine")?.shape?.keyRadiusDp, "the rest of the theme is gone")
    }

    @Test fun `without a radius of its own it says what to set first`() {
        show(radius = null, borders = true)
        assertTrue(chip(R.string.theming_pressed_shape_squarer).isDisabled())
        assertTrue(says(R.string.theming_pressed_shape_needs_radius))
    }

    @Test fun `without key borders it is off for the same reason as the radius`() {
        show(radius = 12f, borders = false)
        assertTrue(chip(R.string.theming_pressed_shape_squarer).isDisabled())
        assertFalse(says(R.string.theming_pressed_shape_needs_radius))
        assertEquals(2, nodes().count { context.getString(R.string.theming_key_radius_unsupported) in it.texts() })
    }

    private fun show(radius: Float?, borders: Boolean) {
        context.prefs().edit {
            putString(Settings.PREF_THEME_STYLE, KeyboardTheme.STYLE_MATERIAL)
            putBoolean(Settings.PREF_THEME_KEY_BORDERS, borders)
            putString(Settings.PREF_THEME_COLORS, "mine")
            putString(Settings.PREF_THEME_COLORS_NIGHT, "mine")
        }
        ThemeStore.put(context, "mine", KbTheme(shape = ShapeTokens(keyRadiusDp = radius)))
        activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        activity.setContent { Theme { ThemeEditorScreen { } } }
        idle()
    }

    private fun tap(id: Int) {
        chip(id).config[SemanticsActions.OnClick].action!!.invoke()
        idle()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
    private fun says(id: Int) = nodes().any { context.getString(id) in it.texts() }
    private fun chip(id: Int) = nodes().single { context.getString(id) in it.texts() }
    private fun SemanticsNode.texts() = config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
    private fun SemanticsNode.isSelected() = config.getOrNull(SemanticsProperties.Selected) == true
    private fun SemanticsNode.isDisabled() = SemanticsProperties.Disabled in config

    private fun nodes(): List<SemanticsNode> = composeRoot(activity.window.decorView)!!
        .semanticsOwner.getAllSemanticsNodes(mergingEnabled = true)

    private fun composeRoot(view: View): RootForTest? = view as? RootForTest
        ?: (view as? ViewGroup)?.children?.firstNotNullOfOrNull { composeRoot(it) }
}
