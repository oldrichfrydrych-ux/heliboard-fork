// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.theming.settings

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.graphics.toArgb
import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.latin.utils.Theme
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The little keyboard beside a theme's name, which is what a theme is chosen by. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h800dp-xxhdpi")
class ThemeThumbnailTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val colors = themePreviewColors(context, "light", false)!!
    private val density = 3

    private fun picture(): Bitmap {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        activity.setContent { Theme { ThemeThumbnail("light", false) } } // its line height is what matters
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
        val content = activity.findViewById<View>(android.R.id.content)
        return Bitmap.createBitmap(content.width, content.height, Bitmap.Config.ARGB_8888).also { content.draw(Canvas(it)) }
    }

    private fun Bitmap.darkness(x: Int, y: Int) = 255 - Color.green(getPixel(x, y))

    /** The letters once hung out of their keys, cut off at the lower edge, because a line was taller
     *  than the whole key. */
    @Test fun `a letter is in the middle of its key`() {
        val picture = picture()
        // the second row has no hints; its keys reach from 13.8 to 24 dp
        val ink = (14 * density until 24 * density).flatMap { y ->
            (8 * density until 60 * density).filter { x -> picture.darkness(x, y) > 100 }.map { y }
        }
        assertTrue(ink.isNotEmpty(), "no letters")
        val middle = ink.average() / density
        assertTrue(abs(middle - 18.9) < 2, "the letters are at $middle dp")
    }

    @Test fun `it is filled to its edges`() {
        val picture = picture()
        val background = colors.background.toArgb()
        for ((x, y) in listOf(67 to 26, 34 to 51)) // dp, its size is 68 by 52
            assertEquals(background, picture.getPixel(x * density, y * density), "$x $y")
    }
}
