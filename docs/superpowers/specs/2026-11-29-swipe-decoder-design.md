# Swipe decoder — design

**Status:** Phase 3 engine work. Olda chose shape matching over the cheap reuse of the native
correction search, knowing it is weeks rather than days. Everything below is mine unless it quotes
the spec.

**Spec:** "Keyboard fork – feature specs" (Claude Doc `BK8R52dT3yELmGTTkgpzb6`), **Swipe typing**.
Its recorded decision is: *"build a `SwipeEngine` interface with the closed library as engine 1.
Prototype FUTO Swipe's encoder with a Czech and English word list as engine 2, and evaluate
HeliBoard's open library when it ships."* This design keeps the interface and replaces engine 2
with a decoder of our own, for a reason the spec could not have known (see *Vocabulary*).

## Intent

Swipe typing that works without a proprietary binary. Today the only engine that decodes gestures
for these dictionaries is Google's `libjni_latinimegoogle.so`, which cannot be redistributed and
has to be sideloaded by hand. A decoder of our own makes the keyboard whole on its own terms — the
same reason this fork exists.

## Goals

1. Swiping a word inserts it, with the gesture trail and floating preview HeliBoard already draws.
2. Czech and English from one vocabulary, no language switching mid-sentence, with diacritics for
   free: swiping c-e-s-k-y gives `česky`, because accented letters decode from their base key.
3. Three candidates in the strip, the best inserted, the alternatives tappable.
4. It runs with no native library beyond the one the app already ships — gesture typing becomes
   available without the Google blob.
5. Quality is **measured, not asserted**, against Olda's own recorded swipes.

## Non-goals

- Beating Google's library on day one. The spec's own top risk is *"No open swipe engine handles
  Czech well"*.
- A neural model or reranker. That is Phase 4, and this must not pre-empt it.
- Multi-word gestures, gesture punctuation, or swipe-to-correct.
- Replacing the closed library where the user has supplied one. It stays engine 1 and keeps
  priority, so nothing regresses for a user who has it.

## Anti-goals

Failures even if the thing technically works:

- **A pause between lifting the finger and seeing a word.** The spec's budget is **< 50 ms**. A
  decoder that is accurate and slow is not usable.
- **Memory that pushes the app over its budget.** The spec allows **< 30 MB** added by the engine,
  and the whole app must stay under 60 MB.
- **A keyboard that crashes or hangs on an odd gesture** — a single tap, a scribble, a path off
  the edge, a gesture during a layout switch.
- **Learning from gestures into the personal dictionary before the engine is good.** Early wrong
  words would poison the dictionary the expander and predictions share.

## Constraints

- **No `INTERNET` permission, ever** (`CLAUDE.md`). Vocabulary and model stay on the device.
- **New code in its own module**, `helium314/keyboard/swipe/`, so `git merge upstream/main` stays
  mergeable. Upstream edits are registration only.
- minSdk 21, Kotlin, no new dependencies.
- The decoder runs on a background thread; the gesture UI must not wait on it except at finger
  lift.

## Vocabulary — the thing that changes the plan

The spec assumed a Czech and English **word list** would have to be sourced and shipped.
`BinaryDictionary.getNextWordProperty(token)` (`com/android/inputmethod/latin/BinaryDictionary.java:423`,
over `getNextWordNative`) iterates a dictionary word by word with its probability. So the decoder
builds its vocabulary **from the dictionaries the user already installed**:

- no download, no bundled asset, no licensing question;
- Czech arrives the moment that `.dict` is imported, with the same words the suggestion strip uses;
- the personal dictionary is in scope too, so names the user types are swipeable.

That is strictly better than a shipped word list and it removes the spec's "source a wordlist"
step entirely.

**It has to be bounded.** The experimental Czech dictionary is 16 MB of binary; enumerating
everything could mean a million words, and an index of that is tens of megabytes. The vocabulary
is therefore capped at the **N most probable words per dictionary**, N chosen against the 30 MB
budget and measured — the first number to establish, not to guess.

**The cap bounds memory, not build time.** `getNextWordProperty` walks the trie in trie order, not
probability order, so finding the most probable N means enumerating everything regardless; each
step is two JNI calls and a full `WordProperty`, and upstream marks its own enumeration loop as
too slow for the UI thread. So the index is built once in the background and **persisted to disk**,
not rebuilt per session — an IME process is killed often, and seconds of rebuild on every cold
start would mean swipe typing is mostly the fallback in daily use.

**What is indexed is key *indices*, not key centres.** Centres are geometry: rotation, one-handed
mode, split, keyboard height and the number-row toggle would each invalidate a centre-based index.
Indices survive all of those, and the per-layout centres are derived from them cheaply at decode
time. The persisted index is invalidated by a change of dictionaries or layout *identity*, not by
geometry.

**Scope for v1: the main dictionaries only.** The personal and user-history dictionaries are
`ExpandableBinaryDictionary`, not `.dict` files, and reaching any of them through
`DictionaryFacilitator` needs accessors on shared upstream classes — `dictionaryGroups` is private,
and `ReadOnlyBinaryDictionary` does not expose its `BinaryDictionary`. Opening our own
`BinaryDictionary` over the dictionary files, the way the existing gesture-data screen already
does, needs no upstream edit at all but cannot see those two. Given the choice between a goal and
`CLAUDE.md`'s mergeability rule, the goal yields: **swiping will not find names you have only ever
typed.** Adding them later is one accessor and a ruling, and should be its own decision.

**Cross-language priors are normalised per dictionary at index time.** `WordProperty.probability`
is normalised within its own dictionary, so Czech and English numbers are not comparable as they
stand and one language would swamp the other at every word length. Each dictionary's words are
therefore rank-normalised into a common 0..1 prior as the index is built, rather than feeding the
engine HeliBoard's live per-locale confidences — which would couple the decoder to a shared
upstream class for a gain that tuning can reach anyway.

## Approaches

**A. Shape matching over a key-centre path, SHARK²-style. (Chosen.)** For every candidate word,
build the ideal path through its keys' centres; score the user's sampled path against it on two
channels — *location* (how near the path passes the right keys) and *shape* (the normalised form
of the stroke, so a big sloppy swipe and a small tidy one of the same word score alike) — and
combine that with the word's probability from the dictionary. Pruning by first key, last key and
length keeps the candidate set small enough for the 50 ms budget. Well-trodden, explainable, and
every part of it is testable without a device.

**B. Reuse the native correction search** (path → letters → treat as typed). Days instead of
weeks, and it needs no vocabulary at all. Rejected *as the destination* because it has no shape
channel, so it leans entirely on guessing the intended keys; kept as the **fallback** when the
vocabulary index is not ready yet, since its extraction stage is a part of A anyway.

**C. Port FlorisBoard's statistical classifier (Apache-2.0).** The spec calls it weaker and
needing a port, and FlorisBoard plans to replace it. No.

**D. Wait for HeliBoard's NLnet-funded open library.** Zero work, unknown date and unknown Czech
quality; its volunteer data collection ends 30 November 2026. Worth re-checking before the
tuning work starts, because if it lands and handles Czech, A's tuning is the part that was wasted.

## The design

### The interface

`SwipeEngine` — `fun decode(gesture: SwipeGesture, keyboard: Keyboard, max: Int): List<SwipeCandidate>`,
with `SwipeGesture` holding the sampled points and times from the existing `InputPointers`.
Engine 1 is the native library when present; engine 2 is this decoder. Selection is explicit and
visible in settings, so a bad engine can be swapped out without a rebuild.

### The pipeline

It runs on **every batch update, not only at finger lift**. The spec promises "the top candidate
floats above the trail before the finger lifts", and upstream already decodes repeatedly during a
gesture (`InputLogicHandler.updateBatchInput`, on its own thread). So the **< 50 ms budget is per
decode**, not end-to-end at lift, and pruning has to be hard enough to hold that while the finger
is still moving. The harness reports per-decode time for that reason.

1. **Sample** the raw path to a fixed number of points, resampled by arc length so speed does not
   change the shape.
2. **Index** the vocabulary once per layout: for each word, the sequence of key centres its
   letters map to, with accented letters mapping to their base key so Czech decodes from the
   unaccented path.
3. **Prune** candidates: the first and last sampled points name a small set of plausible first and
   last keys; a word whose length is implausible for the path's length is dropped.
4. **Score** each survivor: location channel, shape channel, and the language prior, combined with
   weights that are **parameters, not constants** — they are what tuning moves.
5. **Return** the top three.

### Where it plugs in

`Suggest.getSuggestedWordsForBatchInput` is the one place gesture suggestions are produced, and it
routes to the engine. Everything else — the trail, the floating preview, the batch-input plumbing,
the suggestion strip — already exists and is untouched.

**The upstream footprint is larger than "two registration edits", and saying otherwise was wrong.**
`JniUtils.sHaveGestureLib` gates gesture typing in about eight places, including
`SettingsContainer`, which removes the whole gesture settings tree when the library is absent — so
without it there would be nowhere to select an engine at all. The honest shape is a single new
predicate, "gesture decoding is available", replacing `sHaveGestureLib` at the sites that gate
*user-facing availability* (settings visibility, the correction and gesture screens, the welcome
wizard, `SettingsValues.mGestureInputEnabled`), while the sites that gate the **NLnet gesture-data
gathering and upload** keep asking for `sHaveGestureLib`, because that project collects data about
the closed library specifically. Six to eight small edits in shared files, each one line. That is
more than `CLAUDE.md` likes, and it is the price of making gesture typing available without a
proprietary blob; there is no smaller version.

Candidates must also carry a non-null `sourceDict`: the batch path capitalises through
`wordInfo.sourceDict.mLocale`, and their scores have to sit on the same scale the path's
`SUPPRESS_SUGGEST_THRESHOLD` expects, or good words are silently dropped.

### Measurement

HeliBoard's own gesture data gathering records real swipes with the word they produced. That is
the test set, and it is Olda's own hand, which is what the spec asks for. The harness replays a
recorded set through the decoder and reports top-1, top-3, time per decode and index size, against
the spec's targets: **≥ 90 % top-1, ≥ 97 % top-3, < 50 ms, < 30 MB**. The first run establishes a
baseline; every tuning change is judged against it.

**Recording is itself gated behind the proprietary library**, which is the plan's one real
dependency on it: `GestureDataGathering` and the whole gesture settings tree are hidden without
`sHaveGestureLib`. **Olda's decision (2026-11-29): sideload the library** rather than have the
gate relaxed in code first. That gives clean labels through the *active* mode — the keyboard shows
a word, he swipes it — rather than the background mode, whose label is whatever engine produced the
word and would be circular once that engine is ours. It also makes the closed library available as
engine 1 to compare against, and gives him working swipe typing while this is built.

The set needs to be **a few hundred swipes across Czech and English**, not a few dozen: at 40
samples, a 90 % figure moves by several points on one mistake. The exact size and split is the
first thing the harness reports on, so the number is known rather than assumed.

**The harness owns its data.** `GestureDataGathering` is marked for deletion once the NLnet project
ends — within weeks — so the harness reads a **frozen export** of the recorded set, not the live
database and not the gathering classes. That keeps it a plain JVM test that survives
`git merge upstream/main`, and makes the export the system of record.

**The accuracy gate is measured on raw engine output.** What the strip finally inserts can
legitimately differ: the batch path drops candidates below its suppression threshold, capitalises
through the source dictionary's locale, and can replace the top candidate with an ngram next-word
suggestion. Tuning is judged on the engine; the end-to-end behaviour is judged on the phone.

**Nothing is learned from a gesture** until the baseline is good enough that Olda says so. Until
then the decoder reads the dictionary and never writes to it.

## Risks

| Risk | What we do about it |
|---|---|
| Accuracy for Czech is poor — the spec's top risk | Measure first, tune the weights against the recorded set, and keep the closed library usable as engine 1 so there is always a working option |
| The vocabulary index does not fit the budget | The cap is a measured parameter; fall back to approach B while the index loads or if it cannot fit |
| 50 ms is missed | Pruning is where this is won or lost; it is the first thing profiled, before any tuning of accuracy |
| The open NLnet library lands and makes this redundant | Re-check before tuning starts; the `SwipeEngine` interface means adopting it costs an implementation, not a rewrite |
| A gesture crashes the keyboard | Every entry point wrapped as the expander's are, after what the placeholder regex did |

## What's left to the builder

The resampling count, the pruning thresholds, the scoring weights and the vocabulary cap are all
parameters with sensible starting values and a harness to move them against. The builder picks the
starting values; the measurements, not the builder, decide the final ones.
