# Automatic backup to a folder — design

Assignment item F1, the first of phase 7. **Olda picks a folder once; after every change to
snippets, themes or settings the app writes a backup there after a delay and keeps the last five.**
Settings shows when the last one succeeded, and says so when the folder is gone.

Format: the manual backup's, from `settings/preferences/BackupRestorePreference.kt`, so the existing
restore reads it.

Nothing is built until this is approved. The assignment lists two open questions and says to resolve
them here rather than guess; both are answered below, from the code.

## Open question 1: which process writes

**Answered: the listener runs in the keyboard's process and never writes. A `JobScheduler` job
writes.**

Three facts decide it.

**All three things to back up live in one `SharedPreferences`.** Snippets are
`text_expander_snippets_json` (`expander/SnippetStore.kt:21`), themes are `KEY_PREFIX + name`
(`theming/ThemeStore.kt`), settings are the rest. `SnippetStore`'s own KDoc says it keeps everything
"in HeliBoard's own device-protected SharedPreferences (via `prefs`)". So **one**
`OnSharedPreferenceChangeListener` catches all three. No per-feature plumbing, no callback for
snippets and another for themes.

**Settings and the keyboard share a process.** So that listener fires in the process that is
drawing the keyboard, and it fires *while typing* — changing a setting mid-session is ordinary
(one-handed mode, a theme switch). The assignment's rule that the write must not run on the typing
path therefore cannot be met by a listener that writes. **The listener may only schedule.**

**Nothing here may be a new dependency.** There is no WorkManager and no `lifecycle-service` in
`app/build.gradle.kts`, and the work rules forbid adding one without asking. That leaves the
framework: `JobScheduler`, available since API 21 with `setMinimumLatency` since 24, and `minSdk` is
**24**.

So:

```
pref changes ──▶ listener (keyboard process, microseconds: cancel + schedule)
                     │
                     └─▶ JobScheduler, setMinimumLatency(~30 s)
                              │
                              └─▶ BackupJobService.onStartJob → own thread → zip → prune to five
```

Why `JobScheduler` and not the two alternatives already in this repository:

- **Not a coroutine with `delay`.** The IME process is killed often and without warning; a pending
  backup would simply not happen, which is the one failure this feature exists to prevent.
- **Not a foreground service**, the `SwipeIndexBuildService` pattern. That service is justified by a
  275-second walk. A backup is a zip of a few hundred kilobytes; putting a notification on screen
  for it would be obnoxious, and the platform's foreground-start deadline is a problem to solve
  rather than a benefit.

**Not `setPersisted(true)`**: persisted jobs require `RECEIVE_BOOT_COMPLETED`, and this app adds no
permission. A backup lost to a reboot is written at the next change instead.

**Re-scheduling replaces, never queues.** Ten snippet edits in a minute leave one pending job, which
is what "s odstupem" buys: one backup per burst, not ten.

## Open question 2: does it include learned words

**This one is Olda's, not mine, and here is why it is not obvious.**

The manual backup includes them today — `BackupRestorePreference.kt:345–346` matches
`dicts/*/*user.dict` (the personal dictionary) and `UserHistoryDictionary.*` (learned words), and
`:350` matches `clipboard/*`. Using "the manual backup's format" as written therefore includes all
three.

But **PR #23 says the opposite**, in its own words, about Android's auto-backup:

> "The two things that must never leave the phone — the clipboard history database and the learned
> dictionaries"

Those are not in conflict as flatly as they look. #23 is about a destination the user never sees and
cannot inspect: Google's servers, chosen by nobody, enabled by default. F1's destination is a folder
Olda picks himself, knowingly, once. "Must never leave the phone" was a rule about *leaving the
phone*, and a folder on the phone does not.

The catch: **SAF cannot tell us where the folder is.** A tree URI from Drive, OneDrive or a
sync-folder provider looks exactly like one from internal storage. If the design claims "local
folder, therefore safe", it is claiming something it cannot check.

**Decided by Olda on 2026-12-18: follow #23 to the letter. The learned words, the personal
dictionary and the clipboard history all stay out.**

So the automatic backup carries snippets, themes, settings, custom layouts, blacklists, the custom
fonts and the background image — everything that is configuration — and nothing that is a record of
what was typed or pasted. The settings screen says so, in those terms.

That makes the SAF question moot, which is the quiet merit of the stricter answer: the design no
longer has to claim anything about where the folder is, because nothing in the file would matter if
the folder turned out to be a cloud one.

The cost is real and worth stating plainly: **a restored phone comes back with its settings and
snippets but relearns every word.** Olda keeps the manual backup for the full picture, and that one
still includes the dictionaries.

My recommendation had been the looser one — keep the learned words, drop only the clipboard — on the
grounds that #23 was about a destination nobody chose. Overruled, and the stricter rule is easier to
reason about: one sentence, no exceptions, no claim the code cannot check.

For the record, the recommendation that was not taken:

- Learned words are the single hardest thing to recreate — months of typing — and surviving a lost
  phone is the entire point of F1. Excluding them makes the feature mostly ceremonial.
- The clipboard database is where passwords land when people paste them, and **nothing about F1
  needs it.** #23 named it first for a reason, and dropping it costs the feature nothing.
- The folder is chosen deliberately, by one person, for this purpose. That is a different act from
  a default-on cloud backup.

This is kept so that whoever reads this later sees the alternative was considered rather than
missed.

The settings screen names what is included, either way. A backup whose contents the user has to
infer is worse than none.

## Before the first unlock

Skipped, as the assignment says — but the reason is stronger than "it would fail".

`isUserLocked(context)` already exists in `compat/IsLockedCompat.kt`, so there is nothing to write
for the check itself.

The trap: the preferences are **device-protected** and readable before first unlock, while the files
half — dictionaries, custom fonts, the background image, all under `filesDir` — is
credential-protected and is not. So a backup written then would not fail. **It would succeed and be
silently half-empty**, and then push a complete one out of the five. That is the failure mode worth
designing against, and it is why the job checks the lock state itself rather than trusting the
scheduler.

## What has to be built

| | |
|---|---|
| `backup/BackupContents.kt` | the file list and the zip writer, lifted out of `BackupRestorePreference` |
| `backup/AutoBackup.kt` | the listener, the scheduling, the five-file pruning |
| `backup/BackupJobService.kt` | the `JobService` |
| `settings/screens/…` | folder picker, last-success time, error |
| `AndroidManifest.xml` | the `<service>` entry — **upstream file**, one element |
| `BackupRestorePreference.kt` | calls the extracted writer — **upstream file** |

**The only structural work is the extraction.** The zip writer currently lives inside a Compose
preference, so F1 cannot reuse it without lifting it out, and the assignment requires the identical
format. The extraction is a move, not a rewrite, and the manual path keeps using it — which is also
what keeps the two formats from drifting apart later.

**This lands on top of #33.** That PR fixes `File.separator` in exactly these patterns; on `main`
they still build `UserHistoryDictionary.*\UserHistoryDictionary…`, which throws
`PatternSyntaxException`. F1 would inherit the bug. Either #33 merges first or F1 is based on it.

## Keeping five

Names carry a sortable timestamp, so pruning is: list the tree's children, drop ours that are not
the five newest. Only files this feature wrote — matched by name — are ever deleted. **Nothing else
in that folder is touched**, because the folder is the user's and may hold anything.

## What done looks like

- A change to a snippet, a theme or a setting leaves exactly one backup in the folder, not one per
  keystroke of editing.
- The fifth-oldest is deleted; a sixth file that this feature did not write is not.
- Settings shows a last-success time that moves, and an error when the folder is revoked.
- The existing restore reads one of these files.
- No new permission, no new library.
- Tested: the pruning, the burst collapsing to one, the lock-state skip, and that the extracted
  writer produces what the old inline one did.

## What only Olda can check

That the picker remembers the folder across a reboot, and that a backup appears there after editing
a snippet. A tree URI's persistence cannot be tested from here.

## Answered

1. **Learned words, personal dictionary, clipboard history: all out**, per #23. Olda, 2026-12-18.
2. **Based on #33**, not waiting for it to merge — waiting means building nothing, and the patterns
   are the one thing F1 cannot work around.
