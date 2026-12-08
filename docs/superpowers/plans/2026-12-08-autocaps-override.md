# Auto-capitalisation Override Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A setting that capitalises the first letter of a sentence even in fields whose `inputType` does not ask for it, such as search boxes.

**Architecture:** A new `AutoCapsOverride` object decides eligibility and widens the field's `inputType` with `CAP_MODE_SENTENCES` at the single point where `InputLogic` asks for the caps mode. All sentence detection stays upstream's — we feed the existing machinery a corrected input rather than reimplementing it.

**Tech Stack:** Kotlin, Android `InputType` bit flags, `kotlin.test` + JUnit 4 for unit tests, Jetpack Compose for the settings row.

**Spec:** `docs/superpowers/specs/2026-12-08-autocaps-override-design.md`

## Global Constraints

- **No `INTERNET` permission, ever.** Nothing here goes near the network.
- **No new dependencies.**
- New behaviour lives in its own file; touches to HeliBoard's own classes are one line each, to keep `git merge upstream/main` clean.
- Keep the GPL-3.0 header on new files: `// SPDX-License-Identifier: GPL-3.0-only`.
- `getCurrentAutoCapsState` runs on the shift-state update path and **must not read `SharedPreferences`**. The flag is cached in `SettingsValues`.
- Default is **on** (`AutoCapsOverride.DEFAULT = true`).
- Settings keys must be unique across all screens — `SettingsContainer` throws `IllegalArgumentException("key … added twice")` on a duplicate.

**Settled minor call, differing from the spec:** the spec says the pref key is a *private* constant. It cannot be — `TextCorrectionScreen` needs it to build its `Setting`. It is a public `const val` in `AutoCapsOverride` instead. The intent the spec expressed — no key added to `Settings.java` — is preserved.

## Review Focus

Input classes the spec implies but which no task's tests would otherwise exercise. Each has its test assigned to the task that owns the code.

1. **A person-name field that already sets `CAP_MODE_WORDS`** — must be returned unchanged, or the user gets capitalisation applied twice over by two different rules. → Task 1.
2. **A field that sets only `CAP_MODE_CHARACTERS`** (ALL CAPS, e.g. a voucher code) — must be returned unchanged; widening would add sentence rules to a field that wants every letter capitalised. → Task 1.
3. **A non-text field** (`TYPE_CLASS_NUMBER`, phone, datetime) — must be returned unchanged. `TYPE_NUMBER_FLAG_DECIMAL == TYPE_TEXT_FLAG_CAP_WORDS`, so the class must be checked before any flag is read. → Task 1.
4. **A visible-password field** (`TYPE_TEXT_VARIATION_VISIBLE_PASSWORD`) — excluded. It is a password that happens to be readable, and it is a separate constant from the ordinary password type. → Task 1.
5. **`mAutoCap == false`** — the override extends auto-capitalisation; it must never resurrect it when the feature itself is off. → Task 1.

---

### Task 1: `AutoCapsOverride` — the eligibility decision

**Files:**
- Create: `app/src/main/java/helium314/keyboard/autocaps/AutoCapsOverride.kt`
- Test: `app/src/test/java/helium314/keyboard/autocaps/AutoCapsOverrideTest.kt`

**Interfaces:**
- Consumes: `helium314.keyboard.latin.utils.InputTypeUtils.isAnyPasswordInputType(Int)`, `.isUriOrEmailType(Int)`.
- Produces:
  - `const val AutoCapsOverride.PREF_AUTO_CAP_OVERRIDE: String = "auto_cap_override"`
  - `const val AutoCapsOverride.DEFAULT: Boolean = true`
  - `fun AutoCapsOverride.widen(inputType: Int, autoCap: Boolean, overrideEnabled: Boolean): Int`

  Three booleans rather than `SettingsValues`, so the function stays unit-testable without Android or Robolectric. Task 2 passes the two fields in.

- [ ] **Step 1: Write the failing tests**

`app/src/test/java/helium314/keyboard/autocaps/AutoCapsOverrideTest.kt`, in the style of `LocaleWeightingTest` — `kotlin.test`, backtick test names, a doc comment on each non-obvious case saying *why* that field is treated that way.

Let `TEXT = InputType.TYPE_CLASS_TEXT`, `NORMAL = InputType.TYPE_TEXT_VARIATION_NORMAL`, `SENTENCES = InputType.TYPE_TEXT_FLAG_CAP_SENTENCES`.

```kotlin
@Test fun `a plain search field gains the sentences flag`() {
    assertEquals(TEXT or NORMAL or SENTENCES,
        AutoCapsOverride.widen(TEXT or NORMAL, autoCap = true, overrideEnabled = true))
}

@Test fun `the override off changes nothing`()                  // returns TEXT or NORMAL unchanged
@Test fun `auto-capitalisation off is not resurrected`()        // autoCap = false -> unchanged
@Test fun `a field that already asks for sentences is untouched`()
@Test fun `a person-name field asking for words is untouched`() // TYPE_TEXT_FLAG_CAP_WORDS
@Test fun `an all-caps field is untouched`()                    // TYPE_TEXT_FLAG_CAP_CHARACTERS
@Test fun `a password field is never widened`()                 // TYPE_TEXT_VARIATION_PASSWORD
@Test fun `a visible password field is never widened`()          // TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
@Test fun `a web password field is never widened`()              // TYPE_TEXT_VARIATION_WEB_PASSWORD
@Test fun `a URI field is never widened`()                       // TYPE_TEXT_VARIATION_URI
@Test fun `an email field is never widened`()                    // TYPE_TEXT_VARIATION_EMAIL_ADDRESS
@Test fun `a web email field is never widened`()                 // TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS
@Test fun `a number field is untouched`()                        // TYPE_CLASS_NUMBER
@Test fun `a phone field is untouched`()                         // TYPE_CLASS_PHONE
@Test fun `a generic web text field is widened`()                // TYPE_TEXT_VARIATION_WEB_EDIT_TEXT: generic prose, so it IS widened
```

- [ ] **Step 2: Run the tests to verify they fail**

Run: `./gradlew testDebugUnitTest --tests "helium314.keyboard.autocaps.AutoCapsOverrideTest" --rerun-tasks`
Expected: FAIL — unresolved reference `AutoCapsOverride`.

- [ ] **Step 3: Implement `widen(inputType: Int, autoCap: Boolean, overrideEnabled: Boolean): Int` in `AutoCapsOverride.kt`**

Return `inputType` unchanged unless all hold, in which case return `inputType or TYPE_TEXT_FLAG_CAP_SENTENCES`:
`overrideEnabled` • `autoCap` • `(inputType and TYPE_MASK_CLASS) == TYPE_CLASS_TEXT` • `!isAnyPasswordInputType(inputType)` • `!isUriOrEmailType(inputType)` • `(inputType and (CAP_SENTENCES or CAP_WORDS or CAP_CHARACTERS)) == 0`.

Check the class before any flag, for the reason in Review Focus 3. Add a KDoc block stating that this exists because `CapsModeUtils.getCapsMode` returns early when the field requests no caps mode, and that a username field is indistinguishable from a search field.

- [ ] **Step 4: Run the tests to verify they pass**

Run: `./gradlew testDebugUnitTest --tests "helium314.keyboard.autocaps.AutoCapsOverrideTest" --rerun-tasks`
Expected: PASS, 15 tests.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/helium314/keyboard/autocaps/AutoCapsOverride.kt app/src/test/java/helium314/keyboard/autocaps/AutoCapsOverrideTest.kt
git commit -m "feat(autocaps): decide when a field's inputType should gain the sentences flag"
```

---

### Task 2: Wire it into the caps-mode path

**Files:**
- Modify: `app/src/main/java/helium314/keyboard/latin/settings/SettingsValues.java` (field near `mAutoCap`, line 57; assignment at line 195)
- Modify: `app/src/main/java/helium314/keyboard/latin/inputlogic/InputLogic.java:2176`

**Interfaces:**
- Consumes: `AutoCapsOverride.widen`, `.PREF_AUTO_CAP_OVERRIDE`, `.DEFAULT` from Task 1.
- Produces: `SettingsValues.mAutoCapOverride` (`public final boolean`).

- [ ] **Step 1: Add the cached flag to `SettingsValues`**

A `public final boolean mAutoCapOverride` declared beside `mAutoCap`, assigned on the line after it:
`mAutoCapOverride = prefs.getBoolean(AutoCapsOverride.PREF_AUTO_CAP_OVERRIDE, AutoCapsOverride.DEFAULT);`

Note it is **not** ANDed with `scriptSupportsUppercase` — `mAutoCap` already carries that, and `widen` requires `autoCap`.

- [ ] **Step 2: Widen the inputType at the call site**

In `getCurrentAutoCapsState`, replace the `inputType` argument to `mConnection.getCursorCapsMode(...)` with
`AutoCapsOverride.widen(inputType, settingsValues.mAutoCap, settingsValues.mAutoCapOverride)`.
Leave the surrounding `mSpaceState` comment and the early returns alone.

- [ ] **Step 3: Verify the existing caps and input-logic tests still pass**

Run: `./gradlew testDebugUnitTest --tests "helium314.keyboard.latin.InputLogicTest" --rerun-tasks`
Expected: PASS except `insertLetterIntoWordHangulFails`, which is one of the project's eight known failures. Any other failure means the widening reached a field it should not have.

- [ ] **Step 4: Commit**

```bash
git add app/src/main/java/helium314/keyboard/latin/settings/SettingsValues.java app/src/main/java/helium314/keyboard/latin/inputlogic/InputLogic.java
git commit -m "feat(autocaps): apply the override where the caps mode is read"
```

---

### Task 3: The setting and its strings

**Files:**
- Modify: `app/src/main/res/values/strings.xml` (beside `auto_cap_summary`, line 116)
- Modify: `app/src/main/res/values-cs/strings.xml` (beside line 27)
- Modify: `app/src/main/java/helium314/keyboard/settings/screens/TextCorrectionScreen.kt` (key in the `items` list after `Settings.PREF_AUTO_CAP`, line 72; `Setting` after the `PREF_AUTO_CAP` block, line 162)

**Interfaces:**
- Consumes: `AutoCapsOverride.PREF_AUTO_CAP_OVERRIDE`, `.DEFAULT`.

- [ ] **Step 1: Add the two strings**

`auto_cap_override` and `auto_cap_override_summary`. The summary must state the limitation the spec insists on surfacing: it also capitalises usernames and codes. English first; Czech translation in `values-cs` using that file's quoted-string convention (`"…"`). Only these two locale files — per `CLAUDE.md`, they are the only two this phone reads.

- [ ] **Step 2: Add the row, shown only when auto-capitalisation is on**

In `items`, after `Settings.PREF_AUTO_CAP`:
`if (prefs.getBoolean(Settings.PREF_AUTO_CAP, Defaults.PREF_AUTO_CAP)) AutoCapsOverride.PREF_AUTO_CAP_OVERRIDE else null`
— the same conditional-row pattern the file already uses for `autocorrectEnabled`. Then the `Setting(context, AutoCapsOverride.PREF_AUTO_CAP_OVERRIDE, R.string.auto_cap_override, R.string.auto_cap_override_summary) { SwitchPreference(it, AutoCapsOverride.DEFAULT) }` definition.

- [ ] **Step 3: Verify the settings screens still build and the key is unique**

Run: `./gradlew testDebugUnitTest --tests "helium314.keyboard.settings.*" --rerun-tasks`
Expected: PASS. A duplicate key would throw `IllegalArgumentException` from `SettingsContainer`.

- [ ] **Step 4: Commit**

```bash
git add app/src/main/res/values/strings.xml app/src/main/res/values-cs/strings.xml app/src/main/java/helium314/keyboard/settings/screens/TextCorrectionScreen.kt
git commit -m "feat(autocaps): add the override setting under text correction"
```

---

### Task 4: Full suite, then the device

**Files:** none — verification only.

- [ ] **Step 1: Run the whole unit suite against the known baseline**

Clear stale results first; the XML persists between runs and has produced a wrong conclusion here before.

```bash
rm -rf app/build/test-results/testDebugUnitTest
./gradlew testDebugUnitTest -PskipNetworkTests
```

Expected: **431 + 15 tests, 8 failures** — the project's known eight (`CharacterIteratorTest` ×2, `InputLogicTest.insertLetterIntoWordHangulFails`, `StringUtilsTest.detectEmojiAtStartFails`, `ParserTest` ×4). **Compare against 8, not zero.** Needs the Java 21 toolchain, already configured.

- [ ] **Step 2: Build and install the variant that actually gets used**

`./gradlew assembleOptimized`, then install. Installing deselects the keyboard as the input method, so re-select it afterwards.

- [ ] **Step 3: Walk the device checklist**

A green suite says nothing about whether this works in the framework — the expander shipped broken through three merged PRs for exactly this reason.

| Check | Expected |
|---|---|
| A search field — the system Settings search box, or Keep's search. **Not Chrome's omnibox**, which is `TYPE_TEXT_VARIATION_URI` and so is excluded *correctly*; testing there records a false failure and tempts a "fix" that breaks the URL anti-goal. Read the real type off logcat first — `InputAttributes` dumps the flag names in a debug build. | first letter capitalises |
| A field declaring `textNoSuggestions` (a licence-key or 2FA box) | no capital |
| SMS | still capitalises, exactly once, and `e.g.` does not start a new sentence |
| A password field | no capital |
| A URL field | no capital |
| Shift pressed on a widened capital | the capital can still be removed — the spec's anti-goal is a capital you cannot undo, and this changes the initial state only |
| The setting toggled off | search stops capitalising, SMS unaffected |
| Auto-capitalisation itself off | the override row disappears |

- [ ] **Step 4: Record the result and commit the checklist**

Write `docs/superpowers/notes/2026-12-08-autocaps-device-check.md` with what each row did, including anything that failed. Commit it.

- [ ] **Step 5: Open the PR**

Branch `feat/autocaps-override`, PR against `main`, body linking the spec and this plan.
