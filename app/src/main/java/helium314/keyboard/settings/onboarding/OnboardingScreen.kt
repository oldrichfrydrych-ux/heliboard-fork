// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.onboarding

import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import helium314.keyboard.latin.R
import helium314.keyboard.swipe.GestureAvailability
import helium314.keyboard.latin.utils.Theme
import helium314.keyboard.latin.utils.UncachedInputMethodManagerUtils
import helium314.keyboard.latin.utils.previewDark
import helium314.keyboard.settings.isWideScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * First run: get the keyboard enabled, selected and configured.
 *
 * This replaces the old `WelcomeWizard`, which was the one screen the Material 3 Expressive pass
 * over the settings never reached -- flat `1 2 3` numerals for a step indicator, three hardcoded
 * AOSP colour resources instead of the theme, `displayMedium` type that upstream's own preview
 * comment admitted was "cut off on real device", and an instant swap between steps. It lives in
 * its own package rather than as edits to that file so `git merge upstream/main` stays cheap.
 *
 * The state machine is upstream's with one step added, because it is the part that works:
 *
 *  - [STEP_WELCOME] -- the IME is not enabled yet. "Get started" moves to [STEP_ENABLE].
 *  - [STEP_ENABLE] -- send the user to the system input-method settings. Coming back re-reads the
 *    real state via [determineStep], so returning without enabling anything lands on the welcome
 *    pane again, exactly as before.
 *  - [STEP_SWITCH] -- enabled but not current. Offer the input-method picker and poll, because
 *    switching IMEs produces no result to listen for.
 *  - [STEP_LANGUAGES] -- current. This fork's own: a dictionary for a language that has none, and
 *    English beside it. Skipped when there is nothing to ask.
 *  - [STEP_DONE] -- offer the settings, or just leave.
 *
 * @param close leave onboarding and show the settings.
 * @param finish leave the activity altogether.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun OnboardingScreen(close: () -> Unit, finish: () -> Unit) {
    val ctx = LocalContext.current
    val imm = ctx.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
    fun determineStep(): Int = when {
        !UncachedInputMethodManagerUtils.isThisImeEnabled(ctx, imm) -> STEP_WELCOME
        !UncachedInputMethodManagerUtils.isThisImeCurrent(ctx, imm) -> STEP_SWITCH
        LanguageSetup.isNeeded(ctx) -> STEP_LANGUAGES
        else -> STEP_DONE
    }
    var step by rememberSaveable { mutableIntStateOf(determineStep()) }
    val lifecycleOwner = LocalLifecycleOwner.current
    // Switching the active input method is done in a system dialog that reports nothing back, so
    // the only way to notice it happened is to keep asking.
    //
    // Inside repeatOnLifecycle rather than a scope of its own: the old version launched into a
    // rememberCoroutineScope, which outlives the screen going to the background and only stops
    // when the composable leaves composition -- so the asking carried on behind whatever the user
    // had opened instead, to tell a screen nobody was looking at. This stops at onPause and picks
    // up again at onResume, which is also exactly when the answer can have changed.
    LaunchedEffect(step, lifecycleOwner) {
        if (step != STEP_SWITCH) return@LaunchedEffect
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            withContext(Dispatchers.IO) {
                while (!UncachedInputMethodManagerUtils.isThisImeCurrent(ctx, imm)) delay(SWITCH_POLL_MS)
            }
            step = determineStep()
        }
    }
    val systemImeSettings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        step = determineStep()
    }

    val appName = stringResource(R.string.english_ime_name)

    // Expressive motion on the step change rather than the instant swap this screen used to do.
    // The specs come from MotionScheme.expressive() in latin/utils/Theme.kt, which is the same set
    // of springs the settings components and the keyboard itself move on, so this does not invent
    // its own timing. They have to be read here: transitionSpec is not a composable scope.
    val spatial = MaterialTheme.motionScheme.defaultSpatialSpec<IntOffset>()
    val effects = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    val slideForward: AnimatedContentTransitionScope<Int>.() -> ContentTransform = {
        val forward = targetState >= initialState
        val enterFrom = if (forward) 1 else -1
        (slideInHorizontally(spatial) { enterFrom * it / 5 } + fadeIn(effects)) togetherWith
                (slideOutHorizontally(spatial) { -enterFrom * it / 5 } + fadeOut(effects))
    }

    Surface(Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 24.dp, vertical = 24.dp),
            contentAlignment = Alignment.Center
        ) {
            // Two panes, not four: the welcome pane is a different shape of screen, while the
            // steps share a heading and a progress bar that has to stay put and animate
            // across them instead of being rebuilt each time. So the outer transition is
            // welcome <-> steps, and only the step card moves inside it.
            AnimatedContent(
                targetState = step == STEP_WELCOME,
                transitionSpec = {
                    val toWelcome = targetState
                    val enterFrom = if (toWelcome) -1 else 1
                    (slideInHorizontally(spatial) { enterFrom * it / 5 } + fadeIn(effects)) togetherWith
                            (slideOutHorizontally(spatial) { -enterFrom * it / 5 } + fadeOut(effects))
                },
                label = "onboarding pane"
            ) { welcome ->
                if (welcome)
                    WelcomePane(appName) { step = STEP_ENABLE }
                else
                    StepsPane(
                        appName = appName,
                        step = step,
                        transitionSpec = slideForward,
                        onEnable = {
                            systemImeSettings.launch(
                                Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)
                                    .addCategory(Intent.CATEGORY_DEFAULT)
                            )
                        },
                        onSwitch = imm::showInputMethodPicker,
                        onLanguagesDone = { step = STEP_DONE },
                        onConfigure = close,
                        onFinish = finish
                    )
            }
        }
    }
}

/** "Welcome to Tactus keyboard", the app's mark, and the one button that starts setup. */
@Composable
private fun WelcomePane(appName: String, onStart: () -> Unit) {
    val wide = isWideScreen()
    val title: @Composable () -> Unit = {
        Column(
            horizontalAlignment = if (wide) Alignment.Start else Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(R.string.setup_welcome_title, appName),
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = if (wide) TextAlign.Start else TextAlign.Center
            )
            if (GestureAvailability.gestureDecodingAvailable())
                // `secondary`, not `primary`: see the note on the accent in OnboardingParts.kt.
                // This is still a colour off the app's palette, but one the dynamic scheme picked
                // to be read on a surface.
                Text(
                    text = stringResource(R.string.setup_welcome_additional_description),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.secondary,
                    textAlign = if (wide) TextAlign.Start else TextAlign.Center
                )
        }
    }
    val startAction: @Composable () -> Unit = {
        OnboardingPrimaryAction(
            text = stringResource(R.string.setup_start_action),
            onClick = onStart
        ) {
            // ic_arrow_left turned around: see OnboardingPrimaryAction's doc for why not
            // ic_arrow_right.
            Icon(
                painter = painterResource(R.drawable.ic_arrow_left),
                contentDescription = null,
                modifier = Modifier
                    .size(20.dp)
                    .rotate(180f)
            )
        }
    }
    if (wide)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(32.dp)
        ) {
            OnboardingHero()
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(24.dp)) {
                title()
                startAction()
            }
        }
    else
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            OnboardingHero()
            Spacer(Modifier.height(32.dp))
            title()
            Spacer(Modifier.height(40.dp))
            startAction()
        }
}

/** The heading and progress bar, with whichever step card is current moving underneath them. */
@Composable
private fun StepsPane(
    appName: String,
    step: Int,
    transitionSpec: AnimatedContentTransitionScope<Int>.() -> ContentTransform,
    onEnable: () -> Unit,
    onSwitch: () -> Unit,
    onLanguagesDone: () -> Unit,
    onConfigure: () -> Unit,
    onFinish: () -> Unit
) {
    val wide = isWideScreen()
    val heading: @Composable () -> Unit = {
        Text(
            text = stringResource(R.string.setup_steps_title, appName),
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
    val card: @Composable ColumnScope.() -> Unit = {
        OnboardingProgress(step = step.coerceAtLeast(STEP_ENABLE), totalSteps = TOTAL_STEPS)
        Spacer(Modifier.height(28.dp))
        AnimatedContent(targetState = step, transitionSpec = transitionSpec, label = "onboarding step") { current ->
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (current) {
                    STEP_ENABLE -> {
                        OnboardingStepCard(
                            title = stringResource(R.string.setup_step1_title, appName),
                            instruction = stringResource(R.string.setup_step1_instruction, appName),
                            icon = painterResource(R.drawable.ic_settings_layout)
                        )
                        OnboardingPrimaryAction(
                            text = stringResource(R.string.setup_step1_action),
                            onClick = onEnable,
                            icon = painterResource(R.drawable.ic_settings_layout)
                        )
                    }
                    STEP_SWITCH -> {
                        OnboardingStepCard(
                            title = stringResource(R.string.setup_step2_title, appName),
                            instruction = stringResource(R.string.setup_step2_instruction, appName),
                            icon = painterResource(R.drawable.ic_setup_select)
                        )
                        OnboardingPrimaryAction(
                            text = stringResource(R.string.setup_step2_action),
                            onClick = onSwitch,
                            icon = painterResource(R.drawable.ic_setup_select)
                        )
                        OnboardingSecondaryAction(
                            text = stringResource(R.string.setup_step3_action),
                            onClick = onConfigure
                        )
                    }
                    STEP_LANGUAGES -> LanguagesStep(onLanguagesDone)
                    else -> {
                        OnboardingStepCard(
                            title = stringResource(R.string.setup_step3_title),
                            instruction = stringResource(R.string.setup_step3_instruction, appName),
                            icon = painterResource(R.drawable.ic_setup_check)
                        )
                        OnboardingPrimaryAction(
                            text = stringResource(R.string.setup_step3_action),
                            onClick = onConfigure,
                            icon = painterResource(R.drawable.ic_settings_preferences)
                        )
                        OnboardingSecondaryAction(
                            text = stringResource(R.string.setup_finish_action),
                            onClick = onFinish
                        )
                    }
                }
            }
        }
    }
    if (wide)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(32.dp)
        ) {
            Box(Modifier.width(220.dp)) { heading() }
            Column(Modifier.weight(1f)) { card() }
        }
    else
        Column(Modifier.fillMaxWidth()) {
            heading()
            Spacer(Modifier.height(24.dp))
            card()
        }
}

private const val STEP_WELCOME = 0
private const val STEP_ENABLE = 1
private const val STEP_SWITCH = 2
private const val STEP_LANGUAGES = 3
private const val STEP_DONE = 4

/**
 * How often to ask whether the keyboard has become the active one, in milliseconds.
 *
 * Was 50, which is twenty binder calls a second to notice something a person does by hand in a
 * system dialog. Half a second is still well inside "it just knew" and is forty times less work;
 * the asking only runs while this screen is in front, so there is no case where a slower answer
 * is a slower screen.
 */
private const val SWITCH_POLL_MS = 500L

/** Welcome is not one of them: it is the cover, not a step you have to do. */
private const val TOTAL_STEPS = 4

@Preview
@Composable
private fun OnboardingPreview() {
    Theme(previewDark) {
        OnboardingScreen({}) { }
    }
}

@Preview(device = "spec:orientation=landscape,width=400dp,height=780dp")
@Composable
private fun OnboardingWidePreview() {
    Theme(previewDark) {
        OnboardingScreen({}) { }
    }
}
