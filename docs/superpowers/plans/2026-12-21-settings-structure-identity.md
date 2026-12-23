# Settings structure and visual identity — implementation plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Replace the settings' flat 13-row home screen with ten named sections in four coloured groups, led by a live keyboard preview, and pull per-app themes out of their dialog onto a searchable screen.

**Architecture:** The home screen's rows become **data** — a list of `SettingsSection` descriptors in a fork-owned file — so the screen is assembled from a list that tests can assert over, rather than from thirteen hand-written `Preference` calls. Everything the fork adds lives under `settings/sections/`; upstream files take one or two hunks each, never a rewrite.

**Tech Stack:** Kotlin, Jetpack Compose, Material 3, JUnit 4 + Robolectric (`app/src/test`).

**Spec:** `docs/superpowers/specs/2026-12-21-settings-structure-identity-design.md`

## Global Constraints

- **No `INTERNET` permission.** Every icon is drawn in-repo as vector XML.
- Every new file starts with `// SPDX-License-Identifier: GPL-3.0-only`.
- New English strings go into `values/strings.xml` **and** `values-en-rGB`, `values-en-rAU`, `values-en-rCA`, `values-en-rIN`; Czech into `values-cs/strings.xml`. The other 55 locales are out of scope.
- **No preference key is renamed, moved or removed.** Every `Settings.PREF_*` keeps its current key string; only which screen lists it changes.
- Do not rename HeliBoard where it refers to the upstream project — the gesture-data screens' "The HeliBoard Gesture Data Project Contributors" attribution stays verbatim.
- Run tests with `./gradlew test -PtestBuildType=runTests -PskipNetworkTests`. A green run is **zero** failures.
- Install `assembleOptimized`, never `assembleDebug`, for hand checks on the phone.

## Review Focus

Five things the spec implies that no task's happy path exercises. Each has a test added to the task that owns the code.

1. **Fresh install, no fork theme.** The live slot defaults to upstream's built-in `"light"`, so the preview card's subtitle must never print a raw preference value. → Task 7, Step 1, test 1.
2. **`themePreviewColors` returns null** (unresolvable built-in, or Material You below API 31). The card must still draw, not crash or leave a blank box. → Task 7, Step 4. **Not unit-testable** — it is a composable with no Compose test infrastructure in this project, so it is a stated requirement of the implementation step and a line on the hand check, not a test. Do not invent a test that asserts nothing.
3. **Gesture typing unavailable** (`GestureAvailability.gestureDecodingAvailable()` false). The Psaní tahem row is absent from the home screen, but `GestureDataGatheringSettings.kt:199` still navigates to the gesture-data route directly — it must stay registered in the nav host. → Task 8, Step 1, test 1 (the old-route list includes `data_gathering`).
4. **After 15 Jan 2027** the gesture-data row hides itself. Psaní tahem must not be left showing a dead row or an empty screen. → Task 4, Step 1, tests 1 and 2.
5. **`SettingsDestination.Expander` as `startDestination`** (`SettingsActivity.kt:143`, the keyboard handing clipboard text over). The home screen never composes on that path, so `LocalSectionAccent` must default to `null` and `SearchScreen` must render unchanged when it is null — otherwise that entry point draws an accent from whichever section composed last, or crashes. → Task 2, Steps 3 and 5. **Not unit-testable** for the same reason as 2; it is why the default is specified as `null` rather than a colour, and it is the second line on the hand check.

---

### Task 1: Section model and the ten icons

**Files:**
- Create: `app/src/main/res/drawable/ic_section_languages.xml`, `ic_section_suggestions.xml`, `ic_section_glide.xml`, `ic_section_theme.xml`, `ic_section_keys.xml`, `ic_section_feedback.xml`, `ic_section_clipboard.xml`, `ic_section_expander.xml`, `ic_section_advanced.xml`, `ic_section_about.xml`
- Create: `app/src/main/java/helium314/keyboard/settings/sections/SettingsSections.kt`
- Test: `app/src/test/java/helium314/keyboard/settings/sections/SettingsSectionsTest.kt`

**Interfaces:**
- Consumes: `SettingsDestination` route constants (`SettingsNavHost.kt:164`). Three constants do not exist yet and are added here: `Feedback = "feedback"`, `Clipboard = "clipboard"`, `AppThemes = "app_themes"`.
- Produces:
  - `enum class SettingsGroup { TYPING, LOOK, BEHAVIOUR, SYSTEM }`
  - `data class SettingsSection(val route: String, @StringRes val titleRes: Int, @DrawableRes val iconRes: Int, val group: SettingsGroup)`
  - `object SettingsSections { val all: List<SettingsSection> }` — the ten sections in display order, grouped TYPING, LOOK, BEHAVIOUR, SYSTEM.

The ten sections, in order: Jazyky a rozvržení (`Languages`), Návrhy a oprava (`TextCorrection`), Psaní tahem (`GestureTyping`) | Vzhled a motivy (`Appearance`), Klávesy a lišta (`Toolbar`) | Hmat a zvuk (`Feedback`), Schránka (`Clipboard`), Expander (`Expander`) | Pokročilé (`Advanced`), O aplikaci (`About`).

- [ ] **Step 1: Write the failing tests**

```kotlin
class SettingsSectionsTest {
    @Test fun `no icon is used twice`() {
        val icons = SettingsSections.all.map { it.iconRes }
        assertEquals(icons.size, icons.toSet().size)
    }
    @Test fun `no route is used twice`() {
        val routes = SettingsSections.all.map { it.route }
        assertEquals(routes.size, routes.toSet().size)
    }
    @Test fun `every route is a SettingsDestination constant`() {
        val known = SettingsDestination::class.java.declaredFields
            .filter { it.type == String::class.java }
            .map { it.isAccessible = true; it.get(SettingsDestination) as String }
            .toSet()
        SettingsSections.all.forEach { assertTrue(it.route, it.route in known) }
    }
    @Test fun `groups appear in order and none is empty`() {
        val order = SettingsSections.all.map { it.group }.distinct()
        assertEquals(SettingsGroup.entries.toList(), order)
    }
    @Test fun `there are ten sections`() {
        assertEquals(10, SettingsSections.all.size)
    }
    @Test fun `no section uses the placeholder drawable`() {
        assertTrue(SettingsSections.all.none { it.iconRes == R.drawable.ic_settings_default })
    }
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew test -PtestBuildType=runTests -PskipNetworkTests --tests '*SettingsSectionsTest*'`
Expected: FAIL — `SettingsSections` unresolved.

- [ ] **Step 3: Draw the ten icons**

24dp × 24dp vector XML on a 24 viewport, stroke-style outline matching `ic_settings_appearance.xml` (filled paths, `?attr/colorOnSurface` via `android:fillColor="@android:color/white"` and tinted at use, as the existing `ic_settings_*` do — copy whichever convention that file uses rather than inventing one). One recognisable symbol per section, no symbol reused.

- [ ] **Step 4: Add the three new route constants and write `SettingsSections.kt`**

Add `Feedback`, `Clipboard` and `AppThemes` to `SettingsDestination`. Then the enum, the data class and `all`, with the string resources named in Task 3's and Task 4's string steps (add placeholder `<string>` entries now if those tasks have not run, so this compiles).

- [ ] **Step 5: Run tests to verify they pass**

Run: `./gradlew test -PtestBuildType=runTests -PskipNetworkTests --tests '*SettingsSectionsTest*'`
Expected: PASS, 6 tests.

- [ ] **Step 6: Commit**

```bash
git add app/src/main/res/drawable/ic_section_*.xml app/src/main/java/helium314/keyboard/settings/sections/SettingsSections.kt app/src/test/java/helium314/keyboard/settings/sections/SettingsSectionsTest.kt app/src/main/java/helium314/keyboard/settings/SettingsNavHost.kt app/src/main/res/values*/strings.xml
git commit -m "settings: section model and ten section icons"
```

---

### Task 2: Row rendering — leading slot, tinted icon, group accent

**Files:**
- Modify: `app/src/main/java/helium314/keyboard/settings/preferences/Preference.kt`
- Modify: `app/src/main/java/helium314/keyboard/settings/SearchScreen.kt`
- Create: `app/src/main/java/helium314/keyboard/settings/sections/SectionAccent.kt`
- Create: `app/src/main/java/helium314/keyboard/settings/sections/SectionIcon.kt`
- Test: `app/src/test/java/helium314/keyboard/settings/sections/SectionAccentTest.kt`

**Interfaces:**
- Consumes: `SettingsGroup` from Task 1.
- Produces:
  - `fun accentFor(group: SettingsGroup, scheme: ColorScheme): Color` — pure, so it is testable without Compose.
  - `val LocalSectionAccent: ProvidableCompositionLocal<Color?>` — **defaults to `null`**, meaning "no accent", which is what every screen reached outside the home screen gets (Review Focus 5).
  - `@Composable fun SectionIcon(@DrawableRes icon: Int, accent: Color)` — the 28dp tinted circle.
  - `Preference(...)` gains `leading: @Composable (() -> Unit)? = null`, placed where `icon` is rendered today; when both are null the row is unchanged.

- [ ] **Step 1: Write the failing test**

```kotlin
class SectionAccentTest {
    private val scheme = lightColorScheme()
    @Test fun `each group gets a distinct colour`() {
        val colors = SettingsGroup.entries.map { accentFor(it, scheme) }
        assertEquals(colors.size, colors.toSet().size)
    }
    @Test fun `colours come from the scheme, not from hardcoded hex`() {
        val fromScheme = setOf(
            scheme.primary, scheme.secondary, scheme.tertiary, scheme.error,
            scheme.primaryContainer, scheme.secondaryContainer, scheme.tertiaryContainer,
        )
        SettingsGroup.entries.forEach { assertTrue(accentFor(it, scheme) in fromScheme) }
    }
    @Test fun `a different scheme gives different colours`() {
        assertNotEquals(
            accentFor(SettingsGroup.TYPING, scheme),
            accentFor(SettingsGroup.TYPING, darkColorScheme()),
        )
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew test -PtestBuildType=runTests -PskipNetworkTests --tests '*SectionAccentTest*'`
Expected: FAIL — `accentFor` unresolved.

- [ ] **Step 3: Implement `accentFor`, `LocalSectionAccent` and `SectionIcon`**

`accentFor` maps the four groups onto four roles of the passed `ColorScheme`. `SectionIcon` draws a 28dp `Surface` with `CircleShape`, `color = accent.copy(alpha = 0.12f)`, holding the drawable tinted `accent` at 16dp.

- [ ] **Step 4: Add the `leading` slot to `Preference`**

In `Preference.kt`, add `leading: @Composable (() -> Unit)? = null` and render it in place of `IconOrImage` when non-null. Keep the 48dp `heightIn`, the paddings and the typography exactly as they are — this is the centralisation the KDoc at `Preference.kt:65` defends.

- [ ] **Step 5: Read the accent in `SearchScreen.kt`**

In `SearchScreen` (the `title = { Text(title) }` path at `SearchScreen.kt:103`), read `LocalSectionAccent.current` and, when it is non-null, draw the title area's thin accent. When null, render exactly as today.

- [ ] **Step 6: Run tests and build**

Run: `./gradlew test -PtestBuildType=runTests -PskipNetworkTests --tests '*SectionAccentTest*'` → PASS, 3 tests.
Run: `./gradlew assembleDebug` → BUILD SUCCESSFUL. The `@Preview` composables in `Preference.kt` still compile, which is what guards the unchanged row.

- [ ] **Step 7: Commit**

```bash
git add app/src/main/java/helium314/keyboard/settings/sections/SectionAccent.kt app/src/main/java/helium314/keyboard/settings/sections/SectionIcon.kt app/src/main/java/helium314/keyboard/settings/preferences/Preference.kt app/src/main/java/helium314/keyboard/settings/SearchScreen.kt app/src/test/java/helium314/keyboard/settings/sections/SectionAccentTest.kt
git commit -m "settings: leading slot, tinted section icon and group accent"
```

---

### Task 3: Split PreferencesScreen into three

**Files:**
- Create: `app/src/main/java/helium314/keyboard/settings/screens/FeedbackScreen.kt`, `ClipboardScreen.kt`
- Modify: `app/src/main/java/helium314/keyboard/settings/screens/ToolbarScreen.kt` (absorbs the additional-keys and popup/hint items)
- Modify: `app/src/main/java/helium314/keyboard/settings/screens/PreferencesScreen.kt` (the `items` list goes; `createPreferencesSettings` stays untouched)
- Modify: `app/src/main/java/helium314/keyboard/settings/SettingsNavHost.kt` (routes `Feedback`, `Clipboard`; drop `Preferences`)
- Test: `app/src/test/java/helium314/keyboard/settings/sections/PreferencesSplitTest.kt`

**Interfaces:**
- Consumes: `createPreferencesSettings(context)` and `createToolbarSettings(context)`, unchanged, from `SettingsContainer.kt:67`.
- Produces: `FeedbackScreen(onClickBack: () -> Unit)`, `ClipboardScreen(onClickBack: () -> Unit)`, and exported `val feedbackItems: List<Any?>`, `val clipboardItems: List<Any?>`, `val keysAndToolbarItems: List<Any?>` so the split is assertable.

The split, exactly as the spec fixes it:

| items | goes to |
|---|---|
| `PREF_VIBRATE_ON`, `PREF_VIBRATION_DURATION_SETTINGS`, `PREF_VIBRATE_IN_DND_MODE`, `PREF_SOUND_ON`, `PREF_KEYPRESS_SOUND_VOLUME` | `FeedbackScreen` |
| `settings_category_additional_keys`' 7 items + `PREF_SHOW_HINTS`, `PREF_POPUP_KEYS_HINT_ORDER`, `PREF_POPUP_KEYS_ORDER`, `PREF_SHOW_POPUP_HINTS`, `PREF_SHOW_TLD_POPUP_KEYS`, `PREF_POPUP_ON`, `PREF_SHOW_EMOJI_DESCRIPTIONS` | `ToolbarScreen` |
| `settings_category_clipboard_history`' 5 items | `ClipboardScreen` |
| `PREF_SAVE_SUBTYPE_PER_APP` | Task 4, into `LanguageScreen` |

- [ ] **Step 1: Write the failing test**

```kotlin
@RunWith(RobolectricTestRunner::class)
class PreferencesSplitTest {
    @Test fun `no setting is lost in the split`() {
        val before = oldPreferencesItems().filterIsInstance<String>().toSet()
        val after = (feedbackItems + clipboardItems + keysAndToolbarItems)
            .filterIsInstance<String>().toSet() + Settings.PREF_SAVE_SUBTYPE_PER_APP
        assertEquals(emptySet<String>(), before - after)
    }
    @Test fun `no setting lands on two screens`() {
        val all = (feedbackItems + clipboardItems + keysAndToolbarItems).filterIsInstance<String>()
        assertEquals(all.size, all.toSet().size)
    }
    @Test fun `feedback holds only haptics and sound`() {
        assertEquals(
            setOf(
                Settings.PREF_VIBRATE_ON, Settings.PREF_VIBRATION_DURATION_SETTINGS,
                Settings.PREF_VIBRATE_IN_DND_MODE, Settings.PREF_SOUND_ON,
                Settings.PREF_KEYPRESS_SOUND_VOLUME,
            ),
            feedbackItems.filterIsInstance<String>().toSet(),
        )
    }
    @Test fun `SettingsContainer still constructs`() {
        SettingsContainer(ApplicationProvider.getApplicationContext())
    }
}
```

`oldPreferencesItems()` is a private helper in the test holding the 25 keys the pre-split `PreferencesScreen` listed, copied from git history — the test's job is to prove nothing fell out, so the old list has to be written down once.

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew test -PtestBuildType=runTests -PskipNetworkTests --tests '*PreferencesSplitTest*'`
Expected: FAIL — `feedbackItems` unresolved.

- [ ] **Step 3: Write the three item lists and the two new screens**

Each screen is a `SearchSettingsScreen(onClickBack, title, items)` in the shape `PreferencesScreen` already uses, carrying over the conditional guards that belong to its own items (`hasVibrator()`, the `PREF_VIBRATE_ON` and `PREF_SOUND_ON` sub-item guards, the clipboard-enabled guards, the `PREF_SHOW_HINTS` and number-row guards).

- [ ] **Step 4: Register the routes**

Add `Feedback` and `Clipboard` composables to `SettingsNavHost`. Remove the `Preferences` route and its `MainSettingsScreen` callback. First confirm nothing else navigates to it:

Run: `grep -rn "SettingsDestination.Preferences" app/src/main/java`
Expected: no hits outside `SettingsNavHost.kt` and `MainSettingsScreen.kt`.

- [ ] **Step 5: Run tests to verify they pass**

Run: `./gradlew test -PtestBuildType=runTests -PskipNetworkTests --tests '*PreferencesSplitTest*'`
Expected: PASS, 4 tests.

- [ ] **Step 6: Commit**

```bash
git add app/src/main/java/helium314/keyboard/settings/screens/ app/src/main/java/helium314/keyboard/settings/SettingsNavHost.kt app/src/test/java/helium314/keyboard/settings/sections/PreferencesSplitTest.kt app/src/main/res/values*/strings.xml
git commit -m "settings: split Preferences into Feedback, Clipboard and the toolbar screen"
```

---

### Task 4: The four re-parentings

**Files:**
- Modify: `app/src/main/java/helium314/keyboard/settings/screens/LanguageScreen.kt` (secondary layouts row + `PREF_SAVE_SUBTYPE_PER_APP`)
- Modify: `app/src/main/java/helium314/keyboard/settings/screens/TextCorrectionScreen.kt` (dictionaries row)
- Modify: `app/src/main/java/helium314/keyboard/settings/screens/AppearanceScreen.kt` (theme-editor row, next to `PREF_THEME_COLORS` at line 68)
- Modify: `app/src/main/java/helium314/keyboard/settings/screens/GestureTypingScreen.kt` (gesture-data row)
- Test: `app/src/test/java/helium314/keyboard/settings/sections/ReparentingTest.kt`

**Interfaces:**
- Consumes: `SettingsDestination.Layouts`, `.Dictionaries`, `.Theming`, `.DataGathering`.
- Produces: nothing other tasks consume. Each change is one `Preference` row with a `NextScreenIcon()` and an `onClick` that navigates.

- [ ] **Step 1: Write the failing test**

```kotlin
@RunWith(RobolectricTestRunner::class)
class ReparentingTest {
    @Test fun `gesture data row hides once the gathering window closes`() {
        assertFalse(showGestureDataRow(END_DATE_EPOCH_MILLIS + TWO_WEEKS_IN_MILLIS + 1))
        assertTrue(showGestureDataRow(END_DATE_EPOCH_MILLIS - 1))
    }
    @Test fun `gesture typing screen still has its own settings when the row is gone`() {
        assertTrue(gestureTypingItems().filterIsInstance<String>().isNotEmpty())
    }
}
```

The second test is Review Focus 4: it pins that Psaní tahem does not become an empty screen in January.

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew test -PtestBuildType=runTests -PskipNetworkTests --tests '*ReparentingTest*'`
Expected: FAIL — `showGestureDataRow` unresolved.

- [ ] **Step 3: Extract `showGestureDataRow(now: Long): Boolean`**

Lift the date condition currently inline at `MainSettingsScreen.kt:94` into a pure function in `settings/sections/SettingsSections.kt`, taking `now` so it is testable, and call it from `GestureTypingScreen`.

- [ ] **Step 4: Add the four rows**

One `Preference` row per screen, each at the position the spec names. In `AppearanceScreen` the theme-editor row sits immediately after the `PREF_THEME_COLORS` / `PREF_THEME_COLORS_NIGHT` pair.

- [ ] **Step 5: Run tests and build**

Run: `./gradlew test -PtestBuildType=runTests -PskipNetworkTests --tests '*ReparentingTest*'` → PASS, 2 tests.
Run: `./gradlew assembleDebug` → BUILD SUCCESSFUL.

- [ ] **Step 6: Commit**

```bash
git add app/src/main/java/helium314/keyboard/settings/screens/ app/src/main/java/helium314/keyboard/settings/sections/SettingsSections.kt app/src/test/java/helium314/keyboard/settings/sections/ReparentingTest.kt app/src/main/res/values*/strings.xml
git commit -m "settings: re-parent layouts, dictionaries, theming and gesture data"
```

---

### Task 5: Per-app themes become a screen

**Files:**
- Create: `app/src/main/java/helium314/keyboard/theming/settings/AppThemesScreen.kt`
- Modify: `app/src/main/java/helium314/keyboard/theming/settings/AppThemesDialog.kt` (its body becomes the screen's content; the `AlertDialog` wrapper goes)
- Modify: `app/src/main/java/helium314/keyboard/theming/settings/ThemeEditorScreen.kt` (the row at line 326 navigates instead of opening a dialog)
- Modify: `app/src/main/java/helium314/keyboard/settings/SettingsNavHost.kt` (route `AppThemes`)
- Test: `app/src/test/java/helium314/keyboard/theming/perapp/AppThemesScreenTest.kt`

**Interfaces:**
- Consumes: `AppThemes.configuredApps(prefs): Map<String, Pair<String?, String?>>`, `AppThemes.setThemeFor(context, packageName, night, themeName)` — unchanged.
- Produces: `AppThemesScreen(onClickBack: () -> Unit)`.

The dialog's content and behaviour do not change. Only its container and its entry point do.

- [ ] **Step 1: Write the failing test**

```kotlin
@RunWith(RobolectricTestRunner::class)
class AppThemesScreenTest {
    @Test fun `search finds per-app themes by title`() {
        val container = SettingsContainer(ApplicationProvider.getApplicationContext())
        assertTrue(container.filter("app").any { it.key == SettingsWithoutKey.APP_THEMES })
    }
    @Test fun `the route is registered`() {
        assertEquals("app_themes", SettingsDestination.AppThemes)
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew test -PtestBuildType=runTests -PskipNetworkTests --tests '*AppThemesScreenTest*'`
Expected: FAIL — `SettingsWithoutKey.APP_THEMES` unresolved.

- [ ] **Step 3: Move the dialog's body into `AppThemesScreen`**

Add `APP_THEMES = "app_themes"` to `SettingsWithoutKey`. The screen is a `SearchSettingsScreen(onClickBack, title = stringResource(R.string.theming_per_app), settings = emptyList())` whose content is the list, the note and the add button that `AppThemesDialog` holds today, lifted verbatim. The `Half` and add-dialog composables stay where they are.

- [ ] **Step 4: Point the theme editor's row at the route**

Replace `showAppThemes`/`AppThemesDialog` at `ThemeEditorScreen.kt:322–331` with a row that calls `SettingsDestination.navigateTo(SettingsDestination.AppThemes)`. Keep the `configuredApps` count as its summary.

- [ ] **Step 5: Register the `Setting` and the route**

Add the `Setting` to `createSettings` so search reaches it, and the `composable(SettingsDestination.AppThemes)` entry to `SettingsNavHost`.

- [ ] **Step 6: Run tests to verify they pass**

Run: `./gradlew test -PtestBuildType=runTests -PskipNetworkTests --tests '*AppThemesScreenTest*'`
Expected: PASS, 2 tests.

- [ ] **Step 7: Commit**

```bash
git add app/src/main/java/helium314/keyboard/theming/settings/ app/src/main/java/helium314/keyboard/settings/ app/src/test/java/helium314/keyboard/theming/perapp/AppThemesScreenTest.kt
git commit -m "theming: per-app themes move from a dialog to a searchable screen"
```

---

### Task 6: Register the screens search cannot reach

**Files:**
- Modify: `app/src/main/java/helium314/keyboard/settings/SettingsContainer.kt`
- Create: `app/src/main/java/helium314/keyboard/settings/sections/SectionSettings.kt`
- Test: `app/src/test/java/helium314/keyboard/settings/sections/SectionSearchTest.kt`

**Interfaces:**
- Consumes: `SettingsSections.all` from Task 1, `SettingsWithoutKey` constants.
- Produces: `fun createSectionSettings(context: Context): List<Setting>` — one `Setting` per section row and per re-parented screen, added to `createSettings`.

New `SettingsWithoutKey` constants: `SCREEN_THEMING`, `SCREEN_EXPANDER`, `SCREEN_DICTIONARIES`, `SCREEN_LANGUAGES`, `SCREEN_GESTURE_DATA`, `SCREEN_FEEDBACK`, `SCREEN_CLIPBOARD`.

- [ ] **Step 1: Write the failing test**

```kotlin
@RunWith(RobolectricTestRunner::class)
class SectionSearchTest {
    private val container = SettingsContainer(ApplicationProvider.getApplicationContext())
    @Test fun `every section is findable by its own title`() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        SettingsSections.all.forEach { section ->
            val title = ctx.getString(section.titleRes)
            assertTrue(title, container.filter(title.substringBefore(' ')).any { it.title == title })
        }
    }
    @Test fun `the re-parented screens are findable too`() {
        listOf(
            SettingsWithoutKey.SCREEN_THEMING, SettingsWithoutKey.SCREEN_DICTIONARIES,
            SettingsWithoutKey.SCREEN_GESTURE_DATA,
        ).forEach { key -> assertNotNull(key, container[key]) }
    }
    @Test fun `no key is registered twice`() {
        SettingsContainer(ApplicationProvider.getApplicationContext())  // throws on a duplicate
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew test -PtestBuildType=runTests -PskipNetworkTests --tests '*SectionSearchTest*'`
Expected: FAIL — `SCREEN_THEMING` unresolved.

- [ ] **Step 3: Implement `createSectionSettings` and add it to `createSettings`**

Each `Setting` renders a `Preference` that navigates to its route. `SettingsContainer`'s duplicate-key check is the guard that this does not collide with an existing registration — so a key that `createAppearanceSettings` already registers must not be re-added.

- [ ] **Step 4: Run tests to verify they pass**

Run: `./gradlew test -PtestBuildType=runTests -PskipNetworkTests --tests '*SectionSearchTest*'`
Expected: PASS, 3 tests.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/helium314/keyboard/settings/ app/src/test/java/helium314/keyboard/settings/sections/SectionSearchTest.kt
git commit -m "settings: register every section and re-parented screen for search"
```

---

### Task 7: The keyboard preview card

**Files:**
- Create: `app/src/main/java/helium314/keyboard/settings/sections/KeyboardPreviewCard.kt`
- Test: `app/src/test/java/helium314/keyboard/settings/sections/PreviewSubtitleTest.kt`

**Interfaces:**
- Consumes: `themePreviewColors(context, themeName, night): ThemePreviewColors?` (`ThemePreview.kt:134`), `ThemePreview(colors, theme, modifier, scale, showSuggestions)` (`ThemePreview.kt:43`), `ThemeSlots.isNight(context)`, `AppThemes.configuredApps(prefs)`, `KeyboardTheme.getAvailableDefaultColors(prefs, night)`.
- Produces:
  - `fun previewSubtitle(slotLabel: String, themeName: String?, appsLabel: String?): String` — pure, testable. `themeName` is null for a built-in or Material You; `appsLabel` is the already-resolved plural string ("1 aplikace", "2 aplikace") or null when no app has its own theme, so the function does no resource lookup and stays unit-testable.
  - `@Composable fun KeyboardPreviewCard(onClick: () -> Unit, modifier: Modifier = Modifier)`.

- [ ] **Step 1: Write the failing test**

```kotlin
class PreviewSubtitleTest {
    @Test fun `a built-in slot shows the slot alone, never a raw preference value`() {
        assertEquals("Noc", previewSubtitle("Noc", null, null))
    }
    @Test fun `a fork theme appends its name`() {
        assertEquals("Noc · Inkoust", previewSubtitle("Noc", "Inkoust", null))
    }
    @Test fun `the apps label is appended when present`() {
        assertEquals("Noc · 2 aplikace", previewSubtitle("Noc", null, "2 aplikace"))
        assertEquals("Noc · Inkoust · 1 aplikace", previewSubtitle("Noc", "Inkoust", "1 aplikace"))
    }
    @Test fun `no apps adds nothing`() {
        assertFalse(previewSubtitle("Den", "Inkoust", null).contains("aplikace"))
    }
}
```

The first test is Review Focus 1. The plural forms come from a `plurals` resource, as `prefs_suggestion_override_apps_count` already does; `KeyboardPreviewCard` resolves it and passes the string in, which is why `appsLabel` is a `String?` and not an `Int`.

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew test -PtestBuildType=runTests -PskipNetworkTests --tests '*PreviewSubtitleTest*'`
Expected: FAIL — `previewSubtitle` unresolved.

- [ ] **Step 3: Implement `previewSubtitle`**

Signature as above; joins the non-empty parts with `" · "`.

- [ ] **Step 4: Implement `KeyboardPreviewCard`**

Resolves the live slot through `ThemeSlots.isNight`, reads `PREF_THEME_COLORS` or `PREF_THEME_COLORS_NIGHT`, passes `themeName = null` when that name is in `KeyboardTheme.getAvailableDefaultColors`, and calls `themePreviewColors`. **When `themePreviewColors` returns null, draw the card with the subtitle and no preview rather than an empty box** (Review Focus 2). Refresh through `SettingsActivity.prefChanged`, the way `PreferencesScreen.kt:39` does.

- [ ] **Step 5: Run tests and build**

Run: `./gradlew test -PtestBuildType=runTests -PskipNetworkTests --tests '*PreviewSubtitleTest*'` → PASS, 4 tests.
Run: `./gradlew assembleDebug` → BUILD SUCCESSFUL.

- [ ] **Step 6: Commit**

```bash
git add app/src/main/java/helium314/keyboard/settings/sections/KeyboardPreviewCard.kt app/src/test/java/helium314/keyboard/settings/sections/PreviewSubtitleTest.kt app/src/main/res/values*/strings.xml
git commit -m "settings: keyboard preview card for the home screen"
```

---

### Task 8: The new home screen

**Files:**
- Create: `app/src/main/java/helium314/keyboard/settings/sections/SectionsHomeScreen.kt`
- Modify: `app/src/main/java/helium314/keyboard/settings/screens/MainSettingsScreen.kt` (body replaced by a call into the new screen)
- Modify: `app/src/main/java/helium314/keyboard/settings/SettingsNavHost.kt` (the `Settings` composable's callbacks)
- Test: `app/src/test/java/helium314/keyboard/settings/sections/RouteReachabilityTest.kt`

**Interfaces:**
- Consumes: `SettingsSections.all`, `accentFor`, `LocalSectionAccent`, `SectionIcon`, `KeyboardPreviewCard`, `showGestureDataRow`.
- Produces: `SectionsHomeScreen(onClickSection: (String) -> Unit, onClickPreview: () -> Unit, onClickBack: () -> Unit)`.

- [ ] **Step 1: Write the failing test**

```kotlin
@RunWith(RobolectricTestRunner::class)
class RouteReachabilityTest {
    @Test fun `every route the old home screen reached is still registered`() {
        val old = listOf(
            "languages", "preferences", "appearance", "toolbar", "gesture_typing",
            "data_gathering", "text_correction", "layouts", "dictionaries", "expander",
            "theming", "advanced", "about",
        )
        val known = navHostRoutes()
        (old - "preferences").forEach { assertTrue(it, it in known) }
    }
    @Test fun `the expander route survives as a start destination`() {
        assertTrue(SettingsDestination.Expander in navHostRoutes())
    }
    @Test fun `every section route is registered in the nav host`() {
        val known = navHostRoutes()
        SettingsSections.all.forEach { assertTrue(it.route, it.route in known) }
    }
}
```

`navHostRoutes()` is a test helper reading the route constants the nav host registers. If the `composable(...)` calls cannot be introspected, make `SettingsNavHost` build from a `val routes: List<String>` the test can read — that is a smaller change than leaving this untested, and it is the second acceptance criterion in the spec.

The second test is Review Focus 5's companion: `SettingsActivity.kt:143` uses `Expander` as a `startDestination`, entered without the home screen existing.

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew test -PtestBuildType=runTests -PskipNetworkTests --tests '*RouteReachabilityTest*'`
Expected: FAIL — `navHostRoutes` unresolved.

- [ ] **Step 3: Implement `SectionsHomeScreen`**

A `Column` in a `verticalScroll` — the preview card first, then, for each group in order, a `PreferenceCategory` with the group's heading and a `PreferenceGroup` holding its sections' rows. Each row is a `Preference` with `leading = { SectionIcon(section.iconRes, accentFor(section.group, MaterialTheme.colorScheme)) }` and a trailing `NextScreenIcon()`. Jazyky a rozvržení keeps today's enabled-subtypes summary. Gesture typing is filtered by `GestureAvailability.gestureDecodingAvailable()`.

- [ ] **Step 4: Replace `MainSettingsScreen`'s body**

`MainSettingsScreen` becomes a thin wrapper that calls `SectionsHomeScreen`, so the nav host's existing `composable(SettingsDestination.Settings)` entry keeps working and the fourteen callbacks collapse to one `onClickSection: (String) -> Unit`.

- [ ] **Step 5: Provide the accent per section**

Wrap each destination's `composable(...)` body in `CompositionLocalProvider(LocalSectionAccent provides accentFor(group, scheme))` for the ten section routes. Routes with no section — `Debug`, `Colors`, `Subtype`, `PersonalDictionary` — provide nothing and inherit.

- [ ] **Step 6: Run the whole suite**

Run: `./gradlew test -PtestBuildType=runTests -PskipNetworkTests`
Expected: PASS, zero failures.

- [ ] **Step 7: Hand check on the phone**

Run: `./gradlew assembleOptimized` and install over the existing build. Check: the ten rows in four groups, four distinct accent colours, the preview card showing the live theme, per-app themes reachable in two taps from Vzhled a motivy and findable by searching "app", and every section opening the screen its name promises.

- [ ] **Step 8: Commit**

```bash
git add app/src/main/java/helium314/keyboard/settings/ app/src/test/java/helium314/keyboard/settings/sections/RouteReachabilityTest.kt app/src/main/res/values*/strings.xml
git commit -m "settings: ten sections in four groups on the home screen"
```

---

## Notes for the implementer

- **The string resources** for the four group headings and the ten section names are the one thing the spec deliberately leaves open. Use the names in the spec's home-screen sketch as a starting point; Olda will change them once he sees them on the phone, and they are a one-line edit each.
- **The icons' shapes** are likewise open. Task 1's tests guard only that there are ten of them and none repeats.
- **Do not touch** `latin/settings/Settings.java`, `Defaults.kt`, or any `PREF_*` constant. If a task seems to need one changed, that is a sign the split has gone wrong.
