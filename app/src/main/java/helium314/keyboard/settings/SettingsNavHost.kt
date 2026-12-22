// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings

import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import helium314.keyboard.latin.common.LocaleUtils.constructLocale
import helium314.keyboard.latin.settings.SettingsSubtype.Companion.toSettingsSubtype
import helium314.keyboard.latin.settings.getTransitionAnimationScale
import helium314.keyboard.settings.screens.AboutScreen
import helium314.keyboard.settings.screens.AdvancedSettingsScreen
import helium314.keyboard.settings.screens.AppearanceScreen
import helium314.keyboard.theming.settings.AppThemesScreen
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.navigation.compose.currentBackStackEntryAsState
import helium314.keyboard.settings.sections.LocalSectionAccent
import helium314.keyboard.settings.sections.SettingsSections
import helium314.keyboard.settings.sections.accentFor
import helium314.keyboard.settings.sections.SectionsHomeScreen
import helium314.keyboard.settings.screens.ClipboardScreen
import helium314.keyboard.settings.screens.FeedbackScreen
import helium314.keyboard.settings.screens.ColorsScreen
import helium314.keyboard.settings.screens.DebugScreen
import helium314.keyboard.stats.TypingStatsScreen
import helium314.keyboard.settings.screens.DictionaryScreen
import helium314.keyboard.settings.screens.ExpanderScreen
import helium314.keyboard.theming.settings.ThemeEditorScreen
import helium314.keyboard.settings.screens.GestureTypingScreen
import helium314.keyboard.settings.screens.LanguageScreen
import helium314.keyboard.settings.screens.PersonalDictionariesScreen
import helium314.keyboard.settings.screens.PersonalDictionaryScreen
import helium314.keyboard.settings.screens.SecondaryLayoutScreen
import helium314.keyboard.settings.screens.SubtypeScreen
import helium314.keyboard.settings.screens.TextCorrectionScreen
import helium314.keyboard.settings.screens.ToolbarScreen
import helium314.keyboard.settings.screens.gesturedata.GestureDataScreen
import helium314.keyboard.settings.screens.gesturedata.ReviewScreen
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** How far the screen you are leaving recedes while the next one covers it. */
private const val RECEDED_SCALE = 0.92f

/**
 * How far it dims at the same time.
 *
 * Not to nothing: during a back drag this is the screen being revealed, and it has to be visible
 * under the finger from the first millimetre or the gesture looks like it is sliding onto blank.
 */
private const val RECEDED_ALPHA = 0.6f

@Composable
fun SettingsNavHost(
    onClickBack: () -> Unit,
    startDestination: String? = null,
    /** Tactus (F8): a clipboard entry to open the new-snippet dialog with. */
    newSnippetText: String? = null,
) {
    val navController = rememberNavController()
    val dir = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1 else -1
    val target = SettingsDestination.navTarget.collectAsState()

    // duration does not change when system setting changes, but that's rare enough to not care
    val duration = (250 * getTransitionAnimationScale(LocalContext.current)).toInt()
    val animation = tween<IntOffset>(durationMillis = duration)

    // Tactus: scale and alpha animate Floats, so they cannot borrow `animation`, which is typed
    // for the slide's IntOffset. Same duration, so the two halves of one transition stay in step.
    val recede = tween<Float>(durationMillis = duration)

    fun goBack() {
        if (!navController.popBackStack()) onClickBack()
    }

    // Tactus: the colour of the section the user is inside, which SearchScreen reads to draw
    // a thin bar under the title. Taken from the live route rather than threaded through twenty
    // screens. Null on every route that is not one of the ten sections, and there it draws nothing
    // -- which is also what the expander-as-start-destination path gets.
    val route = navController.currentBackStackEntryAsState().value?.destination?.route
    val accent = SettingsSections.all.firstOrNull { it.route == route }
        ?.let { accentFor(it, MaterialTheme.colorScheme) }
    CompositionLocalProvider(LocalSectionAccent provides accent) {
    NavHost(
        navController = navController,
        startDestination = startDestination ?: SettingsDestination.Settings,
        // Tactus: the Material forward/backward pattern rather than four flat slides, so that a
        // back gesture reveals the screen you came from instead of sliding a blank one in beside
        // it. navigation-compose seeks popEnter and popExit from the gesture's own progress, so
        // these are what the drag scrubs: the screen under the finger slides away while the one
        // behind grows back from 92% and brightens, and letting go halfway runs it backwards.
        //
        // The two moving screens slide without fading. They are the ones under the finger, and a
        // slide plus a fade reads as washy rather than soft.
        enterTransition = { slideInHorizontally(initialOffsetX = { +it * dir }, animationSpec = animation) },
        exitTransition = {
            scaleOut(animationSpec = recede, targetScale = RECEDED_SCALE) +
                fadeOut(animationSpec = recede, targetAlpha = RECEDED_ALPHA)
        },
        popEnterTransition = {
            scaleIn(animationSpec = recede, initialScale = RECEDED_SCALE) +
                fadeIn(animationSpec = recede, initialAlpha = RECEDED_ALPHA)
        },
        popExitTransition = { slideOutHorizontally(targetOffsetX = { +it * dir }, animationSpec = animation) }
    ) {
        composable(SettingsDestination.Settings) {
            SectionsHomeScreen(onClickBack = ::goBack)
        }
        composable(SettingsDestination.About) {
            AboutScreen(onClickBack = ::goBack)
        }
        composable(SettingsDestination.TextCorrection) {
            TextCorrectionScreen(onClickBack = ::goBack)
        }
        // Tactus: two thirds of what upstream called "Preferences", on screens whose names say
        // what is on them. The third is on the toolbar screen, with the other keys.
        // Tactus: per-app themes, which used to be a dialog inside the theme editor.
        composable(SettingsDestination.AppThemes) {
            AppThemesScreen(onClickBack = ::goBack)
        }
        composable(SettingsDestination.Feedback) {
            FeedbackScreen(onClickBack = ::goBack)
        }
        composable(SettingsDestination.Clipboard) {
            ClipboardScreen(onClickBack = ::goBack)
        }
        composable(SettingsDestination.Toolbar) {
            ToolbarScreen(onClickBack = ::goBack)
        }
        composable(SettingsDestination.GestureTyping) {
            GestureTypingScreen(onClickBack = ::goBack)
        }
        composable(SettingsDestination.DataGathering) {
            GestureDataScreen(onClickBack = ::goBack)
        }
        composable(SettingsDestination.DataReview) {
            ReviewScreen(onClickBack = ::goBack)
        }
        composable(SettingsDestination.Advanced) {
            AdvancedSettingsScreen(onClickBack = ::goBack)
        }
        // Tactus: the local typing statistics (F2).
        composable(SettingsDestination.TypingStats) {
            TypingStatsScreen(onClickBack = ::goBack)
        }
        composable(SettingsDestination.Debug) {
            DebugScreen(onClickBack = ::goBack)
        }
        composable(SettingsDestination.Appearance) {
            AppearanceScreen(onClickBack = ::goBack)
        }
        composable(SettingsDestination.PersonalDictionary + "{locale}") {
            val locale = it.arguments?.getString("locale")?.takeIf { loc -> loc.isNotBlank() }?.constructLocale()
            PersonalDictionaryScreen(
                onClickBack = ::goBack,
                locale = locale
            )
        }
        composable(SettingsDestination.PersonalDictionaries) {
            PersonalDictionariesScreen(onClickBack = ::goBack)
        }
        composable(SettingsDestination.Languages) {
            LanguageScreen(onClickBack = ::goBack)
        }
        composable(SettingsDestination.Dictionaries) {
            DictionaryScreen(onClickBack = ::goBack)
        }
        composable(SettingsDestination.Expander) {
            ExpanderScreen(onClickBack = ::goBack, newSnippetText = newSnippetText)
        }
        composable(SettingsDestination.Theming) {
            ThemeEditorScreen(onClickBack = ::goBack)
        }
        composable(SettingsDestination.Layouts) {
            SecondaryLayoutScreen(onClickBack = ::goBack)
        }
        composable(SettingsDestination.Colors + "{theme}") {
            ColorsScreen(isNight = false, theme = it.arguments?.getString("theme"), onClickBack = ::goBack)
        }
        composable(SettingsDestination.ColorsNight + "{theme}") {
            ColorsScreen(isNight = true, theme = it.arguments?.getString("theme"), onClickBack = ::goBack)
        }
        composable(SettingsDestination.Subtype + "{subtype}") {
            SubtypeScreen(initialSubtype = it.arguments?.getString("subtype")!!.toSettingsSubtype(), onClickBack = ::goBack)
        }
    }
    } // CompositionLocalProvider(LocalSectionAccent)
    // Tactus: upstream left the second half of this condition commented out, because reading the
    // back stack here would have been another recomposition trigger and nothing in this scope
    // observed navigation. The accent above observes it now, so without the guard a single
    // navigateTo fires navigate, which emits, which recomposes, which navigates again -- for the
    // 50 ms navigateTo holds the target -- and Back then takes several presses to leave a section.
    // `route` is the observed value, so the guard costs nothing it was not already paying.
    if (target.value != SettingsDestination.Settings && target.value != route)
        navController.navigate(route = target.value)
}

object SettingsDestination {
    const val Settings = "settings"
    const val About = "about"
    const val TextCorrection = "text_correction"
    const val Toolbar = "toolbar"
    const val GestureTyping = "gesture_typing"
    const val DataGathering = "data_gathering" // remove when data gathering phase is done (end of 2026 latest)
    const val DataReview = "data_review" // remove when data gathering phase is done (end of 2026 latest)
    const val Advanced = "advanced"
    const val Debug = "debug"

    /** Tactus: the local typing statistics (F2). */
    const val TypingStats = "typing_stats"
    const val Appearance = "appearance"
    const val Colors = "colors/"
    const val ColorsNight = "colors_night/"
    const val PersonalDictionaries = "personal_dictionaries"
    const val PersonalDictionary = "personal_dictionary/"
    const val Languages = "languages"
    const val Subtype = "subtype/"
    const val Layouts = "layouts"
    const val Dictionaries = "dictionaries"
    const val Expander = "expander"
    const val Theming = "theming"

    /**
     * Tactus: the three screens the sections home screen needs that upstream has no route for.
     * [Feedback] and [Clipboard] are two thirds of what upstream called "Preferences"; the
     * remaining third moved into [Toolbar]. [AppThemes] is per-app theming, which used to be a
     * dialog inside the theme editor and so could not be reached by search.
     */
    const val Feedback = "feedback"
    const val Clipboard = "clipboard"
    const val AppThemes = "app_themes"
    val navTarget = MutableStateFlow(Settings)

    private val navScope = CoroutineScope(Dispatchers.Default)
    fun navigateTo(target: String) {
        if (navTarget.value == target) {
            // triggers recompose twice, but that's ok as it's a rare event
            navTarget.value = Settings
            navScope.launch { delay(10); navTarget.value = target }
        } else
            navTarget.value = target
        navScope.launch { delay(50); navTarget.value = Settings }
    }
}
