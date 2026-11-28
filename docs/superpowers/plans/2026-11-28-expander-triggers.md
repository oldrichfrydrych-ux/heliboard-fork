# Expander Trigger Modes Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add immediate-expansion snippets, backspace-to-revert, and case following, to an expander that today only fires on a delimiter.

**Architecture:** Every decision stays in `helium314/keyboard/expander/` as pure functions of their arguments; `InputLogic` gains one private method and three call sites to perform what those functions decide. The expander never touches the word composer, the input connection's composing state, or the personal dictionary — it cannot, and the one place it must is exactly the method in `InputLogic`.

**Tech Stack:** Kotlin and Java, Android minSdk 21, kotlinx.serialization for the snippet store, Compose Material3 for the settings screen, Robolectric 4.16.1 + JUnit 4 for tests.

**Spec:** `docs/superpowers/specs/2026-11-28-expander-triggers-design.md`

## Global Constraints

- **No `INTERNET` permission, ever.** Every snippet stays on the device.
- Every new file starts with `// SPDX-License-Identifier: GPL-3.0-only`.
- minSdk 21. No API above 21 without a guard.
- **`ExpanderEngine` stays a pure function of its arguments.** No `Context`, no `RichInputConnection`, no `WordComposer`. This is what makes it testable, and it is the property the design is built on.
- **The expander never adds to or unlearns from the personal dictionary.** Upstream's own reset and revert paths do (`performAdditionToUserHistoryDictionary`, `unlearnWord`), so this is about which of them the hooks may use: `resetComposingState(false)` is safe, `resetEntireInputState` and `revertCommit` are not.
- **Nothing expands in a password field.** `InputTypeUtils.isPasswordInputType` and `isVisiblePasswordInputType` already exist.
- Decisions live in the expander package; `InputLogic` gets one private method and three call sites, and nothing else.
- Tests: `./gradlew testDebugUnitTest --tests "helium314.keyboard.expander.*"`. Keep expander runs separate from the theming packages — twelve Robolectric classes in one Gradle invocation hangs, which is pre-existing and recorded. The Java 21 toolchain is already configured in `~/.gradle/gradle.properties`. When piping gradle output, append `echo "GRADLE_EXIT=${PIPESTATUS[0]}"` — a pipe hides the exit code.
- Robolectric does not reset `SharedPreferences` between test methods. Every test class clears the keys it writes in `@BeforeTest`.

## Review Focus

Five things the design implies that no happy path exercises, most likely to bite first. Each has its test in the task that owns the code.

1. **A trigger made untypeable by a shorter immediate one, across modes.** `;date` on delimiter and `;d` immediate: `;d` must still wait, because the mode of the snippet blocking you is irrelevant to you. → Task 4.
2. **Auto-capitalisation capitalising an expansion nobody asked to capitalise.** `;adr` typed at the start of a sentence arrives as `;Adr`; without the shift state that silently yields a capitalised expansion, and for existing delimiter snippets that is a behaviour change. → Task 3.
3. **Revert on a `{cursor}` snippet.** The cursor deliberately lands *inside* the inserted text, so a check of only the text before the cursor can never match and backspace would fall through to deleting a character. → Task 6.
4. **A case collision already in the store.** `;adr` and `;Adr` both stored before uniqueness became case-insensitive: matching must be deterministic and neither may be silently dropped. → Task 2.
5. **An immediate trigger whose last character is a separator.** `;dk.` completes in the separator path, so it can never fire immediately and would silently never work. → Task 7.

---

### Task 1: Pin today's behaviour

No production change. `ExpanderEngine` is pure and has never been tested; Tasks 3 and 4 both rewrite its matching path, so this is the net that catches them.

**Files:**
- Test: `app/src/test/java/helium314/keyboard/expander/ExpanderEngineTest.kt`

**Interfaces:**
- Consumes: `ExpanderEngine.match(textBeforeSeparator: CharSequence, snippets: List<Snippet>, resolve: (String) -> String): Pair<Expansion, Int>?`, `Snippet(trigger, expansion)`, `Expansion(text, cursorOffsetFromEnd)` — all as they exist now.
- Produces: nothing. Later tasks change the code under these tests.

- [ ] **Step 1: Write the tests**

No Robolectric needed — the engine takes no `Context`.

```kotlin
class ExpanderEngineTest {
    private fun snip(trigger: String, expansion: String) = Snippet(trigger, expansion)
    private val verbatim: (String) -> String = { it }

    @Test fun aTriggerAtTheEndMatchesAndReportsItsLength()
    // match("hi btw", listOf(snip(":btw", "by the way")), verbatim) -- expect null: the trigger is ":btw"
    // match("hi :btw", ...) -- expect text "by the way" and replace length 4

    @Test fun theLongestTriggerWins()
    // ":d" -> "day", ":date" -> "2026"; match("x :date") expands to "2026"

    @Test fun aTriggerPrecededByALetterDoesNotMatch()
    // match("ab:btw") -- expect null; the character before the trigger must not be a letter or digit

    @Test fun aTriggerAtTheVeryStartMatches()
    // match(":btw") -- expect a match

    @Test fun noSnippetsOrEmptyTextMatchNothing()

    @Test fun theCursorMarkerIsStrippedAndReportedAsAnOffsetFromTheEnd()
    // expansion "Dear {cursor}," resolved by a resolve lambda that returns CURSOR_MARKER in place
    // of {cursor}; expect text "Dear ," and cursorOffsetFromEnd 1

    @Test fun anExpansionWithNoCursorMarkerReportsANullOffset()
}
```

Fill in each body from the comment above it; the assertions are what the comments state.

- [ ] **Step 2: Run them and confirm they pass against unchanged code**

Run: `./gradlew testDebugUnitTest --tests "helium314.keyboard.expander.ExpanderEngineTest" 2>&1 | tail -20; echo "GRADLE_EXIT=${PIPESTATUS[0]}"`
Expected: PASS, 7 tests. A failure here means the test is wrong, not the code — this task changes no behaviour.

- [ ] **Step 3: Commit**

```bash
git add app/src/test/java/helium314/keyboard/expander/ExpanderEngineTest.kt
git commit -m "test(expander): pin the delimiter matcher before changing it"
```

---

### Task 2: The trigger mode, and a store that can be read per keystroke

**Files:**
- Modify: `app/src/main/java/helium314/keyboard/expander/Snippet.kt`
- Modify: `app/src/main/java/helium314/keyboard/expander/SnippetStore.kt`
- Test: `app/src/test/java/helium314/keyboard/expander/SnippetStoreTest.kt`

**Interfaces:**
- Consumes: `SnippetStore.getAll/upsert/delete/isEnabled` as they exist.
- Produces:
  - `enum class TriggerMode { ON_DELIMITER, IMMEDIATE }`
  - `data class Snippet(val trigger: String, val expansion: String, val mode: TriggerMode = TriggerMode.ON_DELIMITER)`
  - `SnippetStore.getAll(context: Context): List<Snippet>` — unchanged signature, now served from a cached parse
  - `SnippetStore.immediateLastChars(context: Context): Set<Char>`
  - `SnippetStore.findCollisions(context: Context): List<String>` — lower-cased triggers held by more than one snippet, for Task 7's marker

- [ ] **Step 1: Write the failing tests**

```kotlin
@RunWith(RobolectricTestRunner::class)
class SnippetStoreTest {
    // @BeforeTest clears "text_expander_snippets_json" and "text_expander_enabled"

    /** Every snippet stored before this change has no mode field. */
    @Test fun aStoredSnippetWithNoModeReadsAsOnDelimiter()
    // write the raw JSON [{"trigger":";dk","expansion":"Děkuji"}] into the pref directly,
    // then assert getAll().single().mode == TriggerMode.ON_DELIMITER

    @Test fun theModeRoundTrips()
    // upsert a snippet with IMMEDIATE, assert getAll() gives it back

    /** The gate: an immediate trigger can only complete on its own last character. */
    @Test fun immediateLastCharsHoldsOnlyTheFinalCharacterOfImmediateTriggers()
    // ";dk" IMMEDIATE, ";dnes" IMMEDIATE, ";adr" ON_DELIMITER -> setOf('k', 's')

    @Test fun immediateLastCharsIsEmptyWithNoImmediateSnippets()

    /** Reading per keystroke must not re-parse. */
    @Test fun getAllDoesNotReParseWhenTheStoredStringIsUnchanged()
    // call getAll() twice, assert the two lists are the same instance

    @Test fun getAllReParsesWhenTheStoredStringChanges()
    // getAll(), upsert something, getAll() -- assert the second differs and reflects the write

    @Test fun aTriggerDifferingOnlyInCaseReplacesTheExistingOne()
    // upsert ";adr", then upsert ";Adr" -- assert one snippet remains, trigger ";Adr"

    // Review Focus 4
    @Test fun aCollisionAlreadyInTheStoreIsReportedAndNothingIsDropped()
    // write raw JSON holding both ";adr" and ";Adr", then:
    //   getAll() still has both
    //   findCollisions() == listOf(";adr")
}
```

- [ ] **Step 2: Run them to verify they fail**

Run: `./gradlew testDebugUnitTest --tests "helium314.keyboard.expander.SnippetStoreTest" 2>&1 | tail -20; echo "GRADLE_EXIT=${PIPESTATUS[0]}"`
Expected: compilation failure — `TriggerMode`, `immediateLastChars`, `findCollisions` unresolved.

- [ ] **Step 3: Add `TriggerMode` and the field to `Snippet.kt`**

Give `mode` the default; that is the whole migration. Update the KDoc, which currently says "one trigger mode (expand on delimiter), no per-snippet options".

- [ ] **Step 4: Add the cached snapshot to `SnippetStore.kt`**

A private holder of the last raw string and the list parsed from it, plus the derived `Set<Char>`. `getAll` reads the raw string (served from `SharedPreferences`' in-memory map), returns the cached list when the string is unchanged, and re-parses otherwise. No invalidation hooks and no listeners: keying on the string is correct for every writer, including a settings-backup restore.

- [ ] **Step 5: Make `upsert`'s uniqueness case-insensitive, and add `findCollisions`**

`upsert` currently does `list.removeAll { it.trigger == updated.trigger }`. Compare lower-cased instead. `findCollisions` reports what is already there rather than repairing it.

- [ ] **Step 6: Run them to verify they pass**

- [ ] **Step 7: Commit**

```bash
git add app/src/main/java/helium314/keyboard/expander/Snippet.kt \
        app/src/main/java/helium314/keyboard/expander/SnippetStore.kt \
        app/src/test/java/helium314/keyboard/expander/SnippetStoreTest.kt
git commit -m "feat(expander): a per-snippet trigger mode, and a store readable per keystroke"
```

---

### Task 3: Case-insensitive matching and the case rule

Before immediate mode, because it changes the *existing* path and Task 1's net is watching.

**Files:**
- Modify: `app/src/main/java/helium314/keyboard/expander/ExpanderEngine.kt`
- Test: `app/src/test/java/helium314/keyboard/expander/ExpanderEngineTest.kt`

**Interfaces:**
- Consumes: Task 2's `Snippet.mode`, `TriggerMode`.
- Produces:
  - `ExpanderEngine.match(textBeforeSeparator: CharSequence, snippets: List<Snippet>, shiftWasPressed: Boolean, resolve: (String) -> String): Pair<Expansion, Int>?` — the new parameter is third, before `resolve`
  - `ExpanderEngine.applyCase(typedTrigger: String, storedTrigger: String, expansion: String, shiftWasPressed: Boolean): String` — public so it can be tested directly and reused by Task 4

- [ ] **Step 1: Write the failing tests**

Update Task 1's existing calls to pass `shiftWasPressed = false`, then add:

```kotlin
@Test fun aTriggerTypedInADifferentCaseStillMatches()
// ";adr" stored; match("x ;ADR", shiftWasPressed = true) matches

@Test fun anExactlyMatchingTriggerExpandsVerbatim()
// stored ";adr", typed ";adr" -> "my address" unchanged

@Test fun anAllCapsTriggerUpperCasesTheExpansion()
// typed ";ADR" -> "MY ADDRESS"

@Test fun aSingleLetterCapitalIsNotTreatedAsAllCaps()
// stored ";a", typed ";A", shiftWasPressed = true -> "My address", not "MY ADDRESS"

@Test fun aLeadingCapitalCapitalisesTheExpansionWhenShiftWasPressed()
// stored ";adr", typed ";Adr", shiftWasPressed = true -> "My address"

// Review Focus 2
@Test fun aLeadingCapitalFromAutoCapsDoesNotCapitaliseTheExpansion()
// stored ";adr", typed ";Adr", shiftWasPressed = false -> "my address"

@Test fun aMixedCaseTriggerExpandsVerbatim()
// stored ";adr", typed ";aDr" -> "my address"

@Test fun onlyDelimiterSnippetsAreConsideredByMatch()
// a single IMMEDIATE snippet whose trigger is present -> match returns null
```

- [ ] **Step 2: Run them to verify they fail**

Expected: FAIL — the new parameter does not exist, and the case assertions do not hold.

- [ ] **Step 3: Implement the case rule and case-insensitive matching**

`match` filters to `TriggerMode.ON_DELIMITER`, compares triggers case-insensitively, and passes the typed and stored triggers through `applyCase`. The case table, from the design:

| typed trigger | expansion |
|---|---|
| equals the stored trigger | verbatim |
| all cased characters upper, and more than one cased character | upper-cased |
| first cased character upper, the rest equal to the stored trigger's, and `shiftWasPressed` | first character upper-cased |
| anything else | verbatim |

Apply it to the **resolved** expansion, so `{date}` output is cased too.

- [ ] **Step 4: Run the whole class to verify it passes**

Run: `./gradlew testDebugUnitTest --tests "helium314.keyboard.expander.ExpanderEngineTest" 2>&1 | tail -20; echo "GRADLE_EXIT=${PIPESTATUS[0]}"`
Expected: PASS, Task 1's tests included.

- [ ] **Step 5: Update the one existing caller**

`TextExpanderController.tryExpand` calls `match` with three arguments. Pass `shiftWasPressed = false` for now — the separator path gets the real value in Task 5, and a wrong value here would only mean a missed capital, not a wrong expansion.

- [ ] **Step 6: Build**

Run: `./gradlew assembleDebug 2>&1 | tail -20; echo "GRADLE_EXIT=${PIPESTATUS[0]}"`

- [ ] **Step 7: Commit**

```bash
git add app/src/main/java/helium314/keyboard/expander/ExpanderEngine.kt \
        app/src/main/java/helium314/keyboard/expander/TextExpanderController.kt \
        app/src/test/java/helium314/keyboard/expander/ExpanderEngineTest.kt
git commit -m "feat(expander): match triggers case-insensitively and carry the case over"
```

---

### Task 4: Immediate matching and the extension rule

Engine only. No wiring — Task 5 does that.

**Files:**
- Modify: `app/src/main/java/helium314/keyboard/expander/ExpanderEngine.kt`
- Test: `app/src/test/java/helium314/keyboard/expander/ExpanderEngineTest.kt`

**Interfaces:**
- Consumes: Task 3's `applyCase`, Task 2's `TriggerMode`.
- Produces:
  - `data class ImmediateExpansion(val text: String, val cursorOffsetFromEnd: Int?, val composingToReplace: Int, val committedToReplace: Int)`
  - `ExpanderEngine.immediateMatch(textBeforeCursor: CharSequence, composingLength: Int, snippets: List<Snippet>, shiftWasPressed: Boolean, resolve: (String) -> String): ImmediateExpansion?`
  - `enum class ImmediateRefusal { ENDS_WITH_SEPARATOR, EXTENDED_BY_ANOTHER }`
  - `ExpanderEngine.immediateRefusalFor(trigger: String, others: List<Snippet>): ImmediateRefusal?` — why a trigger could never fire immediately, or null. Task 7 renders it; it lives here so the rules are tested with the other matching rules rather than in untestable UI code.

The two lengths exist because `;dk` spans a committed `;` and a composing `dk`: `;` is punctuation, so it never joins the composing word, and the mechanics in Task 5 discard the two differently. `composingToReplace + committedToReplace` always equals the matched trigger's length.

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun anImmediateTriggerMatchesAsSoonAsItIsComplete()
// ";dk" IMMEDIATE -> "Děkuji"; immediateMatch(";dk", composingLength = 2, ...)
// expect text "Děkuji", committedToReplace 1, composingToReplace 2

@Test fun aDelimiterSnippetIsNeverMatchedImmediately()
// the same snippet as ON_DELIMITER -> null

@Test fun anIncompleteTriggerMatchesNothing()
// immediateMatch(";d", composingLength = 1, ...) with only ";dk" stored -> null

/** A trigger another extends does not fire -- and, since a trigger only matches when the text
 *  ends with it, it never will while the longer one exists. Hence the refusal below. */
@Test fun aTriggerThatAnotherExtendsDoesNotFire()
// ";d" IMMEDIATE and ";date" IMMEDIATE; immediateMatch(";d", 1, ...) -> null

@Test fun itFiresOnceTheLongerTriggerIsGone()
// ";d" IMMEDIATE alone; immediateMatch(";d", 1, ...) -> matches

// Review Focus 1
@Test fun aDelimiterSnippetAlsoBlocksAShorterImmediateOne()
// ";d" IMMEDIATE and ";date" ON_DELIMITER; immediateMatch(";d", 1, ...) -> null,
// because otherwise ";date" could never be typed

// Review Focus 5, and the extension rule's save-time half
@Test fun aTriggerEndingInASeparatorCannotBeImmediate()
// immediateRefusalFor(";dk.", emptyList()) == ImmediateRefusal.ENDS_WITH_SEPARATOR
// immediateRefusalFor("btw ", emptyList()) == ImmediateRefusal.ENDS_WITH_SEPARATOR

@Test fun aTriggerAnotherExtendsCannotBeImmediate()
// immediateRefusalFor(";d", listOf(snip(";date", "x"))) == ImmediateRefusal.EXTENDED_BY_ANOTHER
// the other snippet's own mode is irrelevant -- test it both ways

@Test fun anUnambiguousTriggerIsAccepted()
// immediateRefusalFor(";dk", listOf(snip(";adr", "x"))) == null
// and a trigger is not treated as extending itself

@Test fun theWordBoundaryRuleStillApplies()
// ";dk" IMMEDIATE; immediateMatch("ab;dk", composingLength = 2, ...) -> matches
// (";" is not a letter), but with stored trigger "dk" and text "abdk" -> null

@Test fun theCaseRuleAppliesToImmediateMatchesToo()
// ";dk" stored, typed ";DK" -> upper-cased expansion

@Test fun aTriggerEntirelyInsideTheComposingWordNeedsNoCommittedCharacters()
// stored trigger "btw" IMMEDIATE; immediateMatch("btw", composingLength = 3, ...)
// expect committedToReplace 0, composingToReplace 3

@Test fun theCursorMarkerWorksForImmediateMatchesToo()
```

- [ ] **Step 2: Run them to verify they fail**

- [ ] **Step 3: Implement `immediateMatch`, the extension rule and `immediateRefusalFor`**

The extension check is against **every** snippet in the list, not only the immediate ones, compared case-insensitively: a candidate is suppressed when any other trigger is strictly longer and has the candidate as a prefix. The word-boundary rule is the one `match` already uses. `immediateRefusalFor` reports the same extension condition plus a trailing separator, so the editor can refuse what the matcher would silently never fire.

- [ ] **Step 4: Run the whole class to verify it passes**

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/helium314/keyboard/expander/ExpanderEngine.kt \
        app/src/test/java/helium314/keyboard/expander/ExpanderEngineTest.kt
git commit -m "feat(expander): match immediate triggers, waiting on any that extend them"
```

---

### Task 5: Wire immediate mode into the input pipeline

The one task that touches upstream. Its deliverable is verified on the device, not in the suite.

**Files:**
- Modify: `app/src/main/java/helium314/keyboard/expander/TextExpanderController.kt`
- Modify: `app/src/main/java/helium314/keyboard/latin/inputlogic/InputLogic.java`

**Interfaces:**
- Consumes: Task 4's `immediateMatch` and `ImmediateExpansion`, Task 2's `immediateLastChars`.
- Produces:
  - `TextExpanderController.immediateExpansion(connection: RichInputConnection, composingWord: String, shiftWasPressed: Boolean, context: Context, inputType: Int): ImmediateExpansion?` — null when there is nothing to do, including in a password field
  - `TextExpanderController.onSeparatorCommitted(connection, context, shiftWasPressed, inputType)` — the existing entry point, gaining the two arguments

- [ ] **Step 1: Add the decision function to the controller**

`immediateExpansion` returns null unless, in this order: the feature is enabled; the field is not a password field (`InputTypeUtils.isPasswordInputType(inputType) || isVisiblePasswordInputType(inputType)`); `SnippetStore.immediateLastChars(context)` contains the last character of `composingWord`, or `composingWord` is empty and the gate cannot apply; and `immediateMatch` returns something. It reads the text with `connection.getTextBeforeCursor(MAX_LOOKBACK, 0)` — served from the connection's own cache, so no IPC — and passes `composingWord.length` as `composingLength`.

Wrap the whole body as `onSeparatorCommitted` already does: any exception is logged and swallowed, because this runs on every keystroke and must never break typing.

Also add the password-field guard to the existing `tryExpand`, and thread `shiftWasPressed` through to `match`.

- [ ] **Step 2: Add the private method and the character call site to `InputLogic`**

```java
private boolean tryImmediateExpansion(final InputTransaction inputTransaction) { … }
```

It must, in this order: ask the controller (passing `mWordComposer.getTypedWord()`, `inputTransaction.getShiftState()` and `getCurrentInputEditorInfo().inputType`); return false on null; **discard** the composing text rather than committing it; `resetComposingState(false)` — *not* `resetEntireInputState`, which learns, and not `commitTyped`, which commits the trigger; delete `committedToReplace` characters; commit the expansion; place the cursor from `cursorOffsetFromEnd`; return true.

Call it at the end of the `isComposingWord` branch of `handleNonSeparatorEvent`, after `setComposingTextInternal` (`InputLogic.java:1095`), so the composing text exists before it is replaced.

- [ ] **Step 3: Build**

Run: `./gradlew assembleDebug 2>&1 | tail -20; echo "GRADLE_EXIT=${PIPESTATUS[0]}"`

- [ ] **Step 4: Verify on the device**

Install, then with a snippet `;dk` → `Děkuji` set to Immediate:
- typing `;dk` expands with no delimiter
- the **next** keystroke after an expansion does not re-insert `;dk` — this is the corruption the design exists to avoid, so type `;dk` then a space and read the result
- typing `;dk` in a password field does nothing
- `;ADR` gives an upper-cased expansion; `;adr` at the start of a sentence, capitalised by auto-caps, does **not**
- Settings → the personal dictionary does not contain `;dk`, `dk` or the expansion (Global Constraints: dictionary-neutral)
- typing normally, fast, with several immediate snippets stored, feels no slower

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/helium314/keyboard/expander/TextExpanderController.kt \
        app/src/main/java/helium314/keyboard/latin/inputlogic/InputLogic.java
git commit -m "feat(expander): expand immediate triggers as they are typed"
```

---

### Task 6: Backspace restores the abbreviation

**Files:**
- Modify: `app/src/main/java/helium314/keyboard/expander/ExpanderEngine.kt` — `LastExpansion`, `Revert` and `revertFor` live here, with the other pure logic, so the controller can hold a record the engine can reason about
- Modify: `app/src/main/java/helium314/keyboard/expander/TextExpanderController.kt`
- Modify: `app/src/main/java/helium314/keyboard/latin/inputlogic/InputLogic.java`
- Test: `app/src/test/java/helium314/keyboard/expander/ExpansionRevertTest.kt`

**Interfaces:**
- Consumes: Task 5's controller.
- Produces:
  - `data class LastExpansion(val trigger: String, val inserted: String, val cursorWithin: Int)`
  - `ExpanderEngine.revertFor(record: LastExpansion?, textBeforeCursor: CharSequence, textAfterCursor: CharSequence): Revert?`
  - `data class Revert(val deleteBefore: Int, val deleteAfter: Int, val insert: String)`
  - `TextExpanderController.onBackspace(connection: RichInputConnection, context: Context): Boolean`

`revertFor` is pure, which is what makes the `{cursor}` case testable without an input connection.

- [ ] **Step 1: Write the failing tests**

```kotlin
class ExpansionRevertTest {
    @Test fun aFreshExpansionReverts()
    // record(";dk", "Děkuji", cursorWithin = 6), before = "Děkuji", after = ""
    // expect Revert(deleteBefore = 6, deleteAfter = 0, insert = ";dk")

    // Review Focus 3
    @Test fun anExpansionWithTheCursorInsideItReverts()
    // record(";zj", "Dear , regards", cursorWithin = 5), before = "Dear ", after = ", regards"
    // expect Revert(deleteBefore = 5, deleteAfter = 9, insert = ";zj")

    @Test fun noRecordMeansNoRevert()

    @Test fun textThatNoLongerMatchesTheRecordMeansNoRevert()
    // the user typed something after the expansion

    @Test fun theSeparatorAfterADelimiterExpansionIsLeftAlone()
    // record(";dk", "Děkuji", 6), before = "Děkuji ", after = ""
    // expect null: the text before the cursor is the expansion *plus* the separator, so the
    // record no longer describes what is immediately before the cursor
}
```

The last test pins the design's "reverting `;dk ` leaves `;dk `" — a delimiter expansion is reverted by the backspace that follows it only while the cursor is still against the expansion.

- [ ] **Step 2: Run them to verify they fail**

- [ ] **Step 3: Implement `LastExpansion`, `revertFor` and `onBackspace`**

The controller records the expansion in both paths (`tryExpand` and `immediateExpansion`), and clears the record whenever a character is committed or a match is attempted and fails. `onBackspace` reads text either side of the cursor, asks `revertFor`, performs it and returns whether it did.

- [ ] **Step 4: Call it from `handleBackspaceEvent`**

At the top of `handleBackspaceEvent` (`InputLogic.java:1255`), return early when the controller handled it. No `unlearnWord` — Global Constraints.

- [ ] **Step 5: Run the tests and build**

- [ ] **Step 6: Verify on the device**

Type `;dk` (immediate), then backspace once: `;dk` is back. Type `;dk ` (delimiter), backspace once: `;dk ` is back. Type `;dk`, then a letter, then backspace: the letter goes, not the expansion. A snippet with `{cursor}`: expand it, backspace once, the abbreviation is back.

- [ ] **Step 7: Commit**

```bash
git add app/src/main/java/helium314/keyboard/expander/ExpanderEngine.kt \
        app/src/main/java/helium314/keyboard/expander/TextExpanderController.kt \
        app/src/main/java/helium314/keyboard/latin/inputlogic/InputLogic.java \
        app/src/test/java/helium314/keyboard/expander/ExpansionRevertTest.kt
git commit -m "feat(expander): backspace right after an expansion restores the abbreviation"
```

---

### Task 7: The mode control, and saying what the rules are

**Files:**
- Modify: `app/src/main/java/helium314/keyboard/settings/screens/ExpanderScreen.kt`
- Modify: `app/src/main/res/values/strings.xml`
- Test: none. This project has no Compose UI test setup; what the control writes is pinned by Task 2's round-trip test.

**Interfaces:**
- Consumes: Task 2's `TriggerMode`, `Snippet.mode`, `SnippetStore.findCollisions`.
- Produces: nothing other tasks use.

- [ ] **Step 1: Add the strings**

`expander_mode` ("Expand"), `expander_mode_delimiter` ("After a space or punctuation"), `expander_mode_immediate` ("As soon as it is typed"), `expander_mode_immediate_note` ("Cannot be used if another trigger starts with this one — ;d is unavailable while ;date exists."), `expander_mode_immediate_separator_error` ("An immediate trigger cannot end in a space or punctuation."), `expander_mode_immediate_extended_error` ("Another trigger starts with this one, so it would never fire."), `expander_collision_warning` ("Two snippets differ only in case; one of them will never be used.").

- [ ] **Step 2: Add the mode control to `EditSnippetDialog`**

Two `FilterChip`s, as `ThemeEditorScreen`'s mode chips do, below the expansion field (`ExpanderScreen.kt:133`). `save()` passes the chosen mode into the `Snippet(...)` it already constructs.

- [ ] **Step 3: Refuse a trigger that could never fire immediately**

When `IMMEDIATE` is selected, call Task 4's `immediateRefusalFor(trigger.trim(), others)` — `others` being the stored snippets minus the one being edited — and on a non-null answer show the matching message and disable the dialog's confirm button:

| refusal | message |
|---|---|
| `ENDS_WITH_SEPARATOR` | `expander_mode_immediate_separator_error` |
| `EXTENDED_BY_ANOTHER` | `expander_mode_immediate_extended_error` |

No rule logic in the dialog: it renders the enum. Both cases are the design's "a trigger that can never be typed", caught at the moment the user creates it instead of never firing in silence.

- [ ] **Step 4: Refuse the other direction too**

A trigger that would *extend* an existing immediate one has to be refused as well, or the conflict arrives by the back door: set `;d` immediate today, add `;date` tomorrow, and `;d` quietly stops working. When the trigger being saved extends any stored `IMMEDIATE` trigger, show `expander_mode_immediate_extended_error` naming that snippet and disable confirm — whatever mode the new snippet itself is in.

- [ ] **Step 5: Show the extension note and any collision**

The note under the immediate chip when it is selected. On the list screen, `findCollisions` non-empty shows `expander_collision_warning` once.

- [ ] **Step 6: Build and verify on the device**

A snippet can be set to immediate and back; an immediate trigger ending in `.` cannot be saved and says why; two snippets differing only in case show the warning.

- [ ] **Step 7: Commit**

```bash
git add app/src/main/java/helium314/keyboard/settings/screens/ExpanderScreen.kt \
        app/src/main/res/values/strings.xml
git commit -m "feat(expander): choose a trigger mode per snippet"
```

---

## Device checklist

Gathered for one pass at the end. The three call sites, the password guard, dictionary neutrality and the feel of typing are all outside the suite.

- [ ] `;dk` immediate expands with no delimiter
- [ ] the keystroke after an expansion does not re-insert the trigger
- [ ] `;dk ` on delimiter still works exactly as before
- [ ] `;d` immediate with `;date` stored waits, and fires once a non-`a` follows
- [ ] `;ADR` upper-cases; `;Adr` typed with shift capitalises; `;adr` auto-capped at a sentence start does not
- [ ] backspace restores the abbreviation in all four cases from Task 6
- [ ] nothing expands in a password field
- [ ] the personal dictionary gains neither the trigger nor the expansion
- [ ] typing fast with several immediate snippets feels no slower
- [ ] an immediate trigger ending in punctuation cannot be saved
