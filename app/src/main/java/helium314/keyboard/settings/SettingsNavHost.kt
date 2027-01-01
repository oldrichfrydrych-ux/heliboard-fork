// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings

import androidx.compose.animation.AnimatedContentScope
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.core.tween
import androidx.activity.BackEventCompat
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import helium314.keyboard.appprofile.settings.AppProfileScreen
import helium314.keyboard.appprofile.settings.AppsScreen
import helium314.keyboard.latin.common.LocaleUtils.constructLocale
import helium314.keyboard.latin.settings.SettingsSubtype.Companion.toSettingsSubtype
import helium314.keyboard.latin.settings.getTransitionAnimationScale
import helium314.keyboard.settings.screens.AboutScreen
import helium314.keyboard.settings.screens.AdvancedSettingsScreen
import helium314.keyboard.settings.screens.AppearanceScreen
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
    /** Tactus: opens straight on what the keyboard asked for, with no main screen behind it: the
     *  user came from the keyboard, so Back belongs out of the settings and not further into them. */
    request: SettingsRequest? = null,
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

    // Tactus: the live route, read here only for the navigation guard at the foot of this
    // function. The section accent is NOT taken from here -- see `section` below for why.
    val entry = navController.currentBackStackEntryAsState().value
    val route = SettingsDestination.shown(entry?.destination?.route) { entry?.arguments?.getString(it) }

    /**
     * A destination that carries its own section accent, if it is one of the ten.
     *
     * The accent used to be provided once around the whole NavHost from the live route, which
     * meant both screens inside a transition read one value: the bar under the title changed
     * colour a whole transition early, in both directions. Invisible while the leaving screen
     * slid off, obvious once it started receding in place instead.
     *
     * Each destination provides its own, from the entry it is actually drawing, so the colour
     * belongs to the screen and travels out with it. Null for the many destinations that are not
     * sections -- a dictionary, a subtype, a colour picker -- and there the bar draws nothing.
     */
    fun NavGraphBuilder.screen(
        route: String,
        content: @Composable AnimatedContentScope.(NavBackStackEntry) -> Unit,
    ) = composable(route) { entry ->
        val accent = SettingsSections.all.firstOrNull { it.route == entry.destination.route }
            ?.let { accentFor(it, MaterialTheme.colorScheme) }
        CompositionLocalProvider(LocalSectionAccent provides accent) { content(entry) }
    }

    NavHost(
        navController = navController,
        startDestination = startDestination ?: request?.destination ?: SettingsDestination.Settings,
        // Tactus: the Material forward/backward pattern rather than four flat slides, so that
        // going back reveals the screen you came from instead of sliding a blank one in beside it.
        // The screen you leave recedes to 92% and dims; coming back it grows and brightens again,
        // while the moving screen slides.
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
        popExitTransition = { slideOutHorizontally(targetOffsetX = { +it * dir }, animationSpec = animation) },
        // Tactus: and the same pair again for the gesture, which does NOT go through the two
        // above. navigation-compose branches on `inPredictiveBack` BEFORE it looks at `isPop`
        // (NavHost.kt:869 and :887 in 2.10.2), so a drag runs predictivePopEnter/Exit and the
        // four transitions above are only ever seen on a pop that is not a gesture: the toolbar
        // arrow, three-button back, and a handset that delivers no progress. Leaving these unset
        // left the gesture on the library's own defaults -- fade in, shrink the leaving screen to
        // 70%, no slide -- so the whole change was invisible on the one path it was written for.
        //
        // These are what the drag scrubs: the library seeks them from the gesture's own progress,
        // so letting go halfway runs them backwards.
        predictivePopEnterTransition = {
            scaleIn(animationSpec = recede, initialScale = RECEDED_SCALE) +
                fadeIn(animationSpec = recede, initialAlpha = RECEDED_ALPHA)
        },
        predictivePopExitTransition = { edge ->
            // Push the leaving screen towards the edge the finger came from, which is what the
            // hand expects and is finer-grained than the layout direction `dir` carries.
            val away = if (edge == BackEventCompat.EDGE_RIGHT) -1 else +1
            slideOutHorizontally(targetOffsetX = { it * away }, animationSpec = animation)
        }
    ) {
        screen(SettingsDestination.Settings) {
            SectionsHomeScreen(onClickBack = ::goBack)
        }
        screen(SettingsDestination.About) {
            AboutScreen(onClickBack = ::goBack)
        }
        screen(SettingsDestination.TextCorrection) {
            TextCorrectionScreen(onClickBack = ::goBack)
        }
        // Tactus: two thirds of what upstream called "Preferences", on screens whose names say
        // what is on them. The third is on the toolbar screen, with the other keys.
        // Tactus: what the keyboard does differently per app, as a list and as a page for one app.
        screen(SettingsDestination.AppThemes) {
            AppsScreen(onClickBack = ::goBack)
        }
        screen(SettingsDestination.AppProfile + "{app}") {
            AppProfileScreen(it.arguments?.getString("app")!!, onClickBack = ::goBack)
        }
        screen(SettingsDestination.Feedback) {
            FeedbackScreen(onClickBack = ::goBack)
        }
        screen(SettingsDestination.Clipboard) {
            ClipboardScreen(onClickBack = ::goBack)
        }
        screen(SettingsDestination.Toolbar) {
            ToolbarScreen(onClickBack = ::goBack)
        }
        screen(SettingsDestination.GestureTyping) {
            GestureTypingScreen(onClickBack = ::goBack)
        }
        screen(SettingsDestination.DataGathering) {
            GestureDataScreen(onClickBack = ::goBack)
        }
        screen(SettingsDestination.DataReview) {
            ReviewScreen(onClickBack = ::goBack)
        }
        screen(SettingsDestination.Advanced) {
            AdvancedSettingsScreen(onClickBack = ::goBack)
        }
        // Tactus: the local typing statistics (F2).
        screen(SettingsDestination.TypingStats) {
            TypingStatsScreen(onClickBack = ::goBack)
        }
        screen(SettingsDestination.Debug) {
            DebugScreen(onClickBack = ::goBack)
        }
        screen(SettingsDestination.Appearance) {
            AppearanceScreen(onClickBack = ::goBack)
        }
        screen(SettingsDestination.PersonalDictionary + "{locale}") {
            val locale = it.arguments?.getString("locale")?.takeIf { loc -> loc.isNotBlank() }?.constructLocale()
            PersonalDictionaryScreen(
                onClickBack = ::goBack,
                locale = locale
            )
        }
        screen(SettingsDestination.PersonalDictionaries) {
            PersonalDictionariesScreen(onClickBack = ::goBack)
        }
        screen(SettingsDestination.Languages) {
            LanguageScreen(onClickBack = ::goBack)
        }
        screen(SettingsDestination.Dictionaries) {
            DictionaryScreen(onClickBack = ::goBack)
        }
        screen(SettingsDestination.Expander) {
            ExpanderScreen(onClickBack = ::goBack, request = request)
        }
        screen(SettingsDestination.Theming) {
            ThemeEditorScreen(onClickBack = ::goBack)
        }
        screen(SettingsDestination.Layouts) {
            SecondaryLayoutScreen(onClickBack = ::goBack)
        }
        screen(SettingsDestination.Colors + "{theme}") {
            ColorsScreen(isNight = false, theme = it.arguments?.getString("theme"), onClickBack = ::goBack)
        }
        screen(SettingsDestination.ColorsNight + "{theme}") {
            ColorsScreen(isNight = true, theme = it.arguments?.getString("theme"), onClickBack = ::goBack)
        }
        screen(SettingsDestination.Subtype + "{subtype}") {
            SubtypeScreen(initialSubtype = it.arguments?.getString("subtype")!!.toSettingsSubtype(), onClickBack = ::goBack)
        }
    }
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
     * remaining third moved into [Toolbar]. [AppThemes] is the list of apps the
     * keyboard behaves differently in, named for the per-app themes it began as; [AppProfile] is one of them.
     */
    const val Feedback = "feedback"
    const val Clipboard = "clipboard"
    const val AppThemes = "app_themes"
    const val AppProfile = "app_profile/"
    /** The target that leads to the page being shown: its [route], with each argument in its place. */
    internal fun shown(route: String?, argument: (String) -> String?): String? =
        route?.replace(Regex("""\{(\w+)\}""")) { argument(it.groupValues[1]).orEmpty() }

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
