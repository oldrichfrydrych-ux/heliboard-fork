# Local typing statistics (F2)

Design, 2026-12-18. Assignment item F2.

> Jen počty, nikdy text ani slova: počet tahů, tahy hned opravené backspacem, vrácené automatické
> opravy, rozbalené a vrácené snippety. Po dnech, 90 dní zpět, obrazovka v nastavení s možností
> smazat. Nepočítá se v polích pro heslo a v anonymním režimu. Není součástí zálohy Androidu.
> Účel: získat výchozí čísla před F3.

## The two findings that shape this

### 1. The counting hooks already exist, and have never done anything

`latin/utils/StatsUtils.java` is an AOSP stub: twenty-odd static methods with empty bodies, marked
`@SuppressWarnings("unused")`. It is the seam where Google's own build attached telemetry, and
HeliBoard inherited it with the bodies removed and **the call sites intact**. There are 28 of them,
already placed where the events happen:

| needed | existing call site | gives |
|---|---|---|
| a swipe was committed | `InputLogic.java:2468, 2522` `onWordCommitUserTyped(word, isBatchMode)` | `isBatchMode == true` is a gesture |
| an autocorrection was reverted | `InputLogic.java:1467` `onRevertAutoCorrect()` | exactly this event, nothing else |
| a suggestion was rejected by backspace | `InputLogic.java:1442` `onBackspaceWordDelete(len)` | the backspace-rejects-a-word path |
| when to stop counting | `LatinIME.java:845` `onStartInputView(editorInfo.inputType, …)` | the field's input type |
| when to write to disk | `LatinIME.java:727` `onFinishInputView()` | the keyboard is going away |
| whether incognito is on | `Settings.java:282` `onLoadSettings(SettingsValues)` | `mIncognitoModeEnabled` |

So three of the five counters, the password gate, the incognito gate and the flush point are all
already fed. **No new call site is needed in `InputLogic.java` or `LatinIME.java`** — the busiest
upstream files in this fork, and the two the merge dry-run (#41) ranked as the worst to touch, at 14
and 13 hunks. Filling in a stub that upstream deliberately left empty is the smallest hook this
feature could possibly have.

The two snippet counters have no upstream hook, and need none: the expander is entirely fork-owned
(`expander/TextExpanderController.kt`, which already keeps a one-slot record of the last expansion
precisely so backspace can undo it).

### 2. The backup rules force the store to be a file, and then give the requirement for free

PR #23 made Android's backup an **allow-list**, in both `backup_rules.xml` and
`data_extraction_rules.xml`, and it names exactly one thing:

```xml
<include domain="device_sharedpref" path="." />
```

`path="."` is the whole preferences directory. So:

- statistics kept in **any** `SharedPreferences` file would be in Android's cloud backup and in a
  device transfer, which F2 forbids;
- statistics kept in a **file** under device-protected `filesDir` are excluded by both, with no
  change to either rules file.

That decides the storage: a file, not preferences. It is the opposite of the choice F1 made a few
hours ago, and for a reason that only shows up when you read #23.

**This design therefore depends on #23.** The implementation branch will be based on
`fix/backup-excludes-personal-data`, not on main, because on main there are no rules at all —
`allowBackup="true"` with neither `fullBackupContent` nor `dataExtractionRules`, which means
*everything* is backed up and the requirement cannot be met or tested. A test asserting the stats
path is not included can only exist on a branch where the rules exist.

## Never text, from a hook that hands over text

`onWordCommitUserTyped(final String commitWord, …)` passes the committed word. `onAutoCorrection`
passes the typed word, the corrected word and the previous-words context. The fork's
implementation takes these parameters and **ignores every one of them**, incrementing a counter from
the boolean alone.

This is worth stating because it is the one place the feature could go wrong silently. The store
holds five integers per day and a date — no strings at all — and a test asserts that the serialised
form contains no field capable of holding text.

## The five counters

| counter | where it comes from |
|---|---|
| `swipes` | `onWordCommitUserTyped`/`onWordCommitAutoCorrect` with `isBatchMode == true` |
| `swipesUndone` | an `onBackspaceWordDelete` arriving while the last commit was a batch word and nothing has been typed since |
| `autocorrectsReverted` | `onRevertAutoCorrect()` |
| `snippetsExpanded` | `TextExpanderController`, where an expansion is recorded |
| `snippetsReverted` | `TextExpanderController`, where the record is undone |

`swipesUndone` needs one slot of state — "the last commit was a gesture, nothing since" — which is
the same shape as the expander's existing one-slot record, and lives in the fork's class rather than
in `InputLogic`.

## Nothing touches the disk while typing

Every hook does an `++` on an in-memory counter for today and returns. That is the whole cost on
the typing path.

The write happens on `onFinishInputView()`, which fires when the keyboard goes away — off the
critical path, already a point where the app does housekeeping, and frequent enough that a crash
loses at most one session's counts. The counters are also written when the day rolls over and when
the stats screen is opened.

No `JobScheduler` here, unlike F1: there is nothing to delay, nothing to retry, and a lost count is
not a lost backup.

## Storage

One JSON file in device-protected `filesDir`, a list of `{day, swipes, swipesUndone,
autocorrectsReverted, snippetsExpanded, snippetsReverted}`, one entry per day that had any activity.
Ninety entries at most, a few kilobytes; days older than 90 are dropped at every write, so pruning
needs no separate pass and the 90-day limit cannot silently stop applying.

`kotlinx-serialization` is already a dependency (`app/build.gradle.kts:245`), so **no new library**.

## The gates

Counting stops when either holds:

- **password field** — from `onStartInputView(inputType, …)` via `InputTypeUtils.isPasswordInputType`,
  the same test `InputAttributes` already uses;
- **incognito** — `SettingsValues.mIncognitoModeEnabled`, which already ORs in the field's own
  `mNoLearning` flag, so a field that asks not to be learned from is covered without extra work.

Both are a single boolean read at the start of an input session, not a check per keystroke.

## The screen

A fork-owned Compose screen, reached from Advanced, keyed on its own preference so no
`SettingsWithoutKey` entry is needed — the same trick F1 used. It shows the last seven days as rows
and 30- and 90-day totals, and has one destructive action, "Delete all statistics", behind a
confirmation. Deleting removes the file.

## What this is for

F3 (previous-word context for the swipe decoder) has an open question the assignment hands to the
design: the recorded gestures are isolated words, so the existing test set cannot measure a gain
from context. `swipesUndone / swipes` is the measurement — the rate at which Olda rejects what the
decoder produced, on his own phone, on his own words, before and after. That is the only reason F2
is ordered before F3.

## Upstream files this will touch

| file | change |
|---|---|
| `latin/utils/StatsUtils.java` | six empty bodies get one delegating line each |
| `settings/screens/AdvancedScreen.kt` | one `Setting` and an import |
| `values/strings.xml` | the screen's strings |

`InputLogic.java`, `LatinIME.java`, `Settings.java` and `AndroidManifest.xml`: **untouched**. No new
permission, no new library.

## One decision for Olda

The assignment lists five counters, and `swipesUndone` is one of them — but an absolute count of
corrections cannot answer "did F3 help". Fifty corrections is good news in a month of heavy swiping
and bad news in a week of light swiping. The rate needs a denominator, and `swipes` is the wrong
one: it counts only gestures, so it cannot say whether Olda swiped more or typed more.

**Should the store also count committed words that were *not* gestures?** It is a sixth counter the
assignment does not list, it is still only a count and still no text, and without it the F3
comparison rests on a number whose baseline moves with how much swiping Olda happened to do that
week.

Recommendation: yes — one more integer, `wordsTyped`, from the same
`onWordCommitUserTyped(…, isBatchMode == false)` call site that is already there.

## Checks this will have to pass

- the unit suite no worse than the branch start
- a test that the serialised form holds no text
- a test that days older than 90 are dropped
- a test that the stats file's path is not included by either backup rules file
- a test that nothing is counted while the password or incognito gate is set
- `assembleOptimized` builds; `app/build.gradle.kts` and `AndroidManifest.xml` diffs empty
