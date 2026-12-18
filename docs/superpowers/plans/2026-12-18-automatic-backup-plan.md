# Automatic backup to a folder — plan

Carries out `specs/2026-12-18-automatic-backup-design.md`. Contents decided by Olda on 2026-12-18:
**configuration only** — no learned words, no personal dictionary, no clipboard history.

Based on `fix/backup-zip-entry-names` (#33), which fixes the `File.separator` in the very patterns
this reuses.

## One finding that changes the design

The design said the trigger is "a change to any preference". **That is wrong, and would have been a
bug on the typing path.**

`Settings.java:232` keeps a list of preferences that do not count as settings changes:

```java
case PREF_LAST_SHOWN_EMOJI_CATEGORY_PAGE_ID, PREF_LAST_SHOWN_EMOJI_CATEGORY_ID, PREF_RECENT_EMOJIS,
     PREF_DONT_SHOW_MISSING_DICTIONARY_DIALOG, PREF_SELECTED_SUBTYPE -> false;
default -> !key.startsWith(PREF_SAVED_APP_SUBTYPE_PREFIX) && !key.startsWith("floating_pos");
```

`recent_emojis` is written **every time an emoji is tapped**. `selected_subtype` on every language
switch, `floating_pos` on every drag of the floating window. A listener that rescheduled on any key
would reschedule continuously while the keyboard is in use — and since each reschedule restarts the
minimum latency, the backup would be pushed off for as long as someone keeps typing. The feature
would look like it worked and would write least when there was most to write.

So: **one list, two jobs.** The keys that must not trigger a backup are the same keys that must not
be *in* one — they are records of use, which is exactly what Olda's decision excludes. A single
fork-owned `BackupKeys` answers "is this configuration?" for both the listener and the prefs dump.

`Settings.reloadOnChanged` is private, in an upstream file, and answers a different question
(whether to rebuild `SettingsValues`). It is not widened or called; the fork keeps its own list and
references the public `Settings.PREF_*` constants. Two lists that must agree is a cost, and the test
pins it: every key upstream excludes from reload is one this treats as not-configuration.

## Steps

1. **`backup/BackupContents.kt`** — the file walk, the pattern match and the zip writer, lifted out
   of `BackupRestorePreference`. Takes the pattern list as an argument, so the manual path passes
   the full list and the automatic path passes the configuration-only one. Test: the extracted
   writer produces the same entry names as the inline one did for the same tree.
2. **`backup/BackupKeys.kt`** — is this preference configuration? Test against the upstream list.
3. **`backup/AutoBackup.kt`** — the listener (schedule only, never write), the folder URI, the
   last-success time and last error. Test: a burst of changes schedules once; a non-configuration
   key schedules nothing.
4. **`backup/BackupJobService.kt`** — the `JobService`. Checks `isUserLocked` itself and reschedules
   rather than writing a half-empty archive. Writes through SAF, then prunes to five.
5. **Pruning** — delete only files this feature wrote, matched by name, keeping the five newest.
   Test: a sixth file the feature did not write survives.
6. **Settings** — folder picker (`ACTION_OPEN_DOCUMENT_TREE` + `takePersistableUriPermission`), the
   last-success time, the error, and a line saying what the backup contains.

## Checks

| | |
|---|---|
| unit suite | no worse than the branch start |
| `assembleOptimized` | builds |
| no new permission in the manifest | `git diff` on `AndroidManifest.xml` is one `<service>` |
| no new dependency | `git diff` on `app/build.gradle.kts` is empty |

## Upstream files

`AndroidManifest.xml` (one `<service>`), `BackupRestorePreference.kt` (calls the extracted writer).
No others.

## What only Olda can check

That the picker's folder survives a reboot, and that a backup appears after editing a snippet. A
persisted tree URI cannot be tested from here.
