// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.onboarding

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import helium314.keyboard.latin.R

// The parts the onboarding screen is built from. They are deliberately dumb: each one takes what
// it draws and hands back a click, so the step state machine stays in one place in
// OnboardingScreen.kt and nothing here has to know which step is which.
//
// Everything takes its colour from MaterialTheme, which in this app is the Material 3 Expressive
// theme in latin/utils/Theme.kt -- so the accent is the one from the user's own keyboard theme and
// light/dark follows the system, exactly as on the settings screens. The screen this replaced
// hardcoded three AOSP colour resources instead, which is why it was the one screen in the app
// that matched neither.
//
// One rule holds throughout: **the accent is a fill, never text.** `primary` here is whatever the
// user's keyboard theme paints its action key, picked to sit *behind* a key glyph, and nothing
// makes it readable *on* a surface -- on this phone it is a pale blue that scores about 1.6:1
// against the light background. So the accent carries the hero container, the progress bar and
// the filled buttons, where Theme.kt gives it a luminance-matched `onPrimary` to write on it, and
// anything that is itself text uses `onSurface`, `onSurfaceVariant` or `secondary`, which the
// system's dynamic scheme chose to be read.

/**
 * The app's mark: the monochrome launcher layer inside a tinted container. That layer rather than
 * the full-colour foreground because it is a flat silhouette, so tinting it with the theme accent
 * cannot come out as the single solid blob the colour foreground would.
 *
 * Icon size == container size on purpose. The drawable is an adaptive-icon layer, so its content
 * only fills the middle ~46% of its own viewport, and that built-in safe zone is the inset.
 */
@Composable
internal fun OnboardingHero(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(128.dp)
            .clip(MaterialTheme.shapes.extraLargeIncreased)
            .background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_launcher_monochrome),
            contentDescription = null,
            modifier = Modifier.size(128.dp),
            tint = MaterialTheme.colorScheme.onPrimaryContainer
        )
    }
}

/**
 * How far through setup you are.
 *
 * A determinate wavy bar, Material 3 Expressive's progress affordance: the wave says "in
 * progress", and on the last step the amplitude drops to zero so the bar settles into a flat
 * finished line instead of rippling at you when there is nothing left to do. The counter beside it
 * is built from digits rather than a string resource, so it needs no translation in any of the
 * app's locales, and it becomes a tick once setup is complete.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun OnboardingProgress(step: Int, totalSteps: Int, modifier: Modifier = Modifier) {
    val complete = step >= totalSteps
    val progress by animateFloatAsState(
        targetValue = step.coerceIn(0, totalSteps) / totalSteps.toFloat(),
        animationSpec = MaterialTheme.motionScheme.slowSpatialSpec(),
        label = "onboarding progress"
    )
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        LinearWavyProgressIndicator(
            progress = { progress },
            modifier = Modifier.weight(1f),
            amplitude = { if (complete) 0f else 1f }
        )
        if (complete)
            Icon(
                painter = painterResource(R.drawable.ic_setup_check),
                contentDescription = null,
                modifier = Modifier.size(22.dp),
                tint = MaterialTheme.colorScheme.primary
            )
        else
            Text(
                text = "$step / $totalSteps",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
    }
}

/**
 * One step: what it is and what it wants, on the same rounded `surfaceContainer` card the settings
 * groups use, so the two screens read as one app.
 */
@Composable
internal fun OnboardingStepCard(
    title: String,
    instruction: String,
    icon: Painter,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Row(
            modifier = Modifier.padding(20.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.secondaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = icon,
                    contentDescription = null,
                    modifier = Modifier.size(26.dp),
                    tint = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = instruction,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/**
 * The one thing the current step is asking you to do.
 *
 * [trailing] is a slot rather than another `Painter` because the only trailing icon this screen
 * wants is a right chevron, and the repo's `ic_arrow_right` is a `<rotate>` wrapper around
 * `ic_arrow_left` -- `painterResource` rejects anything that is not a vector or a bitmap, so that
 * one has to be drawn as a rotated `ic_arrow_left` by the caller.
 */
@Composable
internal fun OnboardingPrimaryAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: Painter? = null,
    trailing: @Composable (() -> Unit)? = null
) {
    Button(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp),
        shape = MaterialTheme.shapes.large
    ) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
        }
        Text(text, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        if (trailing != null) {
            Spacer(Modifier.width(10.dp))
            trailing()
        }
    }
}

/**
 * The way on from the current step that is not the thing it is asking for.
 *
 * `onSurfaceVariant` rather than a `TextButton`'s usual `primary`, because `primary` here is the
 * accent of the user's keyboard theme and nothing guarantees it is readable *as text* on a
 * surface -- the accent on this phone is a pale blue meant to sit behind a key glyph, and as a
 * label on the near-white settings background it came out at about 1.6:1. The accent still
 * carries the hero, the progress bar and the primary button, where it is a fill with a
 * contrast-matched `onPrimary` over it; this one step down the hierarchy is neutral on purpose.
 */
@Composable
internal fun OnboardingSecondaryAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    TextButton(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp),
        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant)
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
    }
}
