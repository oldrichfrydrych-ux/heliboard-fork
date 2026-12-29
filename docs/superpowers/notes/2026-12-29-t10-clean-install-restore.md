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

`aRestoreOntoACleanInstallPutsEverythingBack` **skips itself** when `filesDir` holds any
`UserHistoryDictionary*`. A restore moves `filesDir` aside, and a test is no reason to carry that
risk over somebody's real learned words -- so on Olda's phone it will report as skipped, and that is
correct, not a gap. The emulator is where it runs, and it ran.
