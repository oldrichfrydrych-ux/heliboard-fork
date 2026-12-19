# Per-app suggestion override

Suggestions do not appear in some apps — IDOS was the one that prompted this. Confirmed cause: the
field sets `TYPE_TEXT_FLAG_NO_SUGGESTIONS`, `InputAttributes.java:96` reads it, and the strip stays
empty. Verified on the phone: turning upstream's global **Always show suggestions** on brings them
back, so the flag is the whole story.

This is upstream behaviour, not a fork regression — `git diff 10638635..HEAD` is empty for
`InputAttributes.java`, `AppWorkarounds.kt` and the suggestion gating in `SettingsValues.java`.

## 1. Why the global switch is not the answer

`PREF_ALWAYS_SHOW_SUGGESTIONS` is one bit for every app at once. Its own summary says
*"may cause issues"*, and the reason is in the tree: `RichInputConnection.java:744` only bothers to
verify that composing text was set at all **when the field declines suggestions**, because such
fields rewrite it underneath the keyboard. Leaving the global switch on buys IDOS at the price of
every licence-key box, voucher field and web form on the phone.

The wanted shape is therefore: global switch back **off**, exception list naming the apps.

## 2. Where the decision goes

Not in `AppWorkarounds.adjustInputType()`, the obvious-looking place. Clearing the flag there would
rewrite `InputAttributes.mInputType`, which other features read for other reasons, and the
constructor has no `SharedPreferences` to read a list from.

Instead the existing override path takes it. `SettingsValues.java:275-278` already computes
`mOverrideShowingSuggestions`, already gates it behind `mMayOverrideShowingSuggestions` (which is
false for password fields — exactly the safety wanted), and already has both the prefs and
`inputAttributes.mTargetApplicationPackageName` in hand. The change is one replaced expression:

```java
mOverrideShowingSuggestions = mInputAttributes.mMayOverrideShowingSuggestions
        && (SuggestionOverride.forcedForApp(prefs, mInputAttributes.mTargetApplicationPackageName)
            || (prefs.getBoolean(PREF_ALWAYS_SHOW_SUGGESTIONS, ...) && <web-text clause unchanged>));
```

A listed app bypasses the web-edit-text exception too. That exception exists because the global
switch is indiscriminate; an app the user named by hand is not.

Consequences of routing it this way rather than through the input type:

- `mShouldShowSuggestions` stays false, so `RichInputConnection.java:744` keeps its sanity check on
  exactly the fields that need it. That is the point of going through the override flag.
- **it is not only the suggestion strip.** `mOverrideShowingSuggestions` feeds
  `needsToLookupSuggestions()`, and that same predicate gates three other things in `InputLogic`:
  addition to the user-history dictionary (`:1831`), URL detection (`:1046`) and inline emoji search
  (`:2939`). So listing an app opts that app's `NO_SUGGESTIONS` fields into **dictionary learning**
  as well — words typed there will be learned and can later be suggested anywhere. For IDOS that is
  arguably wanted (station names become suggestible), but it is the same for every other
  `NO_SUGGESTIONS` field in a listed app, so do not list an app whose fields take one-off secrets.
  The global switch has had this property all along; naming apps by hand narrows it rather than
  widening it.
- auto-capitalisation is unaffected. `AutoCapsOverride.widen` deliberately skips fields carrying
  `NO_SUGGESTIONS`, and it reads `ei.inputType` raw (`InputLogic.java:2186`), so station names stay
  uncapitalised. If that turns out to be wanted in IDOS it is a separate decision, not a side effect.
- upstream files take **three hunks** in `SettingsValues.java` (import, the override expression, the
  `rememberApp` call) plus **three** in `TextCorrectionScreen.kt` (two imports and a one-line
  `Setting` entry whose body lives in `suggestionoverride`/`dialogs`, not in the screen). Comparable
  to what `AutoCapsOverride` already costs there, but not the single hunk this document first
  claimed.

## 3. The new module

`app/src/main/java/helium314/keyboard/suggestionoverride/SuggestionOverride.kt`, a sibling of
`autocaps/AutoCapsOverride.kt` and modelled on it: the whole decision in one object, pure enough to
test on the JVM.

The package is `suggestionoverride` and not `suggestions` because `helium314.keyboard.latin.suggestions`
is the strip, and two packages a reader has to tell apart by their prefix is one too many.

```kotlin
object SuggestionOverride {
    const val PREF_FORCED_APPS = "suggestion_override_apps"  // package names, comma-joined

    /** The decision. Pure, so the JVM test needs no Android. */
    fun isForced(forcedApps: Collection<String>, packageName: String?): Boolean

    @JvmStatic fun forcedForApp(prefs: SharedPreferences, packageName: String?): Boolean
    fun forcedApps(prefs: SharedPreferences): Collection<String>
    fun setForcedApps(context: Context, apps: Collection<String>)

    /** The app last typed in, for the picker to offer. Not persisted; see below. */
    @JvmStatic fun rememberApp(packageName: String?)
    val lastApp: String?
}
```

`isForced` is `packageName != null && packageName in forcedApps`. Null is the no-editor-info case
and must not match, not even against an empty list. It takes plain data rather than
`SharedPreferences` for the same reason `AutoCapsOverride.widen` takes plain ints: the decision is
then a JVM test with no Android framework in it, and `forcedForApp` is the thin reader around it.

The list is stored as **one comma-joined string**, not a `Set<String>` pref. That is this repo's
convention for exactly this (`GestureDataGatheringSettings.setAppExclusions`, which the app picker
below already uses), and it sidesteps `getStringSet`'s habit of handing back a mutable set that must
not be mutated.

`rememberApp` keeps the package in a `@Volatile` field, **not** in a preference. Writing one would
be wrong twice over: `Settings.reloadOnChanged()` returns true for any key not on its short list, so
every focus change would reload all settings; and the write would happen inside the `SettingsValues`
constructor, which that reload path itself calls while holding `mSettingsValuesLock`. A field costs
nothing and needs no upstream hunk. The manifest declares no `android:process`, so the settings UI
and the IME share one process and the field is visible to both; if the process has been restarted
the picker simply has no last app to offer, which is the right failure.

**My call, not asked for:** the last-app memory at all. It is a handful of lines and it removes the
only real guesswork from the feature. Drop it if the picker's search turns out to be enough.

## 4. The settings UI

One entry in **Text correction → Suggestions**, directly under *Always show suggestions*, reading
*"Force suggestions in these apps"* with the chosen app count as its summary. It opens an app picker.

The picker is not written from scratch: `AppsUtils.getPackagesWithNameAndIcon()` already returns
label, package and icon for every launcher app, and `BackgroundGatheringSettings.kt:223-290` already
builds a searchable, icon-bearing, multi-select dialog on top of it for the gesture-data exclusions.
That dialog is inline in a gesture-data screen rather than reusable, so this feature gets its own
copy in `settings/dialogs/`, fork-new, rather than refactoring an upstream screen to share it.
Selected apps sort first, then the remembered last app, then the rest by label.

No new permission: the `<queries>` block in the manifest already covers launcher activities.

## 5. Strings

`prefs_suggestion_override_apps` and its summary. Per CLAUDE.md, a new English string also goes into
`values-en-rGB`, `-rAU`, `-rCA` and `-rIN`, because the phone's locale list resolves `en_CZ` to
`values-en-rGB`; and into `values-cs`. The other 55 locale files are left alone.

## 6. What gets built

1. `SuggestionOverride.kt` + `SuggestionOverrideTest.kt` (JVM, red first).
2. The one-expression change in `SettingsValues.java`, plus `rememberApp`.
3. `settings/dialogs/ForcedSuggestionAppsDialog.kt`.
4. Two entries in `TextCorrectionScreen.kt` (the item list and `createCorrectionSettings`).
5. Strings in the six locale files above.

## 7. Tests, red first

Pure JVM, as `AutoCapsOverrideTest` is:

- a package in the set is forced; one not in it is not
- `null` package is not forced, with an empty set and with a non-empty one
- an empty set forces nothing
- `rememberApp` writes once and does not rewrite the same package
- a password field is still never overridden — asserted against `SettingsValues`' own gate, i.e.
  `mMayOverrideShowingSuggestions`, so the guarantee is tested where it lives

## 8. On the phone

`./gradlew assembleOptimized`, install over the existing build, then with **Always show suggestions
switched back off**: suggestions appear in IDOS and nowhere they did not before. Also type a few
stations and check the text is not mangled — that is the failure mode the global switch warns about,
and the one thing this design does not change.

Then check the second consequence in section 2 on the phone: type a nonsense word in a listed app's
`NO_SUGGESTIONS` field, go to an ordinary text field in another app and start typing it. If it is
offered, the user-history dictionary learned it — expected, and worth seeing once so the behaviour is
not a surprise later.

**Result, 2026-12-19.** Olda confirmed it works on the phone: with the global switch off and IDOS on
the list, suggestions appear there. That is the finding this document was written for, and it holds.

He did not say which of the other checks above he ran, so treat them as unconfirmed rather than
passed: that the text is not mangled, that password fields still show nothing, that an unlisted app
which declined suggestions still declines them, and that dictionary learning now reaches listed apps.
The first three are the ones worth knowing about; none of them has been observed to fail, and none
has been observed to hold.

## 9. Goals, non-goals

- **Goal:** suggestions in named apps, global switch off.
- **Non-goal:** forcing suggestions *off* per app. The inverse is a real want and this list is
  deliberately one-directional; revisit when something asks for it.
- **Non-goal:** touching password fields. `mMayOverrideShowingSuggestions` stays the gate.
- **Anti-goal:** a second code path for showing suggestions. If this stops reusing upstream's
  `mOverrideShowingSuggestions`, it has gone wrong.
