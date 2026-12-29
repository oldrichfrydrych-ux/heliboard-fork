# T10: an encrypted backup of the learned words — design

**Goal:** losing the phone must not lose what the keyboard has learned. A separate, off-by-default
option writes the typed-word data to one encrypted file, with the key derived from a password the
user types. Nothing else about backup changes.

**Unblocked by R5**, answered yes on 2026-12-29: learned words may leave the phone. The assignment's
table still records the no of 2026-12-18 — this design supersedes it, and the three points it does
*not* settle are listed at the end for Olda to answer before any code.

## What exists already

The fork's own `backup/` package, plus upstream's manual backup, and the two differ exactly where
this feature belongs:

- **Manual backup** (`settings/preferences/BackupRestorePreference.kt`) writes `BackupContents`
  `everything` — eight path patterns plus both preference files as JSON — to a zip the user picks
  with the file picker. **Not encrypted.**
- **Automatic backup** (`BackupWriter`, `BackupJobService`, `AutoBackup`, keeping 5 in a SAF folder)
  writes `BackupContents.configurationOnly`, which is `everything` minus two patterns:
  `UserHistoryDictionary.*/UserHistoryDictionary.*\.(body|header)` and `clipboard/.*`, and it leaves
  out the clipboard database entry as well. That subtraction *is* the 2026-12-18 ruling.
- **Restore** matches zip entry names against `everything`, and `RestoreFiles` moves the existing
  files aside first so a failed restore puts them back rather than deleting them.

So the data this feature is about is precisely what `configurationOnly` subtracts, and the machinery
to put it back already exists and is already careful.

## The shape

**A third writer, not a change to either existing one.** `BackupContents` gains one more derived
list and nothing else moves:

```kotlin
/** What the encrypted backup takes: only what records what was typed. */
val learnedWords by lazy {
    everything.filter { it.pattern !in configurationOnly.map { c -> c.pattern } && it.pattern != "clipboard/.*" }
}
```

In today's lists that is the one `UserHistoryDictionary.*/UserHistoryDictionary.*\.(body|header)`
pattern, and `learnedWords + configurationOnly` is then `everything` minus `clipboard/.*` by
construction rather than by a list written out twice.

**Corrected after review, 2026-12-29:** this catches a pattern upstream *renames* -- loudly, at a
`require` and in three tests -- but not one it *adds*. An added pattern is not subtracted from
`configurationOnly`, so it lands there and is absent from here, silently. The direction is the safe
one: a new kind of file goes to the backup that was always allowed to hold everything, never to this
one. But a merge that adds a pattern has to be read, not trusted.

**`dicts/*/*user.dict` is deliberately not in it.** Those are dictionaries the user *imported* --
nothing in them was typed -- and the automatic backup already carries them, for the reason
`BackupContents` gives: Czech is not in the APK, so without them a restore gives a keyboard that
knows no Czech.

### The personal dictionary is not in app data at all

R5 names "learned words **and the personal dictionary**", and the second half cannot be carried by a
file-pattern backup: the personal dictionary lives in Android's own `UserDictionary.Words` content
provider (`latin/dictionary/UserBinaryDictionary.java`, and the fork's
`settings/screens/PersonalDictionaryScreen.kt` edits it there). What sits in app data is
`userunigram.<locale>.dict/`, a cache the keyboard rebuilds from that provider, and restoring a
stale copy of a cache onto a new phone would be worse than restoring nothing.

Carrying it properly means reading the provider and writing the words, their frequencies, locales
and shortcuts as one `personal_dictionary.json` entry in the same encrypted zip, and writing them
back on restore. That is a small amount of code and it is the half of R5 that actually survives a
lost phone, so this design includes it -- but it is scope beyond the assignment's own wording, and
it is listed below for Olda rather than assumed.

**One file, written by hand through the file picker**, not into the automatic backup's folder and
never on a schedule. The fork may not hold the `INTERNET` permission, so there is no upload and no
sync; an encrypted file the user carries off the phone themselves is the only shape that does not
touch that rule. Restore is the mirror: pick the file, type the password.

**The envelope**, written by a new `backup/EncryptedBackup.kt`:

| | |
|---|---|
| magic | `TACTUSB1`, so a wrong file is refused before anything else happens |
| salt | 16 random bytes, `SecureRandom` |
| iterations | written in the file, so raising it later still reads old backups |
| IV | 12 random bytes |
| body | the same zip the manual writer makes, limited to `learnedWords`, AES-256-GCM |

AES-GCM and `PBKDF2WithHmacSHA256` are both in the platform — `javax.crypto`, no library added, as
task 2 requires. PBKDF2 with SHA-256 arrives at **API 26** and this project's `minSdk` is 24, so the
option is hidden below 26 rather than falling back to SHA-1; the phone is Android 16 and the
implementation must confirm the availability rather than trust this line.

**Nothing is overwritten until the tag verifies.** GCM only authenticates at the end of the stream,
so a restore decrypts to a file in the cache directory first, checks the tag, and only then hands
that zip to the existing restore path. A wrong password, a truncated file or a flipped byte all fail
at the tag, before `RestoreFiles` has touched anything — which is what "nic nepřepíše" asks for. The
cache copy is deleted in a `finally`.

**The screen** says, in its own words and not in a footnote, that without the password the backup
cannot be restored — by anyone, including us. New strings go to `strings_tactus.xml` in `values` and
`values-cs`; any whose British spelling differs needs the `-rGB`, `-rAU`, `-rCA` and `-rIN` copies
too, per CLAUDE.md.

## What proves it

Unit tests, in a new `EncryptedBackupTest`:

- round trip: a zip in, the same bytes out, with the same password
- wrong password: fails, and the target directory is untouched afterwards
- truncated file, and a single flipped byte in the body: both fail at the tag, not at the unzip
- wrong magic: refused with a different message from a wrong password
- the envelope's iteration count is honoured when it differs from today's default

And one regression guard, because "the automatic backup did not change" is a *Hotovo, když*:

- `configurationOnly` still holds exactly the patterns it holds now, and `learnedWords` and
  `configurationOnly` together are `everything` minus `clipboard/.*`
- the personal-dictionary entry round trips: words with a frequency, a locale and a shortcut come
  back as they went in, and a restore onto a provider that already holds some of them does not
  duplicate them

**On a device**, which no unit test can stand in for: restore on a **clean install**, not on the
phone that wrote the backup — task 4 says so explicitly, and the emulator is the honest way to do
it since it starts empty. The on-device suite cannot cover it, because the data it would restore is
the phone's own.

## Non-goals

- No network, no upload, no cloud, no new permission.
- No change to the automatic backup, its contents, its schedule or its format, and no change to the
  manual one.
- No key in the Android keystore: a key that cannot leave the phone cannot restore on a new one.
- No new library, including for the key derivation.
- Not on by default, and not enabled as a side effect of anything else.

## Answered by Olda, 2026-12-29

All three as the design proposed, so nothing above is open any more:

1. **Off by default, password-protected.** Confirmed.
2. **The clipboard history stays out**, of this backup as of the automatic one.
3. **The personal dictionary is in scope**, so the encrypted file carries its own
   `personal_dictionary.json` read from Android's `UserDictionary.Words`, beside the typed-word
   history.

**No `minSdk` change.** `minSdk` only decides which devices can install the APK, and the one device
this fork runs on is on Android 16; raising it would buy nothing here and would edit
`app/build.gradle.kts`, an upstream file and a merge-conflict point. The API 26 floor on
`PBKDF2WithHmacSHA256` is handled where every other version difference in this fork is handled -- a
`Build.VERSION.SDK_INT >= Build.VERSION_CODES.O` guard, as in `ClipboardManagerCompat`,
`SwipeIndexBuildService`, `InputAttributes` and `Log`. On Android 7.0 and 7.1 the option would not
appear; no such device exists here. If the guard ever has to go, the fallback is
`PBKDF2WithHmacSHA1` with a far higher iteration count, not a weaker cipher.
