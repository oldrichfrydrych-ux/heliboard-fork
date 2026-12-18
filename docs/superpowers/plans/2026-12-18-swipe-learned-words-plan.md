# F4 — plan

Design: `docs/superpowers/specs/2026-12-18-swipe-learned-words-design.md`, approved 2026-12-18.
Branch `feat/swipe-learned-words` from main.

## 1. `swipe/PersonalWords.kt` — new, the whole feature

`PersonalDictionaries(context)` implements the existing `DictionarySource`, so there is no second
interface and `IndexBuilder.fromDictionaryFile` is reused untouched:

- `files()` — the four `ExpandableBinaryDictionary` files that exist in the root of `filesDir`:
  `UserHistoryDictionary.*`, `userunigram.*`, `contacts.*`, `apps.*`. Gated by settings:
  `mUsePersonalizedDicts` for the first, `mUseContactsDictionary` and `mUseAppsDictionary` for the
  last two. The root is listed, never recursed, so `dicts/` cannot be swept in by accident.
- `wordsFrom(file)` — `IndexBuilder.fromDictionaryFile(file)`.

`PersonalWords` holds the overlay and its own fingerprint, computed the same way the base's is
(`name:length:lastModified`, sorted, hashed) but **over its own files only**.

## 2. The cap, which is where this could go quietly wrong

`IndexBuilder.merge` dedupes by word keeping the higher prior, sorts by prior and then
`.take(cap)` at `DEFAULT_CAP = 100_000`. So merging the overlay into a base that is already at the
cap would evict the lowest-prior words to make room — and if a learned word's prior lands low, the
word this feature exists for would be the one dropped.

So the layering merges at `cap = base.size + overlay.size`: personal words are **additive**. They
never evict a dictionary word and can never be evicted by one. The index grows by the size of the
user's own vocabulary, which is the thing they asked to be able to swipe.

Dedupe still applies, and the higher prior wins — a learned word that is also in the dictionary is
one entry, at whichever prior is larger.

## 3. `swipe/SwipeIndexService.kt` — fork file, the seam

- a new constructor parameter for the personal source, defaulted to none, so every existing test
  and caller is unchanged
- `publish` layers the overlay, so **both** paths get it: the cached load and a fresh build
- the overlay is refreshed on the index thread when its own fingerprint has moved, never on the
  batch-input thread
- `fingerprint()` is **not** touched. The base's fingerprint must not see these files, or learning a
  word costs 275 seconds.

## 4. Nothing is persisted

`built.write(cacheFile, wanted)` keeps writing the **base**, never the layered index. Contacts and
learned words stay in memory. This is asserted by a test, not left to the reading.

## 5. Tests, red first

In `app/src/test/java/helium314/keyboard/swipe/`:

1. **learning a word does not move the base fingerprint** — the 275-second regression, so it is
   written first
2. a word only in the personal source reaches the published index
3. the base cache still loads, and the overlay is layered onto it too
4. the cache file never contains a personal word, asserted by reading it back
5. contacts off → that file is not opened at all
6. one unreadable personal file is skipped and the others still arrive
7. personal words are additive at the cap: a full base keeps all its words **and** gains the
   personal ones
8. a duplicate word appears once, at the higher prior

`PersonalDictionaries` itself cannot be unit-tested — `wordsFrom` needs the native library, the same
reason `DictionarySource` exists as a seam. The tests drive a fake source, as the existing ones do.

## 6. Then

Suite, `assembleOptimized`, PR, Czech report. Phone check and the on-device latency run are the last
step and need Olda's word, as F3's did.
