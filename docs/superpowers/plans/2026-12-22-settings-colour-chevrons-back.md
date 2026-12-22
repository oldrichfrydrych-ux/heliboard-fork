# Settings polish: per-section colour, no home chevrons, predictive back — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Give each of the ten settings sections its own colour derived from the user's theme, drop the chevrons from the home screen's rows, and make the back gesture reveal the previous screen the way stock Android does.

**Architecture:** A section carries a hue shift in degrees; the accent is the Material scheme's `primary` rotated by that shift, with saturation and lightness kept from the scheme, so Material You and light/dark keep working. The hue maths is pure Kotlin over Compose's `Color`, not `androidx.core.graphics.ColorUtils` — see Ruling below. The home screen's rows lose their trailing chevron; rows inside sections keep theirs. The `NavHost`'s four transitions become the Material forward/backward pattern, which `navigation-compose` already seeks under a back gesture.

**Tech Stack:** Kotlin, Jetpack Compose, Material 3 1.5.0, navigation-compose 2.10.2, JUnit 4.

**Spec:** `docs/superpowers/specs/2026-12-22-settings-colour-chevrons-back-design.md`

**Worktree:** `C:/Users/Oldas/AppData/Local/Temp/claude/s/102995244989/scratchpad/polish`, branch `feat/settings-structure-identity`.

## Global Constraints

- `minSdk 24`, `targetSdk 37`, Material 3 `1.5.0`, `navigation-compose 2.10.2`. No new dependency.
- Accents come from the Material scheme, never from a hex literal. This is a unit test, not a convention.
- `android:enableOnBackInvokedCallback="true"` and `enableEdgeToEdge()` are already in place; do not re-add them.
- Keep honouring the system transition animation scale, as `SettingsNavHost` does today via `getTransitionAnimationScale`.
- New behaviour lives in `settings/sections/`; changes to upstream files stay minimal.
- Test command: `./gradlew :app:testRunTestsUnitTest -PtestBuildType=runTests -PskipNetworkTests`, adding `--tests '*Name*'` to narrow.

## Ruling, made while planning

**The design doc says to use `androidx.core.graphics.ColorUtils`. Do not.** `ColorUtils.colorToHSL` calls `android.graphics.Color`, which is not available in a plain JVM unit test, and `SectionAccentTest` is a plain JVM test — it builds schemes with `lightColorScheme()` and never touches Robolectric. Using `ColorUtils` would force the accent test into Robolectric, which is slower and would weaken the one test that pins "comes from the scheme, not a hex". The hue maths is therefore ~25 lines of pure Kotlin over Compose's `Color`, which is a value class over `ULong` and works in a plain JVM test. Cost if wrong: a few lines of colour conversion to maintain ourselves.

## Review Focus

The input classes the spec implies but which no task's tests would otherwise exercise, most likely to bite first:

1. **A near-grey `primary`** (a user theme with almost no saturation): rotating hue on a grey gives ten greys, and the whole feature silently does nothing. Pinned in Task 1.
2. **A hue shift that wraps past 360°**: arithmetic that does not wrap gives an out-of-range hue and an undefined colour. Pinned in Task 1.
3. **Two sections given the same shift** when the list grows: the colours collide and nobody notices, which is the icon-repetition bug the redesign already fixed once. Pinned in Task 1.
4. **A pure black or pure white `primary`**: lightness 0 or 1 makes hue meaningless, so all ten collapse. Pinned in Task 1.
5. **A chevron coming back** on the home rows in a later edit, which is how this regresses. Pinned in Task 2.

---

### Task 1: Each section gets its own colour

**Files:**
- Modify: `app/src/main/java/helium314/keyboard/settings/sections/SettingsSections.kt`
- Modify: `app/src/main/java/helium314/keyboard/settings/sections/SectionAccent.kt`
- Modify: `app/src/main/java/helium314/keyboard/settings/sections/SectionSettings.kt`
- Modify: `app/src/main/java/helium314/keyboard/settings/SettingsNavHost.kt`
- Test: `app/src/test/java/helium314/keyboard/settings/sections/SectionAccentTest.kt`

**Interfaces:**
- Produces: `SettingsSection.hueShift: Float` (degrees, 0 ≤ shift < 360); `fun accentFor(section: SettingsSection, scheme: ColorScheme): Color`; `internal fun Color.shiftHue(degrees: Float): Color`.
- Consumes: nothing from earlier tasks.
- **Replaces** `accentFor(group: SettingsGroup, scheme: ColorScheme)`. Both call sites move: `createSectionSettings` in `SectionSettings.kt` and the accent block in `SettingsNavHost.kt`. `SettingsGroup` itself stays — it still groups the home screen.

The ten shifts, 36° apart in list order, so sections inside one group land on neighbouring hues and the group still reads as a colour family:

| section | group | shift | | section | group | shift |
|---|---|---|---|---|---|---|
| Languages | Typing | 0 | | Clipboard | Behaviour | 216 |
| TextCorrection | Typing | 36 | | Expander | Behaviour | 252 |
| GestureTyping | Typing | 72 | | Advanced | System | 288 |
| Appearance | Look | 108 | | About | System | 324 |
| Toolbar | Look | 144 | | Feedback | Behaviour | 180 |

- [ ] **Step 1: Write the failing tests** in `SectionAccentTest.kt`, replacing the three group-based tests.

```kotlin
@Test fun `each section gets a distinct colour`()
    // SettingsSections.all.map { accentFor(it, light) } has 10 distinct entries

@Test fun `no two sections share a hue shift`()
    // SettingsSections.all.map { it.hueShift } has 10 distinct entries

@Test fun `every hue shift is in range`()
    // each shift is >= 0f and < 360f

@Test fun `a section's colour comes from the scheme, not a hardcoded hex`()
    // for every section, accentFor(section, light) != accentFor(section, dark)

@Test fun `the same scheme always gives the same colour`()
    // accentFor(section, light) == accentFor(section, light)

@Test fun `a near-grey primary still gives distinct colours`()
    // lightColorScheme(primary = Color(0xFF808080)): the 10 colours are still distinct
    // (this is the saturation floor doing its work)

@Test fun `a black primary still gives distinct colours`()
    // lightColorScheme(primary = Color.Black): the 10 colours are still distinct

@Test fun `a white primary still gives distinct colours`()
    // lightColorScheme(primary = Color.White): the 10 colours are still distinct

@Test fun `shifting hue by 360 degrees returns the same colour`()
    // Color(0xFF3366CC).shiftHue(360f) equals Color(0xFF3366CC), within 1/255 per channel

@Test fun `shifting hue past 360 degrees wraps`()
    // Color(0xFF3366CC).shiftHue(400f) equals Color(0xFF3366CC).shiftHue(40f)

@Test fun `a default primary keeps its lightness in both schemes`()
    // for every section, the HSL lightness of accentFor(section, scheme) is within 0.02
    // of the lightness of scheme.primary, for both lightColorScheme() and darkColorScheme().
    // Dark schemes have a LIGHT primary; clamping lightness towards the middle would darken
    // every icon in dark mode and cost the contrast the scheme chose.
```

- [ ] **Step 2: Run them and watch them fail**

Run: `./gradlew :app:testRunTestsUnitTest -PtestBuildType=runTests -PskipNetworkTests --tests '*SectionAccentTest*'`
Expected: FAIL — compile error, `hueShift` and the one-argument `accentFor` do not exist.

- [ ] **Step 3: Add `hueShift: Float` to `SettingsSection`** in `SettingsSections.kt`, as a constructor property after `group`, and give each of the ten entries its shift from the table above. Document on the property that the shift belongs to the section and not to its position, so reordering the list does not repaint the screen.

- [ ] **Step 4: Implement `Color.shiftHue` and the new `accentFor`** in `SectionAccent.kt`.

`shiftHue` converts sRGB to HSL, adds `degrees` modulo 360, converts back, and keeps alpha. Two clamps, and no more than two:

- **Saturation floored at `0.35f`.** Without it a grey, black or white `primary` gives ten greys and the feature silently does nothing. Material's own defaults are barely touched: the default light `primary` sits at about `0.34`, the dark one at `1.0`.
- **Lightness coerced into `0.1f..0.9f`.** This is for degenerate near-black and near-white primaries only. Do **not** pull lightness towards the middle: a dark scheme's `primary` is deliberately light (the Material default is about `0.87`), and darkening it would throw away the contrast the scheme chose. The test above pins this.

`accentFor(section, scheme)` is `scheme.primary.shiftHue(section.hueShift)`.

Keep the file's existing KDoc intent — that accents are derived and not written down — and update it to say the unit is now the section.

- [ ] **Step 5: Update both call sites.** In `SectionSettings.kt`, `createSectionSettings` passes the section. In `SettingsNavHost.kt`, the accent block already has the matching `SettingsSection`; pass it instead of `it.group`.

- [ ] **Step 6: Run the tests and watch them pass**

Run: `./gradlew :app:testRunTestsUnitTest -PtestBuildType=runTests -PskipNetworkTests --tests '*SectionAccentTest*'`
Expected: PASS, 11 tests.

- [ ] **Step 7: Run the whole suite**

Run: `./gradlew :app:testRunTestsUnitTest -PtestBuildType=runTests -PskipNetworkTests`
Expected: 0 failures, 0 errors. Any other test that called `accentFor(group, scheme)` must have been updated, not deleted.

- [ ] **Step 8: Commit**

```bash
git add -- app/src/main/java/helium314/keyboard/settings/sections/ app/src/main/java/helium314/keyboard/settings/SettingsNavHost.kt app/src/test/java/helium314/keyboard/settings/sections/SectionAccentTest.kt
git commit -m "settings: a colour per section, not per group"
```

---

### Task 2: The home screen's rows lose their chevrons

**Files:**
- Modify: `app/src/main/java/helium314/keyboard/settings/sections/SectionSettings.kt`
- Test: `app/src/test/java/helium314/keyboard/settings/sections/HomeChevronTest.kt` (create)

**Interfaces:**
- Consumes: Task 1's `accentFor(section, scheme)` at the same call site.
- Produces: nothing later tasks depend on.

The chevron goes from `createSectionSettings` only. `createReparentedSettings` keeps every one of its chevrons: inside a section those rows sit beside rows that open a dialog in place, and there the chevron is the only thing that says which is which.

There is no Compose UI test infrastructure in this project, so the guard is a source-level test, the same technique `SectionStringsTest` already uses for the string files — and for the same reason: it pins the decision rather than the rendering.

- [ ] **Step 1: Write the failing test** in `HomeChevronTest.kt`, reading `app/src/main/java/helium314/keyboard/settings/sections/SectionSettings.kt` as text.

```kotlin
@Test fun `the home screen's section rows carry no chevron`()
    // the text of createSectionSettings, from its declaration to the end of the file,
    // does not contain "NextScreenIcon"

@Test fun `the rows inside sections keep their chevrons`()
    // the text of createReparentedSettings, from its declaration to the declaration of
    // createSectionSettings, contains "NextScreenIcon" at least five times
```

- [ ] **Step 2: Run them and watch the first fail**

Run: `./gradlew :app:testRunTestsUnitTest -PtestBuildType=runTests -PskipNetworkTests --tests '*HomeChevronTest*'`
Expected: FAIL on the first test — `createSectionSettings` still draws a chevron. The second passes already.

- [ ] **Step 3: Remove the trailing chevron** from the `Preference` in `createSectionSettings`, leaving the row's name, description, click and leading icon untouched. Drop the `NextScreenIcon` import only if `createReparentedSettings` no longer needs it — it does, so keep it.

- [ ] **Step 4: Run the tests and watch them pass**

Run: `./gradlew :app:testRunTestsUnitTest -PtestBuildType=runTests -PskipNetworkTests --tests '*HomeChevronTest*'`
Expected: PASS, 2 tests.

- [ ] **Step 5: Commit**

```bash
git add -- app/src/main/java/helium314/keyboard/settings/sections/SectionSettings.kt app/src/test/java/helium314/keyboard/settings/sections/HomeChevronTest.kt
git commit -m "settings: the home rows drop a chevron that marked nothing"
```

---

### Task 3: The back gesture reveals the previous screen

**Files:**
- Modify: `app/src/main/java/helium314/keyboard/settings/SettingsNavHost.kt`

**Interfaces:**
- Consumes: nothing. Touches only the four transition arguments of the `NavHost` call.
- Produces: nothing.

**This task has no unit test, and that is a decision, not an omission.** The four transitions are `AnimatedContentTransitionScope` lambdas whose observable effect is a rendered animation; this project has no Compose UI test infrastructure, and a test asserting that a lambda returns some `EnterTransition` would pin nothing a reader cares about. It is verified in Task 4, on the phone, by performing the gesture. Note it in the ledger as a ruling.

Replace the four flat slides with the Material forward/backward pattern, keeping `animation` (which already honours the system animation scale) as the spec for every one:

| transition | what it does |
|---|---|
| `enterTransition` | slides in from the leading edge and fades in |
| `exitTransition` | scales down to `0.9f` and fades out — the screen being covered recedes |
| `popEnterTransition` | scales up from `0.9f` and fades in — the previous screen comes back |
| `popExitTransition` | slides out to the leading edge and fades out |

`navigation-compose` 2.10.2 seeks `popEnterTransition` and `popExitTransition` from the back gesture's progress, so under a drag this reads as the previous screen being revealed beneath the one leaving, returning if the finger lifts early. Keep `dir` so right-to-left layouts still slide the correct way.

- [ ] **Step 1: Replace the four transitions** in the `NavHost` call in `SettingsNavHost.kt`, per the table. `scaleIn`/`scaleOut` take a `FiniteAnimationSpec<Float>` and `fadeIn`/`fadeOut` likewise, so `animation` (typed `tween<IntOffset>`) cannot be reused as-is for them — give the scale and fade their own `tween` of the same `duration`.

- [ ] **Step 2: Build**

Run: `./gradlew assembleOptimized`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 3: Run the whole suite**

Run: `./gradlew :app:testRunTestsUnitTest -PtestBuildType=runTests -PskipNetworkTests`
Expected: 0 failures, 0 errors.

- [ ] **Step 4: Commit**

```bash
git add -- app/src/main/java/helium314/keyboard/settings/SettingsNavHost.kt
git commit -m "settings: back reveals the screen you came from"
```

---

### Task 4: Verify the three on the phone

**Files:** none.

**Interfaces:** consumes all three tasks.

The phone is a OnePlus CPH2493 on Android 16, reachable over wireless debugging. `adb` is at `C:/Users/Oldas/AppData/Local/Android/Sdk/platform-tools/adb.exe`.

- [ ] **Step 1: Check the signature before installing**

Run `apksigner verify --print-certs` on the built APK and on the APK already installed (`adb shell pm path cz.olda.keyboard.debug`, then `adb pull`).
Expected: both print SHA-256 `a3038f37504af0663fbd9cc9ff8abe33b36e5b8b61c7a3d429c468ddd085c4d3`. **If they differ, stop and do not install** — an update across a signature change means uninstalling, which destroys settings, snippets and learned dictionaries.

- [ ] **Step 2: Install, then re-select the keyboard**

Run `adb install -r <apk>`, then `adb shell ime set cz.olda.keyboard.debug/helium314.keyboard.latin.LatinIME`.
Expected: `Success`, then `adb shell settings get secure default_input_method` names Tactus. Installing over the running IME switches Android to another keyboard; re-selecting is required, not optional.

- [ ] **Step 3: Check the ten colours** — open the settings, screenshot the home screen, scroll, screenshot again.
Expected: the three rows inside Typing no longer share one colour, and no two of the ten rows look alike.

- [ ] **Step 4: Check the chevrons** — on the same screenshots.
Expected: no chevron on any of the ten home rows. Then open Appearance: "Theme shape" and "Theme per app" still have one, "Colours" and "Style" still do not.

- [ ] **Step 5: Check the back gesture** — open a section and drag slowly from the edge.
Expected: the previous screen appears beneath the one leaving and follows the finger; lifting halfway returns to the section. Note that an injected `adb input swipe` does not reproduce this reliably — it reads as a completed system back — so this step is Olda's to confirm by hand if a capture cannot show it.

- [ ] **Step 6: Report what each step showed**, including anything that did not match.

---

## Closing checks

- [ ] `git diff --name-only <merge-base> HEAD -- app/src/main/java/helium314/keyboard/latin/settings/` is empty: no `PREF_*` constant, `Settings.java` or `Defaults.kt` was touched.
- [ ] `git grep -n "accentFor(.*group" -- app/src` returns nothing: the group-based overload is gone, not merely unused.
- [ ] The whole suite is green and `assembleOptimized` succeeds at the branch tip.
