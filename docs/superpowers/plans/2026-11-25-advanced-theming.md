# Advanced Theming Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make a keyboard theme one named bundle that owns shape, typography and background alongside HeliBoard's existing colours, assignable to a Light and a Dark slot, editable with a live preview, and portable as a `.kbtheme` file.

**Architecture:** A new `helium314.keyboard.theming` module owns the token model, its store, the resolver and the editor. HeliBoard's named colour themes, per-colour editor and day/night switching are reused untouched; the bundle is keyed by the same theme name. Values reach the keyboard by replacing the *default* argument in existing preference lookups, so an explicitly set preference always wins and hand-tuned landscape values survive a theme switch.

**Tech Stack:** Kotlin, `kotlinx.serialization` (JSON), Jetpack Compose for settings, JUnit 4 + Robolectric 4.16.1 for tests.

**Spec:** `docs/superpowers/specs/2026-11-25-advanced-theming-design.md`

## Global Constraints

- No `INTERNET` permission, ever. `.kbtheme` moves only as a local file via share-sheet out / document-picker in.
- `minSdk = 21`. `RenderEffect` (API 31) and `StateListDrawable.getStateDrawable` (API 29) are unavailable — no API-gated branches, pick an approach that works at 21. Core library desugaring is **off** (the dependency at `app/build.gradle.kts:129` is declared but `isCoreLibraryDesugaringEnabled` is never set), so `java.time` is off limits too; use `Calendar`.
- Every new file starts with `// SPDX-License-Identifier: GPL-3.0-only`.
- All new code under `app/src/main/java/helium314/keyboard/theming/`. Shared upstream files get the one-line hooks listed per task and nothing more.
- `ThemeStore` persists through `context.prefs()` (HeliBoard's own device-protected prefs), mirroring `expander/SnippetStore.kt`. A separate prefs file would be dropped by settings restore.
- Do not touch `applicationId` (`cz.olda.keyboard`) or the app name.
- Test command: `./gradlew testDebugUnitTest --tests "helium314.keyboard.theming.*"`. Full build check: `./gradlew assembleDebug`.

## Review Focus

Input classes the spec implies but which no task's happy-path tests would reach. Each has its test assigned to the task that owns the code.

1. **A `.kbtheme` whose `schema` is newer than 1** — import must refuse cleanly with a message, not crash or half-apply. (Task 8)
2. **Corrupt or truncated JSON already in prefs** — the keyboard must fall back to no theme and keep typing, never throw during keyboard creation. (Task 1)
3. **A slot naming a theme whose bundle no longer exists** — resolve to built-in defaults, no crash. (Task 2)
4. **A schedule window that crosses midnight** (22:00–06:00) — must read as night on both sides of the wrap. (Task 3)
5. **A radius set on a style that cannot express it** (Holo's 9-patch, the borderless default) — token ignored silently at render time, no crash. (Task 5)

---

### Task 1: Token model and store

**Files:**
- Create: `app/src/main/java/helium314/keyboard/theming/ThemeTokens.kt`
- Create: `app/src/main/java/helium314/keyboard/theming/ThemeStore.kt`
- Test: `app/src/test/java/helium314/keyboard/theming/ThemeStoreTest.kt`

**Interfaces:**
- Consumes: nothing.
- Produces:
  - `@Serializable data class ShapeTokens(val keyRadiusDp: Float? = null, val keyGapScale: Float? = null, val keyboardHeightScale: Float? = null, val bottomRowScale: Float? = null, val bottomPaddingScale: Float? = null, val sidePaddingScale: Float? = null, val borderWidthDp: Float? = null)`
  - `@Serializable data class TypographyTokens(val labelScale: Float? = null, val labelBold: Boolean? = null, val hintScale: Float? = null)`
  - `@Serializable data class BackgroundTokens(val solid: Int? = null, val gradientFrom: Int? = null, val gradientTo: Int? = null)`
  - `@Serializable data class MotionTokens(val profile: String? = null, val durationMultiplier: Float? = null)`
  - `@Serializable data class KbTheme(val shape: ShapeTokens = ShapeTokens(), val typography: TypographyTokens = TypographyTokens(), val background: BackgroundTokens = BackgroundTokens(), val motion: MotionTokens = MotionTokens())`
  - `object ThemeStore` with `fun get(context: Context, themeName: String): KbTheme?`, `fun put(context: Context, themeName: String, theme: KbTheme)`, `fun delete(context: Context, themeName: String)`, `fun rename(context: Context, from: String, to: String)`, `fun names(context: Context): Set<String>`

Every token is nullable and defaults to null. Null means "this theme does not set it", which is what the precedence rule in Task 2 keys on. `MotionTokens` is stored and serialised but no code reads it in this plan — the P3 motion item turns it on.

- [ ] **Step 1: Write the failing tests**

```kotlin
@RunWith(RobolectricTestRunner::class)
class ThemeStoreTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    @Test fun roundTripsATheme() {
        val theme = KbTheme(shape = ShapeTokens(keyRadiusDp = 12f, keyGapScale = 1.15f))
        ThemeStore.put(context, "Soft Lavender", theme)
        assertEquals(theme, ThemeStore.get(context, "Soft Lavender"))
    }

    @Test fun absentThemeIsNull() {
        assertNull(ThemeStore.get(context, "Nope"))
    }

    @Test fun unknownKeysAreIgnored() {
        context.prefs().edit { putString("theme_bundle_X", """{"shape":{"keyRadiusDp":8.0},"newGroup":{"a":1}}""") }
        assertEquals(8f, ThemeStore.get(context, "X")?.shape?.keyRadiusDp)
    }

    // Review Focus 2
    @Test fun corruptJsonResolvesToNull() {
        context.prefs().edit { putString("theme_bundle_X", "{not json") }
        assertNull(ThemeStore.get(context, "X"))
    }

    @Test fun deleteRemovesIt() {
        ThemeStore.put(context, "X", KbTheme())
        ThemeStore.delete(context, "X")
        assertNull(ThemeStore.get(context, "X"))
    }

    @Test fun renameMovesItAndLeavesNoOrphan() {
        ThemeStore.put(context, "A", KbTheme(shape = ShapeTokens(keyGapScale = 2f)))
        ThemeStore.rename(context, "A", "B")
        assertNull(ThemeStore.get(context, "A"))
        assertEquals(2f, ThemeStore.get(context, "B")?.shape?.keyGapScale)
    }

    @Test fun namesListsStoredThemesOnly() {
        ThemeStore.put(context, "A", KbTheme())
        ThemeStore.put(context, "B", KbTheme())
        assertEquals(setOf("A", "B"), ThemeStore.names(context))
    }
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew testDebugUnitTest --tests "helium314.keyboard.theming.ThemeStoreTest"`
Expected: FAIL — unresolved reference `ThemeStore`.

- [ ] **Step 3: Implement `ThemeTokens.kt` with the data classes above**

- [ ] **Step 4: Implement `ThemeStore.kt`**

Key scheme `theme_bundle_<themeName>`, declared as a `private const val KEY_PREFIX = "theme_bundle_"`. Use `Json { ignoreUnknownKeys = true }` and wrap decoding in `runCatching { … }.getOrNull()`, exactly as `SnippetStore.getAll` does — this is what makes Review Focus 2 pass. `names` derives from `context.prefs().all.keys` filtered by the prefix.

- [ ] **Step 5: Run tests to verify they pass**

Run: `./gradlew testDebugUnitTest --tests "helium314.keyboard.theming.ThemeStoreTest"`
Expected: PASS, 7 tests.

- [ ] **Step 6: Commit**

```bash
git add app/src/main/java/helium314/keyboard/theming app/src/test/java/helium314/keyboard/theming
git commit -m "feat(theming): add theme token model and store"
```

---

### Task 2: Resolver and the eight default-replacement hooks

**Files:**
- Create: `app/src/main/java/helium314/keyboard/theming/ThemeResolver.kt`
- Modify: `app/src/main/java/helium314/keyboard/latin/settings/Settings.java` — the six accessors at `readSplitSpacerScale`, `readBottomPaddingScale`, `readSidePaddingScale`, `readHeightScale`, `readBottomRowScale`, `readKeyGapScale` (lines ~446-486)
- Modify: `app/src/main/java/helium314/keyboard/latin/settings/SettingsValues.java:337-338`
- Test: `app/src/test/java/helium314/keyboard/theming/ThemeResolverTest.kt`

**Interfaces:**
- Consumes: `ThemeStore.get`, `KbTheme` (Task 1).
- Produces: `object ThemeResolver` with `fun activeThemeName(context: Context): String?`, `fun active(context: Context): KbTheme?`, and one accessor per hooked token, each taking the built-in default and returning it when the theme is silent:
  - `fun keyGapScale(context: Context, builtIn: Float): Float`
  - `fun keyboardHeightScale(context: Context, builtIn: Float): Float`
  - `fun bottomRowScale(context: Context, builtIn: Float): Float`
  - `fun bottomPaddingScale(context: Context, builtIn: Float): Float`
  - `fun sidePaddingScale(context: Context, builtIn: Float): Float`
  - `fun splitSpacerScale(context: Context, builtIn: Float): Float`
  - `fun labelScale(context: Context, builtIn: Float): Float`
  - `fun hintScale(context: Context, builtIn: Float): Float`

`activeThemeName` reads the slot the current night state selects — `Settings.PREF_THEME_COLORS_NIGHT` when night, `Settings.PREF_THEME_COLORS` otherwise. In this task it takes the night flag from `ResourceUtils.isNight` + `PREF_THEME_DAY_NIGHT`, the same expression `getColorsForCurrentTheme` uses; Task 3 replaces that with the four-way mode.

The six `Settings.java` accessors take a `SharedPreferences`, not a `Context`. Add a `Context` parameter to the resolver calls by using the application context the resolver caches, or change each accessor's signature — **implementer's choice, but it must be consistent across all six**, and the existing callers must keep compiling.

- [ ] **Step 1: Write the failing tests**

```kotlin
@RunWith(RobolectricTestRunner::class)
class ThemeResolverTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    @Test fun builtInWinsWhenNoThemeActive() {
        assertEquals(1.0f, ThemeResolver.keyGapScale(context, 1.0f))
    }

    @Test fun themeBeatsBuiltIn() {
        ThemeStore.put(context, "T", KbTheme(shape = ShapeTokens(keyGapScale = 1.5f)))
        context.prefs().edit { putString(Settings.PREF_THEME_COLORS, "T") }
        assertEquals(1.5f, ThemeResolver.keyGapScale(context, 1.0f))
    }

    @Test fun builtInWinsWhenThemeIsSilentOnThatToken() {
        ThemeStore.put(context, "T", KbTheme(shape = ShapeTokens(keyRadiusDp = 10f)))
        context.prefs().edit { putString(Settings.PREF_THEME_COLORS, "T") }
        assertEquals(1.0f, ThemeResolver.keyGapScale(context, 1.0f))
    }

    // the landscape-tuning anti-goal: an explicit pref must still beat the theme
    @Test fun explicitPreferenceBeatsTheme() {
        ThemeStore.put(context, "T", KbTheme(shape = ShapeTokens(keyGapScale = 1.5f)))
        context.prefs().edit {
            putString(Settings.PREF_THEME_COLORS, "T")
            putFloat(createPrefKeyForBooleanSettings(Settings.PREF_KEY_GAP_SCALE_PREFIX, 0, 2), 1.9f)
        }
        assertEquals(1.9f, Settings.readKeyGapScale(context.prefs(), false, false))
    }

    // Review Focus 3
    @Test fun slotNamingAMissingBundleFallsBackToBuiltIn() {
        context.prefs().edit { putString(Settings.PREF_THEME_COLORS, "Deleted") }
        assertEquals(1.0f, ThemeResolver.keyGapScale(context, 1.0f))
        assertNull(ThemeResolver.active(context))
    }

    @Test fun nightSlotIsUsedWhenNight() { /* force night via PREF_THEME_DAY_NIGHT + Robolectric night qualifier;
        assert the theme named by PREF_THEME_COLORS_NIGHT is the one resolved */ }
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew testDebugUnitTest --tests "helium314.keyboard.theming.ThemeResolverTest"`
Expected: FAIL — unresolved reference `ThemeResolver`.

- [ ] **Step 3: Implement `ThemeResolver.kt`**

- [ ] **Step 4: Replace the default argument in the six `Settings.java` accessors**

Each is the same shape. For `readKeyGapScale`:

```java
return prefs.getFloat(
    SettingsKt.createPrefKeyForBooleanSettings(PREF_KEY_GAP_SCALE_PREFIX, index, 2),
    ThemeResolver.INSTANCE.keyGapScale(context, defaultValue));   // was: defaultValue
```

- [ ] **Step 5: Replace the default argument on `SettingsValues.java:337-338`** for `mFontSizeMultiplier` (via `labelScale`) and `mHintFontSizeMultiplier` (via `hintScale`). Keep the existing `mShowsHints ? … : 1` guard on the hint line.

- [ ] **Step 6: Run tests and build**

Run: `./gradlew testDebugUnitTest --tests "helium314.keyboard.theming.*" && ./gradlew assembleDebug`
Expected: PASS, and BUILD SUCCESSFUL.

- [ ] **Step 7: Commit**

```bash
git add app/src/main/java/helium314/keyboard/theming app/src/main/java/helium314/keyboard/latin/settings app/src/test/java/helium314/keyboard/theming
git commit -m "feat(theming): resolve shape and type tokens as preference defaults"
```

---

### Task 3: Slots, the four-way mode, and the schedule

**Files:**
- Create: `app/src/main/java/helium314/keyboard/theming/ThemeSlots.kt`
- Modify: `app/src/main/java/helium314/keyboard/keyboard/KeyboardTheme.kt:136-141` (`getColorsForCurrentTheme`)
- Test: `app/src/test/java/helium314/keyboard/theming/ThemeSlotsTest.kt`

**Interfaces:**
- Consumes: nothing from earlier tasks.
- Produces: `object ThemeSlots` with
  - `enum class Mode { FOLLOW_SYSTEM, ALWAYS_LIGHT, ALWAYS_DARK, SCHEDULE }`
  - `fun mode(context: Context): Mode`, `fun setMode(context: Context, mode: Mode)`
  - `fun schedule(context: Context): Pair<Int, Int>`, `fun setSchedule(context: Context, fromMinutes: Int, toMinutes: Int)`
  - `fun isNight(context: Context, nowMinutes: Int = currentMinuteOfDay()): Boolean`
  - `fun currentMinuteOfDay(): Int`

New preference keys, private to this module: `theme_mode` (string, the enum name, default `FOLLOW_SYSTEM`) and `theme_schedule_from` / `theme_schedule_to` (minute-of-day ints, defaults 1320 = 22:00 and 360 = 06:00). `FOLLOW_SYSTEM` keeps today's behaviour exactly: `ResourceUtils.isNight(res) && PREF_THEME_DAY_NIGHT`.

**Times are minute-of-day `Int`s, not `java.time.LocalTime`.** `app/build.gradle.kts:129` declares the `desugar_jdk_libs` dependency but never sets `isCoreLibraryDesugaringEnabled`, so core library desugaring is off — and upstream's own `Log.kt:90` API-gates `LocalDateTime.now()` behind `SDK_INT >= O` for exactly that reason. `java.time` is not safely available at `minSdk 21`. Use `Calendar` in `currentMinuteOfDay()`.

- [ ] **Step 1: Write the failing tests**

```kotlin
@RunWith(RobolectricTestRunner::class)
class ThemeSlotsTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    @Test fun defaultModeIsFollowSystem() {
        assertEquals(ThemeSlots.Mode.FOLLOW_SYSTEM, ThemeSlots.mode(context))
    }

    @Test fun alwaysLightIsNeverNight() {
        ThemeSlots.setMode(context, ThemeSlots.Mode.ALWAYS_LIGHT)
        assertFalse(ThemeSlots.isNight(context))
    }

    @Test fun alwaysDarkIsAlwaysNight() {
        ThemeSlots.setMode(context, ThemeSlots.Mode.ALWAYS_DARK)
        assertTrue(ThemeSlots.isNight(context))
    }

    @Test fun scheduleInsideWindowIsNight() {
        ThemeSlots.setMode(context, ThemeSlots.Mode.SCHEDULE)
        ThemeSlots.setSchedule(context, 22 * 60, 6 * 60)
        assertTrue(ThemeSlots.isNight(context, 23 * 60 + 30))
    }

    // Review Focus 4
    @Test fun scheduleWrapsPastMidnight() {
        ThemeSlots.setMode(context, ThemeSlots.Mode.SCHEDULE)
        ThemeSlots.setSchedule(context, 22 * 60, 6 * 60)
        assertTrue(ThemeSlots.isNight(context, 2 * 60))
        assertFalse(ThemeSlots.isNight(context, 12 * 60))
        assertFalse(ThemeSlots.isNight(context, 21 * 60 + 59))
    }

    @Test fun scheduleBoundariesAreInclusiveAtFromExclusiveAtTo() {
        ThemeSlots.setMode(context, ThemeSlots.Mode.SCHEDULE)
        ThemeSlots.setSchedule(context, 22 * 60, 6 * 60)
        assertTrue(ThemeSlots.isNight(context, 22 * 60))
        assertFalse(ThemeSlots.isNight(context, 6 * 60))
    }

    @Test fun daytimeWindowDoesNotWrap() {
        ThemeSlots.setMode(context, ThemeSlots.Mode.SCHEDULE)
        ThemeSlots.setSchedule(context, 9 * 60, 17 * 60)
        assertTrue(ThemeSlots.isNight(context, 12 * 60))
        assertFalse(ThemeSlots.isNight(context, 20 * 60))
    }
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew testDebugUnitTest --tests "helium314.keyboard.theming.ThemeSlotsTest"`
Expected: FAIL — unresolved reference `ThemeSlots`.

- [ ] **Step 3: Implement `ThemeSlots.kt`**

The wrap case is the whole algorithm: when `from > to` the window spans midnight, so night is `now >= from || now < to`; otherwise it is `now >= from && now < to`.

- [ ] **Step 4: Hook `getColorsForCurrentTheme`**

Replace the `isNight` expression at `KeyboardTheme.kt:137-138` with `ThemeSlots.isNight(context)`, keeping the `SettingsActivity.forceNight ?:` short-circuit in front of it untouched — it is the settings preview flag.

- [ ] **Step 5: Point `ThemeResolver.activeThemeName` at `ThemeSlots.isNight`** instead of the inline expression it used in Task 2, so the resolver and the colours agree on which slot is live.

- [ ] **Step 6: Run tests and build**

Run: `./gradlew testDebugUnitTest --tests "helium314.keyboard.theming.*" && ./gradlew assembleDebug`
Expected: PASS, and BUILD SUCCESSFUL.

- [ ] **Step 7: Commit**

```bash
git add app/src/main/java/helium314/keyboard/theming app/src/main/java/helium314/keyboard/keyboard/KeyboardTheme.kt app/src/test/java/helium314/keyboard/theming
git commit -m "feat(theming): add always-light, always-dark and scheduled modes"
```

---

### Task 4: Keep bundles in step with rename and delete

**Files:**
- Modify: `app/src/main/java/helium314/keyboard/keyboard/KeyboardTheme.kt` — `renameUserColors` (ends ~line 466, just before `return true`)
- Modify: `app/src/main/java/helium314/keyboard/settings/dialogs/ColorThemePickerDialog.kt:242-248` — the `onConfirmed` block
- Test: `app/src/test/java/helium314/keyboard/theming/ThemeLifecycleTest.kt`

**Interfaces:**
- Consumes: `ThemeStore.rename`, `ThemeStore.delete`, `ThemeStore.get` (Task 1).
- Produces: nothing new.

`ColorsScreen.kt:138` calls `renameUserColors` on every keystroke, so the bundle walks through intermediate names. That is wasteful but correct and lands on the final name — do not try to debounce it.

- [ ] **Step 1: Write the failing tests**

```kotlin
@RunWith(RobolectricTestRunner::class)
class ThemeLifecycleTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    @Test fun bundleFollowsAColourThemeRename() {
        ThemeStore.put(context, "A", KbTheme(shape = ShapeTokens(keyGapScale = 1.3f)))
        KeyboardTheme.writeUserColors(context.prefs(), "A", emptyList())
        assertTrue(KeyboardTheme.renameUserColors("A", "B", context.prefs()))
        assertNull(ThemeStore.get(context, "A"))
        assertEquals(1.3f, ThemeStore.get(context, "B")?.shape?.keyGapScale)
    }

    @Test fun aRefusedRenameLeavesTheBundleAlone() {
        ThemeStore.put(context, "A", KbTheme(shape = ShapeTokens(keyGapScale = 1.3f)))
        KeyboardTheme.writeUserColors(context.prefs(), "A", emptyList())
        KeyboardTheme.writeUserColors(context.prefs(), "B", emptyList())
        assertFalse(KeyboardTheme.renameUserColors("A", "B", context.prefs()))
        assertEquals(1.3f, ThemeStore.get(context, "A")?.shape?.keyGapScale)
    }

    @Test fun walkingThroughIntermediateNamesEndsOnTheFinalOne() {
        ThemeStore.put(context, "A", KbTheme(shape = ShapeTokens(keyGapScale = 1.3f)))
        KeyboardTheme.writeUserColors(context.prefs(), "A", emptyList())
        listOf("A" to "B", "B" to "Bl", "Bl" to "Blue").forEach { (from, to) ->
            KeyboardTheme.renameUserColors(from, to, context.prefs())
        }
        assertEquals(setOf("Blue"), ThemeStore.names(context))
    }
}
```

The delete path lives in a Compose dialog and is not unit-testable here; it is covered by the manual check in Task 10.

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew testDebugUnitTest --tests "helium314.keyboard.theming.ThemeLifecycleTest"`
Expected: FAIL — the bundle stays under the old name.

- [ ] **Step 3: Add the rename hook** inside `renameUserColors`, after the `prefs.edit { … }` block and before `return true`, so a refused rename (blank name or collision — both return early) never moves the bundle.

- [ ] **Step 4: Add the delete hook** in `ColorThemePickerDialog`'s `onConfirmed`, beside the three `remove(…)` calls.

- [ ] **Step 5: Run tests and build**

Run: `./gradlew testDebugUnitTest --tests "helium314.keyboard.theming.*" && ./gradlew assembleDebug`
Expected: PASS, and BUILD SUCCESSFUL.

- [ ] **Step 6: Commit**

```bash
git commit -am "feat(theming): move and delete bundles with their colour theme"
```

---

### Task 5: Code-built rounded key backgrounds

**Files:**
- Create: `app/src/main/java/helium314/keyboard/theming/ThemeDrawables.kt`
- Modify: `app/src/main/java/helium314/keyboard/latin/common/Colors.kt` — `selectAndColorDrawable` (lines 67-83)
- Test: `app/src/test/java/helium314/keyboard/theming/ThemeDrawablesTest.kt`

**Interfaces:**
- Consumes: `ThemeResolver.active` (Task 2).
- Produces: `object ThemeDrawables` with
  - `fun supportsRadius(themeStyle: String, hasBorders: Boolean): Boolean`
  - `fun roundedKeyBackground(radiusDp: Float, context: Context): StateListDrawable`

`supportsRadius` returns true only for `KeyboardTheme.STYLE_MATERIAL` with borders on and `KeyboardTheme.STYLE_ROUNDED` with borders on — the only drawables that already carry a `<corners>`. `STYLE_HOLO` is 9-patch PNG and the borderless variants are a bare `@color`, so both return false and the token is ignored.

Colouring downstream is `DrawableCompat.setTintList` with `PorterDuff.Mode.MULTIPLY` (`Colors.kt:320`), so every `GradientDrawable` this builds must have a **white** (`Color.WHITE`) solid colour or it will tint to the wrong shade. The state list must carry the same states the XML declares, in the same order: `state_active`+`state_pressed`, `state_active`, `state_checkable`+`state_checked`+`state_pressed`, `state_checkable`+`state_pressed`, `state_checkable`+`state_checked`, `state_checkable`, `state_empty`+`state_pressed`, `state_empty`, `state_pressed`, then the default.

- [ ] **Step 1: Write the failing tests**

```kotlin
@RunWith(RobolectricTestRunner::class)
class ThemeDrawablesTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    // Review Focus 5
    @Test fun onlyBorderedMaterialAndRoundedSupportRadius() {
        assertTrue(ThemeDrawables.supportsRadius(KeyboardTheme.STYLE_MATERIAL, true))
        assertTrue(ThemeDrawables.supportsRadius(KeyboardTheme.STYLE_ROUNDED, true))
        assertFalse(ThemeDrawables.supportsRadius(KeyboardTheme.STYLE_HOLO, true))
        assertFalse(ThemeDrawables.supportsRadius(KeyboardTheme.STYLE_MATERIAL, false))
        assertFalse(ThemeDrawables.supportsRadius(KeyboardTheme.STYLE_ROUNDED, false))
    }

    @Test fun builtDrawableIsStatefulAndWhiteBased() {
        val d = ThemeDrawables.roundedKeyBackground(12f, context)
        assertTrue(d.isStateful)
        val layer = d.current as GradientDrawable
        assertEquals(Color.WHITE, layer.color?.defaultColor)
    }

    @Test fun radiusIsAppliedInPixels() {
        val expected = 12f * context.resources.displayMetrics.density
        val d = ThemeDrawables.roundedKeyBackground(12f, context)
        assertEquals(expected, (d.current as GradientDrawable).cornerRadius, 0.01f)
    }

    @Test fun pressedStateDiffersFromDefault() {
        val d = ThemeDrawables.roundedKeyBackground(12f, context)
        d.state = intArrayOf(android.R.attr.state_pressed)
        val pressed = d.current
        d.state = intArrayOf()
        assertNotSame(pressed, d.current)
    }
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew testDebugUnitTest --tests "helium314.keyboard.theming.ThemeDrawablesTest"`
Expected: FAIL — unresolved reference `ThemeDrawables`.

- [ ] **Step 3: Implement `ThemeDrawables.kt`**

- [ ] **Step 4: Hook `selectAndColorDrawable`**

In the `KEY_BACKGROUND, MORE_SUGGESTIONS_WORD_BACKGROUND, ACTION_KEY_POPUP_KEYS_BACKGROUND, POPUP_KEYS_BACKGROUND` branch and the `FUNCTIONAL_KEY_BACKGROUND` branch, return `ThemeDrawables.roundedKeyBackground(…)` when the active theme sets `shape.keyRadiusDp` **and** `supportsRadius` is true for the current style and border setting; otherwise fall through to the existing `attr.getDrawable(…)` exactly as today. The popup panel, key preview and suggestion backgrounds keep their own radii — a deliberate v1 inconsistency, recorded in the spec.

- [ ] **Step 5: Run tests and build**

Run: `./gradlew testDebugUnitTest --tests "helium314.keyboard.theming.*" && ./gradlew assembleDebug`
Expected: PASS, and BUILD SUCCESSFUL.

- [ ] **Step 6: Commit**

```bash
git commit -am "feat(theming): apply a theme key corner radius where the style allows it"
```

---

### Task 6: Background gradient

**Files:**
- Modify: `app/src/main/java/helium314/keyboard/latin/settings/Settings.java` — `readUserBackgroundImage` (line 501)
- Test: `app/src/test/java/helium314/keyboard/theming/ThemeBackgroundTest.kt`

**Interfaces:**
- Consumes: `ThemeResolver.active` (Task 2), `BackgroundTokens` (Task 1).
- Produces: `fun ThemeResolver.backgroundDrawable(context: Context): Drawable?` — a `GradientDrawable` from `gradientFrom`/`gradientTo` when both are set, a `ColorDrawable` when only `solid` is, else null.

A user-chosen image file must keep winning over a theme gradient, and the existing `sCachedBackgroundImages` cache must not be allowed to cache a gradient under an image's slot — check the theme only on the path where no image file exists.

- [ ] **Step 1: Write the failing tests**

```kotlin
@RunWith(RobolectricTestRunner::class)
class ThemeBackgroundTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    @Test fun noThemeAndNoImageGivesNull() {
        assertNull(Settings.readUserBackgroundImage(context, false))
    }

    @Test fun themeGradientIsUsedWhenNoImageFile() {
        ThemeStore.put(context, "T", KbTheme(background = BackgroundTokens(gradientFrom = Color.RED, gradientTo = Color.BLUE)))
        context.prefs().edit { putString(Settings.PREF_THEME_COLORS, "T") }
        assertTrue(Settings.readUserBackgroundImage(context, false) is GradientDrawable)
    }

    @Test fun solidOnlyGivesAColorDrawable() {
        ThemeStore.put(context, "T", KbTheme(background = BackgroundTokens(solid = Color.GREEN)))
        context.prefs().edit { putString(Settings.PREF_THEME_COLORS, "T") }
        assertEquals(Color.GREEN, (Settings.readUserBackgroundImage(context, false) as ColorDrawable).color)
    }

    @Test fun silentThemeStillGivesNull() {
        ThemeStore.put(context, "T", KbTheme())
        context.prefs().edit { putString(Settings.PREF_THEME_COLORS, "T") }
        assertNull(Settings.readUserBackgroundImage(context, false))
    }
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew testDebugUnitTest --tests "helium314.keyboard.theming.ThemeBackgroundTest"`
Expected: FAIL — null returned where a drawable is expected.

- [ ] **Step 3: Implement `backgroundDrawable` in `ThemeResolver.kt`**

- [ ] **Step 4: Hook `readUserBackgroundImage`** — on the `if (!image.isFile()) return null;` line, return the theme's drawable instead of null, without writing it into `sCachedBackgroundImages`.

- [ ] **Step 5: Run tests and build**

Run: `./gradlew testDebugUnitTest --tests "helium314.keyboard.theming.*" && ./gradlew assembleDebug`
Expected: PASS, and BUILD SUCCESSFUL.

- [ ] **Step 6: Commit**

```bash
git commit -am "feat(theming): let a theme set a solid or gradient keyboard background"
```

---

### Task 7: Contrast check

**Files:**
- Create: `app/src/main/java/helium314/keyboard/theming/ThemeContrast.kt`
- Test: `app/src/test/java/helium314/keyboard/theming/ThemeContrastTest.kt`

**Interfaces:**
- Consumes: nothing from earlier tasks.
- Produces: `object ThemeContrast` with `const val MIN_RATIO = 4.5`, `fun ratio(foreground: Int, background: Int): Double`, `fun passes(foreground: Int, background: Int): Boolean`

Use `androidx.core.graphics.ColorUtils.calculateContrast`, already on the classpath and already imported in `Colors.kt`. Do **not** use `isGoodContrast` — it is Euclidean RGB distance and cannot express a ratio.

- [ ] **Step 1: Write the failing tests**

```kotlin
class ThemeContrastTest {
    @Test fun blackOnWhiteIsTheMaximum() {
        assertEquals(21.0, ThemeContrast.ratio(Color.BLACK, Color.WHITE), 0.1)
    }

    @Test fun identicalColoursFail() {
        assertFalse(ThemeContrast.passes(Color.GRAY, Color.GRAY))
    }

    @Test fun theSpecsSoftLavenderLabelOnKeyPasses() {
        // keyLabel #1F1B3A on key #FFFFFF
        assertTrue(ThemeContrast.passes(0xFF1F1B3A.toInt(), Color.WHITE))
    }

    @Test fun aKnownFailingPairFails() {
        // hint #5D5875 on functionalKey #DCD7EC is below 4.5:1
        assertFalse(ThemeContrast.passes(0xFF5D5875.toInt(), 0xFFDCD7EC.toInt()))
    }

    @Test fun thresholdIsFourPointFive() {
        assertEquals(4.5, ThemeContrast.MIN_RATIO, 0.0)
    }
}
```

If the fourth assertion turns out to be wrong for those two colours, compute the real ratio and pick a pair that genuinely fails — do not loosen `MIN_RATIO`.

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew testDebugUnitTest --tests "helium314.keyboard.theming.ThemeContrastTest"`
Expected: FAIL — unresolved reference `ThemeContrast`.

- [ ] **Step 3: Implement `ThemeContrast.kt`**

- [ ] **Step 4: Run tests to verify they pass**

Run: `./gradlew testDebugUnitTest --tests "helium314.keyboard.theming.ThemeContrastTest"`
Expected: PASS, 5 tests.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/helium314/keyboard/theming/ThemeContrast.kt app/src/test/java/helium314/keyboard/theming/ThemeContrastTest.kt
git commit -m "feat(theming): add a WCAG 4.5:1 contrast check"
```

---

### Task 8: `.kbtheme` import and export

**Files:**
- Create: `app/src/main/java/helium314/keyboard/theming/KbThemeFile.kt`
- Test: `app/src/test/java/helium314/keyboard/theming/KbThemeFileTest.kt`

**Interfaces:**
- Consumes: `KbTheme`, `ThemeStore` (Task 1); `KeyboardTheme.readUserColors` / `writeUserColors` / `readUserAllColors` / `writeUserAllColors` / `getUnusedThemeName` (upstream).
- Produces: `object KbThemeFile` with
  - `const val SCHEMA = 1`
  - `fun encode(context: Context, themeName: String): String`
  - `sealed interface ImportResult { data class Ok(val themeName: String) : ImportResult; data class Failed(val reason: String) : ImportResult }`
  - `fun decodeAndStore(context: Context, json: String): ImportResult`

The on-disk shape is the spec's example verbatim — `schema`, `name`, `mode`, `surfaces`, `text`, `accent`, `shape`, `motion`. Colours come from upstream's stores on export and go back to them on import; the token groups come from `ThemeStore`. Unknown **keys** are ignored (`ignoreUnknownKeys = true`); an unknown **schema** is refused.

- [ ] **Step 1: Write the failing tests**

```kotlin
@RunWith(RobolectricTestRunner::class)
class KbThemeFileTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    private val specExample = """
        {"schema":1,"name":"Soft Lavender","mode":"light",
         "surfaces":{"background":"#ECE9F5","key":"#FFFFFF","functionalKey":"#DCD7EC"},
         "text":{"keyLabel":"#1F1B3A","hint":"#5D5875"},
         "accent":"#CFC7FF",
         "shape":{"keyRadius":12,"keyGap":5,"keyHeight":50},
         "motion":{"profile":"soft","duration":1.0}}
    """.trimIndent()

    @Test fun theSpecsExampleImports() {
        val r = KbThemeFile.decodeAndStore(context, specExample)
        assertTrue(r is KbThemeFile.ImportResult.Ok)
        assertEquals(12f, ThemeStore.get(context, (r as KbThemeFile.ImportResult.Ok).themeName)?.shape?.keyRadiusDp)
    }

    @Test fun roundTripsThroughEncode() {
        ThemeStore.put(context, "T", KbTheme(shape = ShapeTokens(keyRadiusDp = 9f, keyGapScale = 1.2f)))
        KeyboardTheme.writeUserColors(context.prefs(), "T", emptyList())
        val r = KbThemeFile.decodeAndStore(context, KbThemeFile.encode(context, "T"))
        val name = (r as KbThemeFile.ImportResult.Ok).themeName
        assertEquals(9f, ThemeStore.get(context, name)?.shape?.keyRadiusDp)
        assertEquals(1.2f, ThemeStore.get(context, name)?.shape?.keyGapScale)
    }

    // Review Focus 1
    @Test fun aNewerSchemaIsRefusedNotHalfApplied() {
        val before = ThemeStore.names(context)
        val r = KbThemeFile.decodeAndStore(context, specExample.replace("\"schema\":1", "\"schema\":2"))
        assertTrue(r is KbThemeFile.ImportResult.Failed)
        assertEquals(before, ThemeStore.names(context))
    }

    @Test fun unknownKeysAreIgnored() {
        val r = KbThemeFile.decodeAndStore(context, specExample.replace("\"mode\":\"light\"", "\"mode\":\"light\",\"future\":{\"x\":1}"))
        assertTrue(r is KbThemeFile.ImportResult.Ok)
    }

    @Test fun malformedJsonIsRefused() {
        assertTrue(KbThemeFile.decodeAndStore(context, "{nope") is KbThemeFile.ImportResult.Failed)
    }

    @Test fun importingTwiceDoesNotOverwriteTheFirst() {
        val a = (KbThemeFile.decodeAndStore(context, specExample) as KbThemeFile.ImportResult.Ok).themeName
        val b = (KbThemeFile.decodeAndStore(context, specExample) as KbThemeFile.ImportResult.Ok).themeName
        assertNotEquals(a, b)
        assertNotNull(ThemeStore.get(context, a))
    }
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew testDebugUnitTest --tests "helium314.keyboard.theming.KbThemeFileTest"`
Expected: FAIL — unresolved reference `KbThemeFile`.

- [ ] **Step 3: Implement `KbThemeFile.kt`**

Validate `schema` before writing anything, so a refused file leaves both stores untouched. Hex colour strings (`#RRGGBB`) convert with `toColorInt`, already used in `KeyboardTheme.kt`. Name collisions go through `KeyboardTheme.getUnusedThemeName`.

- [ ] **Step 4: Run tests to verify they pass**

Run: `./gradlew testDebugUnitTest --tests "helium314.keyboard.theming.KbThemeFileTest"`
Expected: PASS, 6 tests.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/helium314/keyboard/theming/KbThemeFile.kt app/src/test/java/helium314/keyboard/theming/KbThemeFileTest.kt
git commit -m "feat(theming): read and write versioned .kbtheme files"
```

---

### Task 9: Shipped presets, seeding and reset

**Files:**
- Create: `app/src/main/java/helium314/keyboard/theming/ShippedThemes.kt`
- Test: `app/src/test/java/helium314/keyboard/theming/ShippedThemesTest.kt`

**Interfaces:**
- Consumes: `KbTheme`, `ThemeStore` (Task 1); `KeyboardTheme.writeUserColors` / `writeUserAllColors` (upstream).
- Produces: `object ShippedThemes` with
  - `val names: List<String>` — exactly `["Soft Lavender", "Soft Night", "Paper", "Graphite", "High Contrast Light", "AMOLED Black"]`
  - `fun seedIfNeeded(context: Context)` — writes any preset name that has no colour entry yet; never touches one that exists
  - `fun resetAll(context: Context)` — overwrites all six back to their shipped values

Soft Lavender's colours are pinned by the spec: background `#ECE9F5`, key `#FFFFFF`, functionalKey `#DCD7EC`, keyLabel `#1F1B3A`, hint `#5D5875`, accent `#CFC7FF`, and shape keyRadius 12, keyGap 5, keyHeight 50. The other five are the implementer's to pick within their stated character: Paper warm and low contrast, Graphite, High Contrast Light, AMOLED Black (true black background), Soft Night.

`seedIfNeeded` must be called once from app startup — add the call where `AppUpgrade`/`LatinIME` already does first-run work, and make it cheap enough to run on every start.

- [ ] **Step 1: Write the failing tests**

```kotlin
@RunWith(RobolectricTestRunner::class)
class ShippedThemesTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    @Test fun thereAreSixPresets() {
        assertEquals(6, ShippedThemes.names.size)
        assertTrue("Soft Lavender" in ShippedThemes.names)
        assertTrue("AMOLED Black" in ShippedThemes.names)
    }

    @Test fun seedingCreatesBundlesAndColoursForAllSix() {
        ShippedThemes.seedIfNeeded(context)
        ShippedThemes.names.forEach {
            assertNotNull("bundle missing for $it", ThemeStore.get(context, it))
            assertTrue("colours missing for $it", context.prefs().contains(Settings.PREF_USER_COLORS_PREFIX + it))
        }
    }

    @Test fun seedingTwiceDoesNotClobberMyEdits() {
        ShippedThemes.seedIfNeeded(context)
        ThemeStore.put(context, "Paper", KbTheme(shape = ShapeTokens(keyGapScale = 9f)))
        ShippedThemes.seedIfNeeded(context)
        assertEquals(9f, ThemeStore.get(context, "Paper")?.shape?.keyGapScale)
    }

    @Test fun resetRestoresAModifiedPreset() {
        ShippedThemes.seedIfNeeded(context)
        val shipped = ThemeStore.get(context, "Paper")
        ThemeStore.put(context, "Paper", KbTheme(shape = ShapeTokens(keyGapScale = 9f)))
        ShippedThemes.resetAll(context)
        assertEquals(shipped, ThemeStore.get(context, "Paper"))
    }

    @Test fun softLavenderMatchesTheSpecsValues() {
        ShippedThemes.seedIfNeeded(context)
        val t = ThemeStore.get(context, "Soft Lavender")!!
        assertEquals(12f, t.shape.keyRadiusDp)
        assertEquals(0xFF1F1B3A.toInt(), KeyboardTheme.determineUserColor(
            KeyboardTheme.readUserColors(context.prefs(), "Soft Lavender"), context, KeyboardTheme.COLOR_TEXT, false))
    }

    @Test fun seededPresetsPassTheirOwnContrastCheck() {
        ShippedThemes.seedIfNeeded(context)
        ShippedThemes.names.forEach { name ->
            val colors = KeyboardTheme.readUserColors(context.prefs(), name)
            val label = KeyboardTheme.determineUserColor(colors, context, KeyboardTheme.COLOR_TEXT, false)
            val key = KeyboardTheme.determineUserColor(colors, context, KeyboardTheme.COLOR_KEYS, false)
            assertTrue("$name fails 4.5:1", ThemeContrast.passes(label, key))
        }
    }
}
```

That last test is the one that keeps the five hand-picked palettes honest.

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew testDebugUnitTest --tests "helium314.keyboard.theming.ShippedThemesTest"`
Expected: FAIL — unresolved reference `ShippedThemes`.

- [ ] **Step 3: Implement `ShippedThemes.kt`**

- [ ] **Step 4: Call `seedIfNeeded` at startup** and note in a comment why it is safe to call repeatedly.

- [ ] **Step 5: Run tests and build**

Run: `./gradlew testDebugUnitTest --tests "helium314.keyboard.theming.*" && ./gradlew assembleDebug`
Expected: PASS, and BUILD SUCCESSFUL.

- [ ] **Step 6: Commit**

```bash
git add app/src/main/java/helium314/keyboard/theming app/src/test/java/helium314/keyboard/theming
git commit -m "feat(theming): seed six shipped presets with a reset action"
```

---

### Task 10: Theme editor screen, live preview and navigation

**Files:**
- Create: `app/src/main/java/helium314/keyboard/theming/settings/ThemeEditorScreen.kt`
- Create: `app/src/main/java/helium314/keyboard/theming/settings/ThemePreview.kt`
- Modify: `app/src/main/java/helium314/keyboard/settings/SettingsNavHost.kt` — import, `composable(SettingsDestination.Theming)`, the `onClickTheming` lambda, and `const val Theming = "theming"`
- Modify: `app/src/main/java/helium314/keyboard/settings/screens/MainSettingsScreen.kt` — an `onClickTheming` parameter and a `Preference` entry beside the existing Appearance one
- Modify: `app/src/main/res/values/strings.xml` — new strings, English only
- Test: manual, below

**Interfaces:**
- Consumes: everything from Tasks 1-9.
- Produces: nothing other tasks rely on.

Follow the registration pattern the text expander already uses (`SettingsNavHost.kt:25`, `:82`, `:132-134`, `:172` and `MainSettingsScreen.kt:45`, `:107-111`) so the new screen is wired the same way as the existing one.

The screen shows: the theme name; the live preview in both Light and Dark; the Shape, Typography and Background groups; mode and schedule; Import, Export and **Reset shipped presets**. The radius control is visibly disabled with a one-line reason when `ThemeDrawables.supportsRadius` is false for the current style and border setting. Contrast warnings sit inline beside the offending token and **never block saving**. Motion gets no controls.

- [ ] **Step 1: Implement `ThemePreview.kt`**

A composable taking a `KbTheme` and an `isNight` flag and rendering a representative keyboard — three or four rows with a spacebar, an action key and a functional key is enough to show radius, gap, height and label size. A real `KeyboardView` in an `AndroidView` is truer to the result; a Compose mock is lighter inside a settings screen. Either is acceptable — pick one and say which in the commit message.

- [ ] **Step 2: Implement `ThemeEditorScreen.kt`**

- [ ] **Step 3: Add the strings** to `app/src/main/res/values/strings.xml`. English only — do not touch the translation files, which come from upstream.

- [ ] **Step 4: Register the screen** in `SettingsNavHost.kt` and `MainSettingsScreen.kt`.

- [ ] **Step 5: Build and install**

Run: `./gradlew assembleDebug`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 6: Verify by hand on the phone**

These cover what the unit tests cannot reach:

1. Make a theme from scratch, set a radius and a gap, and watch the preview follow each change.
2. Assign different themes to the Light and Dark slots, then flip the system theme — the keyboard switches live, with shape and type changing, and without closing or flickering.
3. Set a hand-tuned landscape key gap in Appearance, then switch themes — the landscape value survives.
4. Switch to the Holo style — the radius control is disabled with its reason shown.
5. Set Always dark, then Always light, then a 22:00–06:00 schedule, and confirm each takes effect.
6. Export a theme, delete it from the colour picker (confirming its bundle goes with it), then import the file back.
7. Rename a theme in the colours screen and confirm its shape tokens survive the rename.
8. Edit a shipped preset, then Reset shipped presets, and confirm it returns.

- [ ] **Step 7: Commit**

```bash
git add app/src/main/java/helium314/keyboard/theming app/src/main/java/helium314/keyboard/settings app/src/main/res/values/strings.xml
git commit -m "feat(theming): add the theme editor with a live keyboard preview"
```

---

## Self-review notes

- **Spec coverage.** Goals 1-6 map to Tasks 1-2 (bundle and tokens), 3 (slots and modes), 4 (lifecycle), 5-6 (shape and background rendering), 7 (contrast), 8 (`.kbtheme`), 9 (presets), 10 (editor and preview). Every cut listed under the spec's non-goals has no task, deliberately.
- **Review Focus.** All five lines have a test in the owning task: corrupt JSON (1), orphan slot (2), midnight wrap (3), newer schema (8), unsupported radius (5).
- **Type consistency.** `KbTheme` and its four token classes are defined once in Task 1 and referenced by name thereafter. `ThemeResolver`'s per-token accessors all take `(context, builtIn)` and return the built-in on silence. `ThemeStore` exposes `get/put/delete/rename/names` and nothing else.
- **Known soft spot.** Task 2 Step 3 leaves the `SharedPreferences`-versus-`Context` plumbing in `Settings.java` to the implementer. It is a real choice with two reasonable answers and the tests pin the behaviour either way; it is called out rather than guessed.
