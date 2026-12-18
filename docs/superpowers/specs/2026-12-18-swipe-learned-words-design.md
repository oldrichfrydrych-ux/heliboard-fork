# F4 — learned words in the swipe index

Assignment, F4: *index se staví jen ze slovníkových souborů (`swipe/SwipeIndexService.kt:31–37`),
takže naučená slova, osobní slovník a kontakty tahem napsat nejdou. Pokud se potvrdí, doplň je
přírůstkově, bez plné stavby indexu. Respektuj anonymní režim.*

Marked **podezření k ověření**, so the verification comes first and nothing is designed on top of a
guess.

## 1. The suspicion is confirmed — and it is sharper than it sounds

Two directories, and they are not the same one.

| what | where | ends in `.dict`? | indexed? |
|---|---|---|---|
| installed / imported dictionaries | `filesDir/dicts/<locale>/*.dict` | yes | **yes** |
| imported user dictionary | `filesDir/dicts/<locale>/*user.dict` | yes | **yes** |
| learned words (user history) | `filesDir/UserHistoryDictionary.<locale>.dict` | yes | **no** |
| Android personal dictionary | `filesDir/userunigram.<locale>.dict` | yes | **no** |
| contacts | `filesDir/contacts.<locale>.dict` | yes | **no** |
| app names | `filesDir/apps.<locale>.dict` | yes | **no** |

`InstalledDictionaries.files()` lists `DictionaryInfoUtils.getCacheDirectories(context)`, and that is
`filesDir/dicts` plus one subdirectory per locale (`DictionaryInfoUtils.kt:70`, `:93`). Every
`ExpandableBinaryDictionary` instead writes to `new File(context.getFilesDir(), dictName + ".dict")`
(`ExpandableBinaryDictionary.java:136`) — the root of `filesDir`, one level up and outside the walk.
Four subclasses live there: `UserHistoryDictionary`, `UserBinaryDictionary`,
`ContactsBinaryDictionary`, `AppsBinaryDictionary`.

The names do not match the words. `UserBinaryDictionary.NAME` is `"userunigram"` and that one is the
*Android personal dictionary*; the learned words sit under
`UserHistoryDictionary.class.getSimpleName()`. The backup patterns in `CLAUDE.md` list the two
separately for the same reason. The first draft of this design had them the wrong way round, which
matters here because the whole design turns on which file moves when the keyboard learns a word.

So it is not that these words are filtered out. Nothing ever looks in the directory they are in.

**One correction to the assignment's wording, because it changes what Olda will see on the phone.**
`USER_DICTIONARY_SUFFIX` is `"user.dict"` (`DictionaryInfoUtils.kt:29`), which ends in `.dict`, so a
user dictionary *imported as a file* into a locale directory **is** already indexed and already
swipeable. "Personal dictionary" means two different things in this codebase, and only one of them
is missing: the Android system one, which `UserBinaryDictionary` mirrors into `filesDir`. Worth
knowing before testing — a word added by importing a `.dict` will already work today.

## 2. The trap that decides the whole design

The obvious fix is to add these files to `source.files()`. **That would be the worst possible
change.**

The cache is keyed by `fingerprint()`, which is `name:length:lastModified` of exactly those files
(`SwipeIndexService.kt:97–104`). `UserHistoryDictionary` is rewritten whenever the keyboard learns a
word, so its length and timestamp move constantly. Folding it into the fingerprint would invalidate
the cached index **every time the user typed a new word**, and the rebuild it triggers is a word-by-word
walk of every dictionary — *"the job is 275 seconds over a hundred thousand words"*
(`SwipeIndexService.kt:110`). Minutes of CPU, repeatedly, for the sake of one word.

That is exactly what *"přírůstkově, bez plné stavby indexu"* forbids, and the reason it is forbidden.

## 3. The design: two layers that are refreshed on different clocks

**Base.** The dictionaries, fingerprinted and cached precisely as today. `SwipeIndexService`,
`fingerprint()`, `swipe-index.bin` and the 275-second walk are untouched.

**Personal overlay.** A small, separate list of `IndexedWord` from the four expandable dictionaries,
rebuilt on its own trigger and layered onto the base when the index is published.

`WordIndex` is `class WordIndex(val words: List<IndexedWord>)` — an immutable list
(`WordIndex.kt:22`). So layering is `WordIndex(base.words + overlay)`: an allocation and a copy, not
a walk. A few thousand personal words against a hundred thousand base words.

Three properties fall out of keeping them apart:

- The expensive index is never invalidated by learning a word.
- The overlay can be rebuilt often and cheaply, because the files behind it are small.
- The overlay never reaches `swipe-index.bin`, which matters for section 6.

## 4. Where the overlay's words come from

Two routes, and this is the one open question the assignment leaves.

**(a) Open each expandable `.dict` file directly**, as `IndexBuilder.fromDictionaryFile` already does
— it constructs its own `BinaryDictionary` over a path (`IndexBuilder.kt:242`) and walks it with
`getNextWordProperty`. No upstream change at all. The risk is a second handle on a file the app
itself writes: `ExpandableBinaryDictionary` flushes asynchronously and can replace the file under us.

**(b) Ask the live dictionaries through the facilitator**, which needs an upstream enumeration method
and an accessor for the sub-dictionaries, because `DictionaryFacilitatorImpl.dictionaryGroups` and
`DictionaryGroup`'s sub-dicts are private — the same wall F3 ran into.

**Recommendation: (a).** It adds nothing to upstream files, which is the fork's standing rule, and a
torn read is already survivable: `loadOrBuild` catches per file and skips the one that failed
(`SwipeIndexService.kt:195–201`). An overlay that misses a refresh costs nothing, because the next
one is cheap — unlike the base, where a lost dictionary must never be cached, the overlay is never
cached at all. If the race turns out to be real on the phone, (b) is the fallback and the design will
say so rather than pretend otherwise.

`GestureDataScreen.kt:693` and `DictIO.kt:51` both already walk dictionaries this way, so the
pattern is the house style; neither reaches into the facilitator.

**The priors have to be on the base's scale.** `IndexedWord(word, prior)` carries a probability the
scorer weights at `prior = 0.3f`. If the overlay's priors came out on a different scale, personal
words would either dominate every gesture or never appear. The overlay must map probabilities the
same way `IndexBuilder` does for dictionary words — the same function, not a parallel one.

## 5. When the overlay refreshes

Not on every learned word. The overlay gets a small fingerprint of its own — the same
`name:length:lastModified` over the four files — checked on the index thread when the keyboard comes
up, and rebuilt only when it has moved. A learned word then reaches gestures at the next keyboard
show rather than instantly, which is the right trade: the alternative is work on the batch-input
thread.

## 6. Incognito, and why F4 adds nothing for it

Already handled at the source. `performAdditionToUserHistoryDictionary` returns before learning
anything when `settingsValues.mIncognitoModeEnabled` (`InputLogic.java:1822`), so **no word typed in
incognito ever enters `UserHistoryDictionary`** and therefore none can enter the overlay. The
respect is inherited, not re-implemented.

The other reading — suppressing personal words *while* an incognito field is focused — is
deliberately **not** done. Those words already appear in the suggestion strip in incognito today;
hiding them only from gestures would make the keyboard inconsistent without protecting anything,
since the word is already stored.

What F4 must honour is the two settings: contacts and app names are opt-in
(`useContactsDict`, `useAppsDict` in `resetDictionaries`), so the overlay reads those files only when
they are on.

## 7. Privacy: the overlay must never be persisted

The overlay holds contact names and everything the user has typed often enough to be learned.
`swipe-index.bin` is a plain file in `filesDir` holding words in the clear. Writing the overlay into
it would create a second copy of the user's contacts on disk, outliving a change to the contacts
setting.

So: the overlay is in memory only. This is a rule of its own, not a consequence of the backup rules
— though those do currently allow-list `device_sharedpref` alone, so files are not backed up either
(the check #23 and #45 put in place).

## 8. What gets built

| file | role |
|---|---|
| `swipe/PersonalWords.kt` | new — finds the four files, walks them, maps priors, holds its fingerprint |
| `swipe/SwipeIndexService.kt` | fork file — layers the overlay at publish, refreshes it on its own trigger |

No upstream file is touched, which is the point of recommendation (a). If (b) becomes necessary the
count goes to three upstream files and the design will be revised rather than stretched.

## 9. Tests, red first

- the overlay's files are **not** in the base fingerprint: learning a word does not change it
  (the regression that would cost 275 seconds, so it is the first test)
- a word only in the user-history file is in the published index
- a word in a locale directory is still indexed exactly as today, and the base cache still loads
- contacts off → the contacts file is not read
- an unreadable overlay file is skipped and the other three still arrive
- the overlay is never written to `swipe-index.bin`: build, read the cache back, assert the personal
  word is absent
- overlay priors land on the same scale as base priors for the same probability

## 10. On the phone

Add a word by typing it a few times, then swipe it. Check a contact name. Then check the thing that
matters more: that a learned word has **not** made the keyboard slow to come up, and that gesture
typing still answers inside its budget.

## 11. Measuring the benefit

F2's counters again: a word that cannot be swiped is a gesture the user abandons or corrects, so
`swipesUndone / swipes` is the number to watch either side of this — the same instrument F3 leans on,
which is an argument for landing #45 before either is judged.
