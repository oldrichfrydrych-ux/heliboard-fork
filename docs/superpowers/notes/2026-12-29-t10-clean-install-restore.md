# T10 on a clean install, 2026-12-29

The phase's fourth task asks for a restore tried on a clean install, "not only on the phone that
made it". No unit test stands in for that: the personal dictionary lives in Android's
`UserDictionary` provider, and a clean install is the one state the phone in daily use is never in.
This is what was run, and what it is not.

## What ran

`app/src/androidTest/java/helium314/keyboard/backup/EncryptedBackupOnDeviceTest.kt`, three tests, on
a fresh `aosp_atd` emulator in the container (the one
`2026-12-29-device-suite-on-an-emulator.md` describes), through `tools/run-device-tests.sh
--no-build --keep` as CLAUDE.md requires.

| | |
|---|---|
| `thePersonalDictionaryRoundTripsThroughTheProvider` | the words go in, come back, and a second restore of the same backup adds none of them again |
| `aWrongPasswordChangesNothingOnTheDevice` | no word is added, and the cache copy is gone |
| `aRestoreOntoACleanInstallPutsEverythingBack` | the history file and both personal words, onto an install that had learned nothing |

**Whole suite: `Tests run: 14, Failures: 4`.** The four are the fixture-dependent ones this
emulator has always failed -- `ExportUserHistoryTest`, `SourcedIndexOnDeviceTest`,
`SwipeIndexOnDeviceTest` and `SwipeDecodeOnDeviceTest`, all for want of a Czech dictionary or the
swipe fixtures, exactly as #80 records. None of the three above is among them, and the only
assumption violation in the run is `InstallCzechDictTest`'s usual one.

Afterwards the emulator's personal dictionary was queried over adb and held **nothing**: the test's
own rows were cleaned up, which matters because this suite also runs on Olda's phone.

## What it is not

**The screen was not walked.** Nothing here taps the switch, types a password into the dialog, or
goes through the file picker. The test calls `LearnedWordsWriter.write` and
`LearnedWordsRestore.restore` directly. Everything between the row and those two functions --
`EncryptedBackupPreference` -- has been compiled and linted and never run. That is the list for Olda:

1. Advanced settings, the new row, turn it on. Read the line about the password.
2. Write a backup. Type a password twice; try getting the second one wrong on purpose once.
3. Copy the file off the phone.
4. Restore it. Then restore it again with the wrong password, and check your words are still there.

## The guard that keeps this off the phone's own data

`aRestoreOntoACleanInstallPutsEverythingBack` runs **on an emulator and nowhere else**
(`Build.HARDWARE` of `ranchu` or `goldfish`, or an emulator fingerprint). It first skipped itself
only when `filesDir` held no `UserHistoryDictionary*`, which a review on 2026-12-29 showed is not
enough: a phone that has learned nothing yet still holds the hand-added Czech dictionary, custom
fonts and layouts, and `restoreBackup` sets the whole of `filesDir` -- and the device-protected one
beside it -- aside. `tools/run-device-tests.sh` with no filter runs every `androidTest` class on the
phone, so any class here is by default a thing that executes against the daily driver's real data.
This project has lost its app data to tooling twice; the phone is simply out of scope for a test
that moves that directory. On it the test reports as skipped, which is correct rather than a gap.

## Run again after the review fixes

Re-run on the same emulator once the review findings were fixed (the password asked after the file
picker, the personal entry parsed before anything is replaced, `afterRestore` called, the iteration
count clamped, the device-protected directory backed up): **`Tests run: 14, Failures: 4`**, the same
four, all three of these passing, the only assumption violation still `InstallCzechDictTest`'s, and
the emulator's personal dictionary empty afterwards.

## The screen, walked afterwards

Walking it on an API 37 emulator the same day showed that the section above was right to doubt it:
**no backup could be written at all.** The dialog calls `onDismissRequest` after `onConfirmed`, which
reset the step, so the second password was never asked for and an empty file was left behind. The row
was also missing from the Advanced screen and could only be found by search, the password was
readable while it was typed, and "Working…" stayed on the screen after a restore.

All of that is fixed, and `EncryptedBackupScreenTest` now goes through the screen itself. On the
emulator, with the `optimized` build: cancelling and two different passwords leave no file; a backup
is written; on another, clean install a wrong password changes nothing, and the right one brings back
the personal word and the history (a backup written after the restore is as long as the one restored).

One of the eight attempts that should have written a backup did not. The emulator was starved by a
test run beside it, the message was not recorded, and the six attempts after it all worked, so the
cause is not known. Not walked on the phone.
