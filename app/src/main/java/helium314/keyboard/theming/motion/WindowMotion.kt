// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.theming.motion

import android.view.Window
import helium314.keyboard.latin.R

/**
 * The keyboard's own arrival and departure.
 *
 * This is the one surface that is not animated with a spring, because it is not a view: it is the
 * input method's *window*. On the way out there is no view left to animate — the window is already
 * being torn down — so both directions come from a window animation style, which the platform
 * plays for us. That also means the system's own animation scale applies, so Android's "Remove
 * animations" setting is honoured without us doing anything.
 *
 * The cost of using the platform's mechanism is that the durations live in XML: a window animation
 * style cannot be parameterised, so the theme's `durationMultiplier` does not reach it and both
 * motion schemes share one animation. Only on and off differ, which is what [styleFor] expresses.
 */
object WindowMotion {
    /** The window animation style for this motion, or 0 — the platform's "no animation". */
    fun styleFor(motion: Motion): Int =
        if (motion.enabled) R.style.KeyboardWindowAnimation else 0

    /** Puts [motion]'s window animation on [window]. Safe to call again whenever the theme or the
     *  input view is rebuilt; it only assigns a style resource. */
    fun apply(window: Window?, motion: Motion) {
        window?.setWindowAnimations(styleFor(motion))
    }
}
