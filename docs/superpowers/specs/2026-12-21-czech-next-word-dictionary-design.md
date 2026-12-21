# Czech next-word predictions: a bigram dictionary

**Date:** 2026-12-21
**Status:** design, awaiting approval
**Revision:** 4

- **2** -- revised after a builder check; the "it must replace the Czech dictionary" premise of
  revision 1 turned out to be false, which removed most of the risk and about half the work. See
  *Installing it alongside*.
- **3** -- Olda types Czech **without diacritics** and relies on autocorrect to restore them. That
  settles the key space and rules out folded keys: see *Diacritics*. Also: there is no Python on
  the development machine, so the pipeline is Kotlin on the JVM.
- **4** -- his exported user history may be used as the evaluation set, and only for that, which
  makes the corpus mix tunable. Nothing is open.

## Why

On the phone the suggestion strip is **empty** after a committed Czech word. Not badly ranked --
empty. Olda types Czech most of the time, so next-word prediction is effectively a feature that
does not exist on the device it was built for.

The cause is data, not logic. The chain, all verified in the tree at `ec373544`:

1. With `PREF_BIGRAM_PREDICTIONS` on, `InputLogic.performUpdateSuggestionStripSync` asks for
   predictions and hands whatever comes back straight to the strip
   (`latin/inputlogic/InputLogic.java:1968`). The punctuation fallback in
   `LatinIME.setNeutralSuggestionStrip` (`latin/LatinIME.java:1475`) only runs when the setting is
   **off**. Nothing came back, so nothing is shown.
2. Predictions come only from n-gram entries: `Dictionary::getPredictions` iterates
   `iterateNgramEntries` and nothing else (`jni/src/suggest/core/dictionary/dictionary.cpp:91`).
   No spatial model, no edit distance, no unigram fallback -- a word with no n-gram entry simply
   never appears.
3. The bundled main dictionaries are AOSP v2.02 from 2014 (`main_en-US.dict` header: magic
   `9bc13afe`, version `0x00ca`, date 1414726260) and the `optimized` build ships **only**
   `main_en-US` and `main_en-GB` (`KEPT_DICTIONARIES`, `app/build.gradle.kts:76`). There is no
   Czech asset dictionary and never was one upstream.
4. The Czech dictionary on the phone was added by hand. Its n-gram content is unverified (app data
   is unreadable: `/data/data/cz.olda.keyboard.debug` -> Permission denied), but dictionaries built
   from frequency wordlists carry no bigrams, which matches the symptom exactly.
5. That leaves the user-history dictionary as the only Czech n-gram source. It learns with a 25 s
   delay (`DictionaryFacilitatorImpl.kt:82`) and an n-gram seen once is dropped at
   beginning-of-sentence (`v4/ver4_patricia_trie_policy.cpp:137` yields `NOT_A_PROBABILITY` for
   `count <= 1`, which `dictionary.cpp:72` then filters). A phrase not typed before gives nothing.

For scale, English is thin too: the on-device F3 report from 2026-12-21 09:20 shows **50 bigram
hits out of 400 lookups** -- one of eight plausible words had a bigram after "the". Czech is not a
special case so much as the extreme of one.

## Goals

- After a committed Czech word, the strip offers plausible next words **from first use**, with no
  learning period.
- Through the existing dictionary path: no new runtime code in the keyboard.
- **Zero changes to files that exist upstream.** The fork already carries 3362 changed lines across
  129 upstream files; this feature adds none.
- Reversible on the phone by deleting one file, with the current Czech dictionary untouched.
- Repeatable: a documented pipeline that can be re-run when the corpus or the pruning changes.

## Non-goals

- Re-ranking or re-scoring predictions. That is the natural next step and has its own design.
- Context deeper than one previous word. v4, the only format with deeper n-grams, is loaded only
  from a **directory** (`dictionary_structure_with_buffer_policy_factory.cpp:42`), and a hand-added
  dictionary is a single file, so v2 and bigrams it is.
- English. It has bigrams; improving them is separate work.
- Replacing or improving the existing Czech wordlist. This adds a file next to it.
- The 25 s learning delay and the non-empty fallback. Separate, cheap, independent.
- Shipping anything in `assets/` or growing the APK.

## Anti-goals

These make the work a failure even if predictions appear:

- **Register mismatch.** Encyclopedic phrasing offered while texting is worse than nothing, because
  it costs a glance every word.
- **A wider valid-word set that hurts autocorrect.** The new file's unigrams join the same
  collection as the current dictionary's, so every word in it becomes a word the keyboard believes
  in. See *The wordlist is not free* below.
- Keyboard start or memory noticeably worse on the phone.
- Anything that needs `INTERNET` in the app.
- Anything that makes `git merge upstream/main` harder.

## Constraints

- **Format v2:** bigrams only; bigram probability is **4 bits**, `MAX_BIGRAM_FREQUENCY = 15`
  (`makedict/FormatSpec.java:225`), discretized *relative to the unigram's own frequency* over 16
  steps (`makedict/BinaryDictEncoderUtils.java:597`). Fine for "pick three", useless for fine
  ranking.
- **The previous word is matched exactly**, modulo case. `Dictionary::getPredictions` resolves it
  through `getPrevWordIds(..., tryLowerCaseSearch = true)` and `getWordId` walks the trie on raw
  code points (`v2/patricia_trie_policy.cpp:280`). There is **no diacritic folding** on this path,
  unlike the typing path -- see *Diacritics*.
- **No Python on the development machine** (the `python` on PATH is the Windows Store stub).
  Java 21 is present and already required for `src/test`.
- **Import path:** `NewDictionaryDialog.convertDictIfNecessary` (`NewDictionaryDialog.kt:140`)
  takes a binary `.dict` as-is, and converts a `.combined` text file in-app -- inside
  `catch (_: Exception) {}`, so any failure surfaces as a generic error with no detail.
- **Combined text format** (fixture: `app/src/test/resources/somelist.combined`): a header line,
  then one space + `word=<w>,f=<0..255>`, then two spaces + `bigram=<w>,f=<n>`. Read by
  `CombinedInputOutput`, round-trip covered by `DictionaryTest` (`src/test`, Robolectric, Java 21
  toolchain).
- **No network in the app.** Corpora are fetched on the development machine only.
- **The repo is public.** Corpora and the built dictionary are not committed; the pipeline is.
- **Verification must run as the app.** App data is unreadable over adb, so anything that inspects
  the installed dictionary goes through `tools/run-device-tests.sh`, never
  `connectedInstrumentedAndroidTest`.

## Approaches

1. **Build a Czech dictionary with bigrams and install it.** -- chosen. The machinery already
   exists end to end: `CombinedInputOutput` reads bigram lines, `Ver2DictEncoder.writeBigrams`
   writes them, `DictIO.writeBinaryDictionary` drives it, and the app converts on import. No app
   code, no upstream diff.
2. **A prediction module of our own** (`helium314/keyboard/prediction/`, one hook in
   `Suggest.getNextWordSuggestions`, own table, immediate learning). Full control over ranking and
   over the 4-bit problem, but **cold start is still empty** -- it only knows what has been typed
   before, which is today's complaint. Belongs on top of 1, not instead of it.
3. **Plumbing only** (shorter learning delay, locale weighting, non-empty fallback). Cheapest, but
   with no data there is still nothing to offer.

Dropped: an on-device neural language model. Size and latency, and the project already weighed and
deferred that class of thing for swipe (`notes/2026-12-12-neural-swipe-landscape.md`).

## Installing it alongside, not instead

Revision 1 assumed the new file would replace the Czech dictionary, because only one dictionary per
*type* per locale is loaded (`DictionaryFactory.checkAndAddDictionaryToListIfNewType`,
`DictionaryFactory.kt:83`). That is true, and it is not the constraint it looked like: **the type
comes from the file's own header**, not from being a main dictionary.

- `NewDictionaryDialog` reads `header.mIdString.substringBefore(":")` and stores the file as
  `<type>_user.dict` in the locale's cache directory (`NewDictionaryDialog.kt:73`). There is no
  whitelist of permitted types, and only `TYPE_MAIN` triggers the branch that deletes the extracted
  internal dictionary (`NewDictionaryDialog.kt:83`).
- `DictionaryInfoUtils.getCachedDictsForLocale` is a bare `listFiles()`
  (`DictionaryInfoUtils.kt:117`), and `getMainDictsForLocale` adds one dictionary per distinct type
  to the list that becomes the locale's main `DictionaryCollection`.
- `DictionaryCollection.getSuggestions` queries **every** dictionary in the collection and
  concatenates the results (`DictionaryCollection.java:62`).

So a dictionary whose header reads `dictionary=ngram:cs` installs as `ngram_user.dict`, sits beside
the existing `main_user.dict`, and is consulted for predictions -- while the current Czech
dictionary keeps doing its job untouched. Removing it again is deleting one file.

**This is a code reading, not a measurement.** The plan's first step is to prove it on the phone
with a small hand-written dictionary -- a dozen words and their bigrams -- before any corpus work
begins. If it does not hold, revision 1's replacement design is the fallback, and the open question
about where the current Czech dictionary came from comes back with it.

### The wordlist is not free

A bigram's target is an address **inside the same file**, so every word on either side of a bigram
must exist as a node in this dictionary too. Its unigrams therefore join the collection and widen
what the keyboard treats as a real word -- `isInDictionary` and `getFrequency` both fold across the
collection. A corpus-frequency wordlist would drag in misspellings and subtitle noise.

So: keep only words above a conservative count threshold, and give them **low unigram
probabilities** -- high enough to be addressable, low enough that the existing dictionary wins any
ranking contest. Pinning down what "low enough" means is part of the first round-trip experiment,
because the encoder discretizes bigram probability against the unigram's own value.

## Diacritics

Olda types Czech **without diacritics** and lets autocorrect restore them; he types them himself
only when a word does not come out right or is not in the dictionary.

That works because the two paths treat accents differently:

- **Typing folds accents.** The matcher compares `CharUtils::toBaseLowerCase`, which strips a
  combining accent via a `BASE_CHARS` table covering U+0000-U+04FF -- all of Czech
  (`jni/src/utils/char_utils.h:48`). `typing_weighting.cpp:53-64` charges a small cost for the
  mismatch rather than rejecting it, so `zitra` reaches `zítra` as a correction.
- **Prediction lookup does not.** `getWordId` walks the trie on raw code points
  (`v2/patricia_trie_policy.cpp:280`), case-folded at most.

The consequence is good news: whenever autocorrect fires, **the committed word carries its
diacritics**, and the n-gram context is read back from the committed text. So a table keyed on
corpus-native, properly accented Czech is the right key space, and no duplicate folded keys are
needed.

**And folded keys must not be added anyway.** Putting `zitra` in the dictionary as a word would make
the keyboard believe in it, and a word it believes in is a word it stops correcting -- which would
break the very mechanism Olda relies on, in exchange for a prediction. The dictionary must contain
accented forms only.

That turns into a filter the pipeline needs: subtitle text in particular contains Czech written
without diacritics, so **drop any token that is the accent-stripped variant of a more frequent
token**. Without it the wordlist quietly teaches the keyboard to accept unaccented spellings.

Residual risk, accepted: after a word that autocorrect did *not* fix, the context key misses and
there are no predictions. Those are mostly words outside the dictionary, which would have had no
bigrams either, so little is lost. The device test should cover both cases so the size of the
effect is known rather than assumed.

## The design

### Corpus

**OpenSubtitles (cs) + Czech Wikipedia**, Olda's choice. Subtitles carry conversational register,
which is what a phone keyboard meets; Wikipedia balances their oddities (vocatives, profanity, very
short lines) with ordinary written Czech.

Mix **3:1 by token count in favour of subtitles** -- my call, and **fixed**, not tuned: see
*Measurement*.

OpenSubtitles asks for a link to opensubtitles.org in anything published from it; Czech Wikipedia
is CC BY-SA. Neither corpus and no text from them is committed. The pipeline writes attribution
into the dictionary's own header attribute map, so the artefact carries its provenance wherever it
goes, and the same text goes in the pipeline's README.

### Pipeline

On the development machine, in `tools/dict/`, **in Kotlin on the JVM**. There is no Python here and
the last step needs the app's own code anyway, so one toolchain does the whole job and nothing new
has to be installed. Counting Czech bigrams over a large corpus is the memory-hungry part: stream
the input and prune aggressively as you go, or sort on disk; do not hold every pair in a map.

1. **Fetch** -- scripted, into a directory outside the repo, like the gesture data. Olda exports the
   Czech user history from the keyboard's debug screen into the same place, as the evaluation set.
2. **Tokenize and count** unigrams and adjacent pairs. Sentence boundaries end a bigram.
3. **Normalise case:** fold a sentence-initial capital into the lower-case form unless the word also
   appears capitalised mid-sentence often enough to be a proper noun. Drop accent-stripped variants
   as described under *Diacritics*.
4. **Prune per first word, not globally:** keep the top *K* successors of each word (K around 8-16;
   only three are ever shown, and the 4-bit probability cannot separate more). Per-word top-K beats
   a global count threshold for coverage, which is the metric that matters here.
5. **Emit** the combined text file, with a conservative unigram list as described above.
6. **Convert to `.dict` on the PC**, through the repo's own `DictIO.writeBinaryDictionary` driven by
   a Robolectric-backed JVM entry point (`DictionaryTest` is the precedent). Not on the phone: the
   in-app conversion builds a whole `FusionDictionary` in memory and swallows its exceptions, which
   is exactly where a large file fails silently.
7. **Install** by picking the `.dict` in the keyboard's own add-dictionary dialog.

### Measurement

No baseline exists for predictions, unlike swipe.

- **Headline metric: non-empty rate** -- the share of word boundaries where any prediction is
  offered. The complaint is emptiness, so this is the number that says whether the work landed.
- Then **top-1 and top-3 accuracy** of the next word, the same shape of metric used for the swipe
  weight sweep (top-1 0.6200 / top-3 0.8094).
- Measured against the combined file on the PC, so iterating does not need a phone.

**Not against a held-out slice of the same mix.** That would be circular: the ratio sets both
distributions, so a subtitle-heavier table scores better on a subtitle-heavier held-out set by
construction, and the number would say nothing about phone typing.
**The evaluation set is Olda's exported Czech user history**, which he has agreed to for this
purpose and this purpose only. That makes the 3:1 ratio genuinely tunable: it is held out from the
corpora by construction and it is the only text here that represents how he actually types.

Two things the builder should know about that file. It is **not running text** -- it is the
dictionary's own word-and-bigram table, so the evaluation is "for each `(prev, next)` pair he has
actually typed, does the corpus table put `next` in its top 1 / top 3 for `prev`", not a walk
through sentences. And it is biased: the forgetting curve and the `count <= 1` rule mean it holds
what he typed more than once and recently, which flatters common phrases and says nothing about the
tail. Good enough to choose between mixes, not a general accuracy figure.

It stays outside the repo, like the gesture data, and does not go into any built artefact.

### Verification and the pass bar

- **First:** the side-by-side install proven on the phone with a toy dictionary, before the corpus
  work (above).
- **Then:** one instrumented test in the existing suite, in the shape of
  `SwipeContextLookupOnDeviceTest` -- with Czech loaded, ask the facilitator for predictions after
  a handful of common Czech words, assert a non-zero count, report timing. Run through
  `tools/run-device-tests.sh`. This is the only part that touches app code, and it is a new file
  under `app/src/androidTest/`, not an upstream one.
- **The bar for "typing did not get worse" is use, not a harness.** The install is additive and
  reverting is deleting one file, so a week of real typing with that escape hatch is proportionate.
  Building a Czech autocorrect-regression harness would cost as much as the dictionary and is not
  justified by a change this reversible. If typing does degrade, the conservative-wordlist knobs
  above are where to look first.
- Verification runs in **the phone's real bilingual configuration** (`[en_CZ, cs_CZ, de_CZ]`, one
  layout for cs and en). English has bigrams and the prediction path applies **no** locale weighting
  -- `weightForLocale` is used only in `suggest.cpp:93`, never in `Dictionary::getPredictions`. So
  English suggestions may crowd the Czech ones even when the Czech table is working. My call: treat
  that as a result, not a blocker. If it shows up, the locale-weighting fix moves into this work
  from the non-goals, because by then it is this feature looking broken.

## Decided by Olda

- Fix the data, not the ranking (approach 1).
- Corpus: subtitles **and** Wikipedia.
- He types Czech **without diacritics**, relying on autocorrect, and adds them by hand only when a
  word fails or is missing from the dictionary. See *Diacritics* for what follows from it.
- His exported Czech user history may be used **as the evaluation set only**. It is not folded into
  the built dictionary.

## My calls

- Install as a non-`main` type beside the current dictionary; prove it with a toy dictionary first.
- Conservative wordlist with low unigram probabilities.
- 3:1 subtitle-to-Wikipedia mix as the starting point, tuned against the history export.
- Per-word top-K pruning rather than a global threshold.
- Binary conversion on the PC rather than on the phone.
- Non-empty rate as the headline metric; a week of use as the typing-regression bar.
- Locale weighting stays out of scope until the device result says otherwise.
- The artefact is not published; attribution goes in the header attribute map regardless.
- Pipeline in Kotlin under `tools/dict/`; corpora and built dictionaries outside the repo.
- Accented forms only, no folded keys, and accent-stripped variants filtered out of the wordlist.
- Document in English, matching the rest of `docs/`.

## Left to the builder

- Tokenizer details: what counts as a word, how numbers, hyphens and clitics (`-li`, `jsem`) are
  handled.
- The exact K, and the mapping from counts to the `f=` value. **Pin this first:** the fixture uses
  `f=1,2,3` for three bigrams of one word, which reads like a rank rather than a frequency, and
  `BinaryDictEncoderUtils.getBigramFrequency` clamps against the unigram's own frequency. Round-trip
  a small file and read the probabilities back before building anything large.
- Size budget and where it starts to cost keyboard start time.
- Script layout, and how the fetch step records corpus versions.
- The locale tag in the header, and that it matches the enabled Czech subtype.

## Open

Nothing. Both questions revision 2 raised have been answered above.
