# Encrypted backup of the learned words (T10) — implementation plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** an off-by-default option that writes the typed-word history and the personal dictionary to
one password-encrypted file the user exports by hand, and restores it on a clean install without
overwriting anything when the password is wrong or the file is damaged.

**Architecture:** a third writer beside the manual and automatic backups, in the fork's own
`backup/` package. `BackupContents` gains one more derived list; the zip body is the format the
existing restore already reads, so `restoreBackup` does the putting-back. Encryption is one object
with no Android dependencies, so it is tested on the JVM.

**Tech Stack:** Kotlin, `javax.crypto` (AES-256-GCM, PBKDF2WithHmacSHA256), `kotlinx.serialization`
(already a dependency), Compose for the one preference, `android.provider.UserDictionary` for the
personal dictionary.

**Spec:** `docs/superpowers/specs/2026-12-29-encrypted-learned-words-backup-design.md`

## Global Constraints

- **No `INTERNET` permission, and nothing that would need one.** The destination is a file the user
  picks; there is no upload.
- **No new library.** `javax.crypto` and `kotlinx-serialization-json` are both already here.
- GPL-3.0 header on every new file: `// SPDX-License-Identifier: GPL-3.0-only`.
- New code in new files under `backup/`. The only upstream file touched is
  `settings/screens/AdvancedScreen.kt`, one line, beside the existing `AutoBackupPreference(it)`.
- New strings go to `res/values/strings_tactus.xml` **and** `res/values-cs/strings_tactus.xml`. Any
  string whose British spelling differs from the American one also needs `-rGB`, `-rAU`, `-rCA`,
  `-rIN`.
- The option is hidden below API 26 with `Build.VERSION.SDK_INT >= Build.VERSION_CODES.O`.
  `minSdk` stays 24.
- The automatic and manual backups do not change: not their contents, format, schedule or UI.
- One branch, one pull request. Olda merges.
- Nothing is claimed to work until a test or a device says so.

## Review Focus

Five things the spec implies and no task's happy path exercises. Each has its test in the task that
owns the code:

1. **`CipherInputStream` silently swallows a GCM tag failure** — it returns the plaintext it has and
   reports no error, so a tampered file would restore as truncated data. Task 1 therefore uses
   `Cipher.doFinal` over the whole body, and tests a flipped byte.
2. **A password with non-ASCII characters** — Olda types Czech. PBKDF2 over `CharArray` must encode
   UTF-8 consistently, or a backup made with `heslíčko` will not open. Task 1.
3. **An empty backup**: a phone that has learned nothing and has no personal words still produces a
   file, and restoring it must not fail. Tasks 3 and 4.
4. **A restore that is interrupted after the temp file is written** leaves nothing behind in the
   cache directory. Task 4.
5. **A word already in the personal dictionary** must not be added twice by a restore. Task 2.

---

### Task 1: The envelope

**Files:**
- Create: `app/src/main/java/helium314/keyboard/backup/EncryptedBackup.kt`
- Test: `app/src/test/java/helium314/keyboard/backup/EncryptedBackupTest.kt`

**Interfaces:**
- Consumes: nothing.
- Produces:
  ```kotlin
  object EncryptedBackup {
      const val MAGIC = "TACTUSB1"          // 8 ASCII bytes, written first
      const val DEFAULT_ITERATIONS = 210_000
      class NotABackup : Exception()
      class WrongPasswordOrDamaged : Exception()
      fun encrypt(password: CharArray, out: OutputStream, body: (OutputStream) -> Unit)
      fun decrypt(password: CharArray, source: InputStream, out: OutputStream)
  }
  ```
  Layout: `MAGIC` ‖ 4-byte big-endian iteration count ‖ 16-byte salt ‖ 12-byte IV ‖ GCM ciphertext
  with its 128-bit tag. Salt and IV from `SecureRandom`. Key: PBKDF2WithHmacSHA256, 256 bits.

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun aBackupOpensWithItsOwnPassword()            // bytes in == bytes out
@Test fun theWrongPasswordIsRefusedAndWritesNothing() // WrongPasswordOrDamaged, out stays empty
@Test fun aFlippedByteInTheBodyIsRefused()            // the CipherInputStream trap: must throw
@Test fun aTruncatedFileIsRefused()
@Test fun aFileThatIsNotABackupIsRefusedDifferently() // NotABackup, not WrongPasswordOrDamaged
@Test fun aStoredIterationCountIsHonoured()           // written with 1_000, read without being told
@Test fun aCzechPasswordRoundTrips()                  // "heslíčko sněží"
@Test fun anEmptyBodyRoundTrips()
```

- [ ] **Step 2: Run them and watch them fail**

`./gradlew testRunTestsUnitTest -PtestBuildType=runTests -PskipNetworkTests --tests '*EncryptedBackupTest*'`
Expected: unresolved reference `EncryptedBackup`.

- [ ] **Step 3: Implement it**

Encrypt: buffer the body into a `ByteArrayOutputStream`, then one `Cipher.doFinal`. Decrypt: read
the rest of the source into a byte array, `doFinal`, and only then write to `out` — so a failure
writes nothing at all. **Do not use `CipherInputStream` or `CipherOutputStream`:** with GCM they
hide `AEADBadTagException`. A wrong magic throws `NotABackup` before any key derivation.

- [ ] **Step 4: Run them and watch them pass**

- [ ] **Step 5: Commit** — `feat(backup): a password-encrypted envelope for a backup`

---

### Task 2: The personal dictionary as an entry

**Files:**
- Create: `app/src/main/java/helium314/keyboard/backup/PersonalDictionaryEntries.kt`
- Test: `app/src/test/java/helium314/keyboard/backup/PersonalDictionaryEntriesTest.kt`

**Interfaces:**
- Consumes: nothing.
- Produces:
  ```kotlin
  @Serializable
  data class PersonalWord(
      val word: String,
      val shortcut: String? = null,
      val frequency: Int = 250,
      val locale: String? = null,     // a BCP 47 tag, null meaning "all locales"
  )
  object PersonalDictionaryEntries {
      const val ENTRY_NAME = "personal_dictionary.json"
      fun toJson(words: List<PersonalWord>): String
      fun fromJson(json: String): List<PersonalWord>
      fun missing(existing: List<PersonalWord>, incoming: List<PersonalWord>): List<PersonalWord>
      fun read(context: Context): List<PersonalWord>          // UserDictionary.Words
      fun write(context: Context, words: List<PersonalWord>): Int
  }
  ```
  `write` adds only `missing(read(context), words)` and returns how many it added. The provider
  calls mirror `settings/screens/PersonalDictionaryScreen.kt`, which already queries and adds there;
  this is a copy in the fork's own file, not an export of that screen's private functions.

- [ ] **Step 1: Write the failing tests** — the pure half only; `read`/`write` need a device.

```kotlin
@Test fun wordsRoundTripThroughJson()              // shortcut, frequency and locale all survive
@Test fun aMissingShortcutStaysNull()
@Test fun unknownFieldsInTheJsonAreIgnored()       // a backup from a later version still opens
@Test fun aWordAlreadyThereIsNotOfferedAgain()     // missing(): same word+locale+shortcut
@Test fun theSameWordInAnotherLocaleIsOffered()
@Test fun anEmptyListRoundTrips()
```

- [ ] **Step 2: Run them and watch them fail**

- [ ] **Step 3: Implement it** — `Json { ignoreUnknownKeys = true }` for `fromJson`.

- [ ] **Step 4: Run them and watch them pass**

- [ ] **Step 5: Commit** — `feat(backup): read and write the personal dictionary as one entry`

---

### Task 3: The writer

**Files:**
- Modify: `app/src/main/java/helium314/keyboard/backup/BackupContents.kt`
- Create: `app/src/main/java/helium314/keyboard/backup/LearnedWordsWriter.kt`
- Test: `app/src/test/java/helium314/keyboard/backup/BackupContentsTest.kt` (add to it)
- Test: `app/src/test/java/helium314/keyboard/backup/LearnedWordsWriterTest.kt`

**Interfaces:**
- Consumes: `EncryptedBackup.encrypt`, `PersonalDictionaryEntries.ENTRY_NAME` and `toJson`.
- Produces:
  ```kotlin
  // BackupContents
  val learnedWords: List<Regex>   // everything, minus configurationOnly, minus "clipboard/.*"

  object LearnedWordsWriter {
      fun write(filesDir: File, personal: List<PersonalWord>, password: CharArray, out: OutputStream)
  }
  ```
  `write` takes a `File` rather than a `Context` so the test can hand it a temp directory. Entry
  names come from `asZipEntryName()`, exactly as `BackupWriter` makes them, since that is what the
  existing restore matches.

- [ ] **Step 1: Write the failing tests**

```kotlin
// BackupContentsTest
@Test fun theLearnedWordsBackupTakesOnlyWhatWasTyped()
@Test fun learnedWordsAndConfigurationTogetherAreEverythingButTheClipboard()
@Test fun theImportedDictionariesAreNotLearnedWords()   // dicts/cs/main_user.dict is NOT in it

// LearnedWordsWriterTest
@Test fun theFileHoldsTheHistoryDirectoryAndThePersonalEntry()
@Test fun nothingElseFromFilesDirGetsIn()               // a custom_font beside it stays out
@Test fun aPhoneThatLearnedNothingStillWritesAReadableFile()
```

- [ ] **Step 2: Run them and watch them fail**

- [ ] **Step 3: Implement it** — `learnedWords` derived by pattern, never written out again; the
  writer zips into the stream `EncryptedBackup.encrypt` hands it.

- [ ] **Step 4: Run them and watch them pass**

- [ ] **Step 5: Commit** — `feat(backup): write the learned words to an encrypted file`

---

### Task 4: The restore

**Files:**
- Create: `app/src/main/java/helium314/keyboard/backup/LearnedWordsRestore.kt`
- Test: `app/src/test/java/helium314/keyboard/backup/LearnedWordsRestoreTest.kt`

**Interfaces:**
- Consumes: `EncryptedBackup.decrypt`, `PersonalDictionaryEntries.write`,
  `restoreBackup(ctx, open)` from `settings/preferences/BackupRestorePreference.kt`.
- Produces:
  ```kotlin
  object LearnedWordsRestore {
      /** @return how many personal words were added. Throws before touching anything on failure. */
      fun restore(context: Context, password: CharArray, open: () -> InputStream?): Int
  }
  ```
  Order, and it matters: decrypt to `File(context.cacheDir, "learned-restore.zip")`, which throws on
  a wrong password or a damaged file **before** `restoreBackup` is reached; then `restoreBackup`;
  then the personal words; and `delete()` in a `finally` whichever way it ended.

- [ ] **Step 1: Write the failing tests** (Robolectric, like `RestoreTest` beside it)

If Robolectric has no `UserDictionary` provider to write into, assert the file half here -- which is
the half that must not be overwritten -- and leave the personal words to Task 6 on a device. Do not
invent a provider abstraction to make the test possible; the point of these four tests is what
happens to files on failure.

```kotlin
@Test fun aGoodFileRestoresTheHistoryAndTheWords()
@Test fun theWrongPasswordLeavesTheHistoryAsItWas()    // the existing file is byte-identical after
@Test fun aDamagedFileLeavesTheHistoryAsItWas()
@Test fun theCacheCopyIsGoneAfterwards()               // both after success and after a failure
@Test fun anEmptyBackupRestoresWithoutFailing()
```

- [ ] **Step 2: Run them and watch them fail**

- [ ] **Step 3: Implement it**

- [ ] **Step 4: Run them and watch them pass**

- [ ] **Step 5: Commit** — `feat(backup): restore an encrypted backup without overwriting on failure`

---

### Task 5: The setting

**Files:**
- Create: `app/src/main/java/helium314/keyboard/backup/EncryptedBackupPreference.kt`
- Modify: `app/src/main/java/helium314/keyboard/settings/screens/AdvancedScreen.kt` (one line)
- Modify: `app/src/main/res/values/strings_tactus.xml`, `app/src/main/res/values-cs/strings_tactus.xml`
- Test: none; a Compose preference, checked on the device in Task 6.

**Interfaces:**
- Consumes: `LearnedWordsWriter.write`, `LearnedWordsRestore.restore`,
  `PersonalDictionaryEntries.read`.
- Produces: `@Composable fun EncryptedBackupPreference(setting: Setting)`, built like
  `AutoBackupPreference` — `rememberLauncherForActivityResult` with `CreateDocument` for the export
  and `OpenDocument` for the restore, and a password dialog before either.

- [ ] **Step 1: Add the strings**

`tactus_encrypted_backup_title`, `_summary`, `_password`, `_password_again`,
`_password_mismatch`, `_warning` (*without this password the backup cannot be restored — by anyone*),
`_wrong_password`, `_not_a_backup`, `_done` (with the count of restored words). Czech beside each.

- [ ] **Step 2: Write the preference**

Off by default: the switch holds no secret, only whether the rows are shown — the file is written
only when the user asks. Hidden entirely below API 26. The warning is a line on the screen, not in a
dialog that can be dismissed unread.

- [ ] **Step 3: Register it** in `AdvancedScreen.kt`, after `AutoBackupPreference(it)`.

- [ ] **Step 4: Build and lint**

`./gradlew assembleOptimized lintOptimized` — expected: both succeed, no new lint error.

- [ ] **Step 5: Commit** — `feat(backup): the encrypted backup setting`

---

### Task 6: On a clean install

**Files:** none. The record goes in `docs/superpowers/notes/2026-12-29-t10-clean-install-restore.md`.

The phase's own task 4 asks for this and no unit test stands in for it: write a backup on one
install, restore it on an **empty** one, which is what an emulator is. The suite cannot do it —
the data it would restore is the phone's own.

- [ ] **Step 1: Run the whole unit suite**

`./gradlew testRunTestsUnitTest -PtestBuildType=runTests -PskipNetworkTests` — zero failures.

- [ ] **Step 2: Write a backup on an emulator** with a few learned words and personal words, by hand
  through the new setting.

- [ ] **Step 3: Wipe the data and restore it**, and check the words are back and the count the
  screen reports matches.

- [ ] **Step 4: Try the wrong password on the same file**, and check the keyboard still has what it
  had.

- [ ] **Step 5: Check the automatic backup still restores** — the phase requires it unchanged.

- [ ] **Step 6: Write the note and commit**, then hand Olda the short list of what to try on the
  phone: export, carry the file off, restore, wrong password.
