# Per-app suggestion override — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Show suggestions in apps the user names by hand, so upstream's indiscriminate
*Always show suggestions* can go back off.

**Architecture:** A new fork module holds the decision and the stored list. It feeds the override
path upstream already has — `SettingsValues.mOverrideShowingSuggestions` — so one expression in one
upstream file changes and nothing about those fields behaves differently otherwise. The list is
edited through an app picker copied from the gesture-data exclusions dialog.

**Tech Stack:** Kotlin, Java (upstream files), Jetpack Compose (settings UI), `kotlin.test` for pure
tests, Robolectric for the ones that need `EditorInfo`.

**Spec:** `docs/superpowers/specs/2026-12-18-per-app-suggestion-override-design.md`

## Global Constraints

- **No `INTERNET` permission, and no new permission at all.** The manifest's existing `<queries>`
  block already covers launcher activities, which is all the picker needs.
- Every new file starts with `// SPDX-License-Identifier: GPL-3.0-only`.
- Feature logic lives in `helium314/keyboard/suggestionoverride/`. Upstream files take the smallest
  possible hunk.
- Every new English string goes into **six** files: `values/strings.xml`, `values-en-rGB`,
  `values-en-rAU`, `values-en-rCA`, `values-en-rIN` and `values-cs`. The phone's locale list is
  `[en_CZ, cs_CZ, de_CZ]` and Android resolves `en_CZ` to `values-en-rGB`, so a string present only
  in `values/` renders in American spelling. The other 55 locale files are left alone.
- Unit tests run with `./gradlew testRunTestsUnitTest -PtestBuildType=runTests -PskipNetworkTests`.
  A green run is **zero** failures.
- The package-name list is stored as one comma-joined string, matching
  `GestureDataGatheringSettings.setAppExclusions`.

## Review Focus

Five things the spec implies and no task's happy-path test covers. Each has its test added to the
task that owns the code.

1. **Substring collisions.** `cz.mafra.jizdnirady` listed must not force suggestions in
   `cz.mafra.jizdnirady.pro`. Splitting a comma-joined string and comparing with `in` on a
   `Collection<String>` is exact, but a `String.contains` slip would pass every happy-path test.
   → Task 1.
2. **Blank entries in a stale list.** A pref string left as `",,"` by an earlier write must not
   produce an entry that matches an empty or blank package name. → Task 1.
3. **A listed app's password field.** The user named the app, not every field in it; a forced
   suggestion strip over a password is the one unrecoverable failure here. → Task 2.
4. **A listed app's non-text field.** A phone-number or number field has
   `mMayOverrideShowingSuggestions == false`, so the override cannot apply. Expected: no
   suggestions and no crash, i.e. the gate wins over the list. → Task 2.
5. **Clearing the selection to nothing.** Deselecting the last app must write an empty list, not
   leave the previous string in place. → Task 2's test class, which the dialog relies on.

---

### Task 1: The decision and the stored list

**Files:**
- Create: `app/src/main/java/helium314/keyboard/suggestionoverride/SuggestionOverride.kt`
- Test: `app/src/test/java/helium314/keyboard/suggestionoverride/SuggestionOverrideTest.kt`

**Interfaces:**
- Consumes: nothing.
- Produces:
  - `SuggestionOverride.PREF_FORCED_APPS: String` — `"suggestion_override_apps"`
  - `fun isForced(forcedApps: Collection<String>, packageName: String?): Boolean`
  - `@JvmStatic fun forcedForApp(prefs: SharedPreferences, packageName: String?): Boolean`
  - `fun forcedApps(prefs: SharedPreferences): Collection<String>`
  - `fun setForcedApps(context: Context, apps: Collection<String>)`
  - `@JvmStatic fun rememberApp(packageName: String?, ownPackageName: String)` and
    `val lastApp: String?`

- [ ] **Step 1: Write the failing tests**

Plain JVM, no Robolectric — `isForced` takes plain data for exactly this reason, as
`AutoCapsOverride.widen` does.

```kotlin
class SuggestionOverrideTest {
    private val idos = "cz.mafra.jizdnirady"

    @Test fun `a listed package is forced`() {
        assertTrue(SuggestionOverride.isForced(listOf(idos), idos))
    }

    @Test fun `an unlisted package is not forced`() {
        assertFalse(SuggestionOverride.isForced(listOf(idos), "org.mozilla.firefox"))
    }

    @Test fun `an empty list forces nothing`() {
        assertFalse(SuggestionOverride.isForced(emptyList(), idos))
    }

    // Review Focus 1: a suffixed sibling package must not inherit the entry.
    @Test fun `a package that merely starts with a listed one is not forced`() {
        assertFalse(SuggestionOverride.isForced(listOf(idos), "$idos.pro"))
    }

    @Test fun `a listed package that merely starts with the asked one is not forced`() {
        assertFalse(SuggestionOverride.isForced(listOf("$idos.pro"), idos))
    }

    // No EditorInfo at all. Must not match, not even against an empty list.
    @Test fun `a null package is never forced`() {
        assertFalse(SuggestionOverride.isForced(listOf(idos), null))
        assertFalse(SuggestionOverride.isForced(emptyList(), null))
    }

    // Review Focus 2: ",," from an earlier write must not become a matchable entry.
    @Test fun `blank entries match no package`() {
        assertFalse(SuggestionOverride.isForced(listOf("", " "), ""))
        assertFalse(SuggestionOverride.isForced(listOf("", " "), " "))
    }

    @Test fun `the last app holds what it is given`() {
        SuggestionOverride.rememberApp(idos, "cz.olda.keyboard")
        assertEquals(idos, SuggestionOverride.lastApp)
    }

    @Test fun `remembering null does not erase the last app`() {
        SuggestionOverride.rememberApp(idos, "cz.olda.keyboard")
        SuggestionOverride.rememberApp(null, "cz.olda.keyboard")
        assertEquals(idos, SuggestionOverride.lastApp)
    }

    // The settings screen types into its own search box; offering the keyboard itself is noise.
    @Test fun `the keyboard's own package is not remembered`() {
        SuggestionOverride.rememberApp(idos, "cz.olda.keyboard")
        SuggestionOverride.rememberApp("cz.olda.keyboard", "cz.olda.keyboard")
        assertEquals(idos, SuggestionOverride.lastApp)
    }
}
```

- [ ] **Step 2: Run the tests and verify they fail**

Run: `./gradlew testRunTestsUnitTest -PtestBuildType=runTests -PskipNetworkTests --tests "*SuggestionOverrideTest*"`
Expected: FAIL — unresolved reference `SuggestionOverride`.

- [ ] **Step 3: Implement `SuggestionOverride` in `suggestionoverride/SuggestionOverride.kt`**

An `object` with the signatures in the Interfaces block above.

- `isForced` is a membership test on the collection, not a substring test, and returns false for a
  null or blank `packageName`.
- `forcedApps(prefs)` reads `PREF_FORCED_APPS` and splits on `,`, dropping blank parts — the same
  shape as `GestureDataGatheringSettings.getAppExclusions`, but **without** its memo field: this is
  read once per field focus and a cache would need invalidating from the settings UI.
- `setForcedApps(context, apps)` writes `apps.joinToString(",")` via `context.prefs().edit {}`.
- `rememberApp` assigns to a `@Volatile private var` behind `lastApp`, ignoring null and any
  package equal to `ownPackageName`. **Do not** store this in a
  preference: `Settings.reloadOnChanged()` returns true for any key off its short list, so a write
  would reload every setting on every focus change, from inside the `SettingsValues` constructor
  that the reload path itself calls under `mSettingsValuesLock`.

Write the KDoc the way `AutoCapsOverride.kt` carries it: what the feature is, and why the decision
lives here rather than in the input type.

- [ ] **Step 4: Run the tests and verify they pass**

Run: `./gradlew testRunTestsUnitTest -PtestBuildType=runTests -PskipNetworkTests --tests "*SuggestionOverrideTest*"`
Expected: PASS, 11 tests.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/helium314/keyboard/suggestionoverride/SuggestionOverride.kt \
        app/src/test/java/helium314/keyboard/suggestionoverride/SuggestionOverrideTest.kt
git commit -m "feat: the per-app suggestion override decision and its stored list"
```

---

### Task 2: Feed it into the override path

**Files:**
- Modify: `app/src/main/java/helium314/keyboard/latin/settings/SettingsValues.java`
- Test: `app/src/test/java/helium314/keyboard/suggestionoverride/SuggestionOverrideSettingsTest.kt`

**Interfaces:**
- Consumes: `SuggestionOverride.forcedForApp(prefs, packageName)` and
  `SuggestionOverride.rememberApp(packageName, ownPackageName)` from Task 1.
- Produces: no new API. After this task `Settings.getValues().needsToLookupSuggestions()` is true
  for a listed app whose field sets `TYPE_TEXT_FLAG_NO_SUGGESTIONS`.

- [ ] **Step 1: Write the failing tests**

Robolectric, because `EditorInfo` and `InputAttributes` are Android classes. Set up like
`InputLogicTest`: `@RunWith(RobolectricTestRunner::class)` with the same `@Config(shadows = [...])`
list, and `Robolectric.setupService(LatinIME::class.java)` so `Settings` is initialised. Drive the
state under test through the public `Settings.getInstance().loadSettings(context, locale,
inputAttributes)`, which takes the `InputAttributes` to use.

```kotlin
private val idos = "cz.mafra.jizdnirady"
private val noSuggestions = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS

private fun load(inputType: Int, packageName: String) { /* build EditorInfo, call loadSettings */ }

@Test fun `a listed app gets suggestions in a field that declines them`() {
    setForcedApps(listOf(idos))
    load(noSuggestions, idos)
    assertTrue(Settings.getValues().needsToLookupSuggestions())
}

@Test fun `an unlisted app still gets none`() {
    setForcedApps(listOf(idos))
    load(noSuggestions, "org.mozilla.firefox")
    assertFalse(Settings.getValues().needsToLookupSuggestions())
}

@Test fun `an empty list changes nothing`() {
    setForcedApps(emptyList())
    load(noSuggestions, idos)
    assertFalse(Settings.getValues().needsToLookupSuggestions())
}

// The web-edit-text exception exists because the global switch is indiscriminate. A named app is not.
@Test fun `a listed app gets suggestions in a web edit field too`() {
    setForcedApps(listOf(idos))
    load(noSuggestions or InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT, idos)
    assertTrue(Settings.getValues().needsToLookupSuggestions())
}

// Review Focus 3: the one unrecoverable failure. The user named the app, not every field in it.
@Test fun `a listed app's password field is never overridden`() {
    setForcedApps(listOf(idos))
    load(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD, idos)
    assertFalse(Settings.getValues().needsToLookupSuggestions())
}

@Test fun `a listed app's visible password field is never overridden`() {
    setForcedApps(listOf(idos))
    load(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, idos)
    assertFalse(Settings.getValues().needsToLookupSuggestions())
}

// Review Focus 4: mMayOverrideShowingSuggestions is false off TYPE_CLASS_TEXT; the gate wins.
@Test fun `a listed app's number field is not overridden`() {
    setForcedApps(listOf(idos))
    load(InputType.TYPE_CLASS_NUMBER, idos)
    assertFalse(Settings.getValues().needsToLookupSuggestions())
}

// Review Focus 5: deselecting the last app must clear the string, not leave the old one.
@Test fun `clearing the selection stores an empty list`() {
    SuggestionOverride.setForcedApps(ctx, listOf(idos, "org.mozilla.firefox"))
    SuggestionOverride.setForcedApps(ctx, emptyList())
    assertTrue(SuggestionOverride.forcedApps(ctx.prefs()).isEmpty())
    load(noSuggestions, idos)
    assertFalse(Settings.getValues().needsToLookupSuggestions())
}
```

`setForcedApps` is the Task 1 writer; `PREF_SHOW_SUGGESTIONS` must be true and the toolbar mode must
show the strip for `mSuggestionsEnabled` to be reachable at all, so set both in a `@BeforeTest`
alongside `PREF_ALWAYS_SHOW_SUGGESTIONS = false` — the whole point is that the global switch is off.

- [ ] **Step 2: Run the tests and verify they fail**

Run: `./gradlew testRunTestsUnitTest -PtestBuildType=runTests -PskipNetworkTests --tests "*SuggestionOverrideSettingsTest*"`
Expected: FAIL — the first test asserts true and gets false.

- [ ] **Step 3: Replace the `mOverrideShowingSuggestions` expression in `SettingsValues.java:275`**

The existing expression ANDs the global pref with the web-edit-text clause. Keep both, and OR the
per-app list in front of them, inside the existing `mMayOverrideShowingSuggestions &&`:

```java
mOverrideShowingSuggestions = mInputAttributes.mMayOverrideShowingSuggestions
        && (SuggestionOverride.forcedForApp(prefs, mInputAttributes.mTargetApplicationPackageName)
            || (prefs.getBoolean(Settings.PREF_ALWAYS_SHOW_SUGGESTIONS, Defaults.PREF_ALWAYS_SHOW_SUGGESTIONS)
                && ((inputAttributes.mInputType & InputType.TYPE_MASK_VARIATION) != InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT
                    || !prefs.getBoolean(Settings.PREF_ALWAYS_SHOW_SUGGESTIONS_EXCEPT_WEB_TEXT, Defaults.PREF_ALWAYS_SHOW_SUGGESTIONS_EXCEPT_WEB_TEXT))));
```

`mMayOverrideShowingSuggestions` stays the outermost gate: that is what keeps passwords and
non-text fields out, and Review Focus 3 and 4 are asserting exactly it.

- [ ] **Step 4: Add the `rememberApp` call**

In the same constructor, after `mInputAttributes` is assigned:
`SuggestionOverride.rememberApp(mInputAttributes.mTargetApplicationPackageName, context.getPackageName())`
— the second argument is what keeps the picker from offering the keyboard's own settings screen.

Add a one-line comment naming the feature, so a future merge sees why the expression grew.

- [ ] **Step 5: Run the tests and verify they pass**

Run: `./gradlew testRunTestsUnitTest -PtestBuildType=runTests -PskipNetworkTests --tests "*SuggestionOverride*"`
Expected: PASS, both classes.

- [ ] **Step 6: Commit**

```bash
git add app/src/main/java/helium314/keyboard/latin/settings/SettingsValues.java \
        app/src/main/java/helium314/keyboard/suggestionoverride/SuggestionOverride.kt \
        app/src/test/java/helium314/keyboard/suggestionoverride/
git commit -m "feat: force suggestions in apps on the override list"
```

---

### Task 3: The app picker dialog

**Files:**
- Create: `app/src/main/java/helium314/keyboard/settings/dialogs/ForcedSuggestionAppsDialog.kt`
- Test: none of its own. The storage round-trip the dialog depends on (Review Focus 5) is asserted
  in Task 2's `SuggestionOverrideSettingsTest`, where the Robolectric `Context` already exists; a
  Compose test for a dialog this thin would test Compose.

**Interfaces:**
- Consumes: `SuggestionOverride.forcedApps`, `setForcedApps`, `lastApp` from Task 1;
  `AppsUtils.getPackagesWithNameAndIcon(packageManager)`, which returns
  `List<Triple<packageName, label, icon>>`.
- Produces: `@Composable fun ForcedSuggestionAppsDialog(onDismissRequest: () -> Unit)`.

- [ ] **Step 1: Build the dialog**

Model it on the included-apps dialog in
`settings/screens/gesturedata/BackgroundGatheringSettings.kt:223-290`: a `ThreeButtonAlertDialog`
holding a search `TextField` and a `LazyColumn` of rows, each row an icon, the app label and the
package name underneath, toggling on click. Load the package list off the main thread with
`LaunchedEffect` + `Dispatchers.IO`, as that screen does.

Differences from the model, all deliberate:
- selection is an **inclusion** list, not exclusions, and there is no include-by-default switch
- sort order is: selected first, then `SuggestionOverride.lastApp`, then the rest by lowercase label
- the selection is written with `setForcedApps` on dismiss

- [ ] **Step 2: Verify it compiles and the suite is still green**

Run: `./gradlew assembleDebug && ./gradlew testRunTestsUnitTest -PtestBuildType=runTests -PskipNetworkTests`
Expected: BUILD SUCCESSFUL and zero test failures.

- [ ] **Step 3: Commit**

```bash
git add app/src/main/java/helium314/keyboard/settings/dialogs/ForcedSuggestionAppsDialog.kt
git commit -m "feat: app picker for the suggestion override list"
```

---

### Task 4: The settings entry and its strings

**Files:**
- Modify: `app/src/main/java/helium314/keyboard/settings/screens/TextCorrectionScreen.kt`
- Modify: `app/src/main/res/values/strings.xml`, `values-en-rGB/strings.xml`,
  `values-en-rAU/strings.xml`, `values-en-rCA/strings.xml`, `values-en-rIN/strings.xml`,
  `values-cs/strings.xml`

**Interfaces:**
- Consumes: `ForcedSuggestionAppsDialog` from Task 3, `SuggestionOverride.PREF_FORCED_APPS` and
  `forcedApps` from Task 1.
- Produces: nothing further.

- [ ] **Step 1: Add the strings**

Three, in all six files. English (`values/` and the four `-en-r*` neighbours, British spelling
where it differs):

| name | text |
|---|---|
| `prefs_suggestion_override_apps` | `Force suggestions in these apps` |
| `prefs_suggestion_override_apps_summary` | `Show suggestions in apps that ask for them to be hidden. Applies only to the apps you choose, unlike “Always show suggestions”.` |
| `prefs_suggestion_override_apps_count` | `%d apps chosen` |

Czech (`values-cs/`):

| name | text |
|---|---|
| `prefs_suggestion_override_apps` | `Vynutit návrhy v těchto aplikacích` |
| `prefs_suggestion_override_apps_summary` | `Zobrazovat návrhy i v aplikacích, které si je nepřejí. Platí jen pro vybrané aplikace, na rozdíl od „Vždy zobrazovat návrhy“.` |
| `prefs_suggestion_override_apps_count` | `Vybráno aplikací: %d` |

- [ ] **Step 2: Add the setting to the screen**

Two edits, mirroring how `AutoCapsOverride.PREF_AUTO_CAP_OVERRIDE` already appears in this file:

1. In the `items` list, immediately after the `PREF_ALWAYS_SHOW_SUGGESTIONS_EXCEPT_WEB_TEXT` line:
   `if (suggestionsEnabled) SuggestionOverride.PREF_FORCED_APPS else null`
2. In `createCorrectionSettings`, a `Setting(context, SuggestionOverride.PREF_FORCED_APPS,
   R.string.prefs_suggestion_override_apps, R.string.prefs_suggestion_override_apps_summary)` whose
   body is a `Preference` that opens `ForcedSuggestionAppsDialog` on click. Its description is the
   count string when the list is non-empty and the summary string when it is empty.

- [ ] **Step 3: Verify it builds and the suite is still green**

Run: `./gradlew assembleDebug && ./gradlew testRunTestsUnitTest -PtestBuildType=runTests -PskipNetworkTests`
Expected: BUILD SUCCESSFUL and zero test failures.

- [ ] **Step 4: Check the strings landed in all six files**

Run: `grep -c prefs_suggestion_override_apps app/src/main/res/values{,-en-rGB,-en-rAU,-en-rCA,-en-rIN,-cs}/strings.xml`
Expected: `3` for each of the six.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/helium314/keyboard/settings/screens/TextCorrectionScreen.kt \
        app/src/main/res/values/strings.xml app/src/main/res/values-en-rGB/strings.xml \
        app/src/main/res/values-en-rAU/strings.xml app/src/main/res/values-en-rCA/strings.xml \
        app/src/main/res/values-en-rIN/strings.xml app/src/main/res/values-cs/strings.xml
git commit -m "feat: settings entry for the per-app suggestion override"
```

---

### Task 5: Verify on the phone

**Files:** none.

**Interfaces:** consumes everything above.

- [ ] **Step 1: Build and install the variant that goes on the phone**

Run: `./gradlew assembleOptimized`, then install over the existing build. Not the CI artifact — it
is signed with a key generated on the runner and Android will refuse the update.

- [ ] **Step 2: Turn the global switch back off**

Text correction → Suggestions → *Always show suggestions* **off**. This is the point of the feature;
leaving it on would hide whether the list works.

- [ ] **Step 3: Add IDOS and check it**

Pick IDOS in *Force suggestions in these apps*. Suggestions appear in the station fields.

- [ ] **Step 4: Check what must not have changed**

- Type a few station names and confirm the text is not mangled. This is the failure mode upstream's
  warning is about and the one thing this design does not change; if it bites, the finding belongs
  in the design doc before anything else is built on it.
- A password field in any app, IDOS included, still shows no suggestions.
- An app not on the list that declined suggestions before still declines them.
- **Dictionary learning now reaches listed apps.** `needsToLookupSuggestions()` also gates addition
  to the user-history dictionary (`InputLogic.java:1831`), so type a nonsense word in a listed app
  and check whether it is later offered in an ordinary field elsewhere. Expected: it is. This is not
  a defect to fix, it is the documented consequence — see the design doc's section 2 — but it should
  be seen once rather than discovered later.

- [ ] **Step 5: Record the result**

Append what happened to the design doc's section 8, then commit and push the branch.
