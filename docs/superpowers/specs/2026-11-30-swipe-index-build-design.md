# Swipe index build — design

**Status:** design, awaiting Olda's approval. Follows the swipe decoder and its integration (PR #7).

**Revised 2026-11-30**, after the builder check found the first version's central mechanism impossible.
See *Approaches*, which records the withdrawal rather than quietly replacing it.

## Intent

Gesture typing cannot be used until the vocabulary index exists, and building it takes **275 seconds
per dictionary** on Olda's phone. It runs on a daemon thread in a process Android kills often, and a
killed walk starts again from nothing — so on an unlucky device the index may never appear, and
until it does a swipe does nothing at all, indistinguishable from a broken keyboard.

This keeps Android from killing the build while it runs, and makes the states where it has not
happened yet — or cannot happen — visible instead of silent.

**It does not make the build faster, and it does not make it resumable.** Both were the hoped-for
fixes; measurement ruled out the first and the native code ruled out the second. See *Approaches*.

## What the spike measured

On the phone (OnePlus CPH2493, Android 16), against the installed 15 MB Czech dictionary:

| | |
|---|---|
| words in the dictionary | **3 154 785** |
| enumerate every word, nothing else | **72 s** (22 µs/word) |
| the current `getNextWordProperty` walk | 275 s end to end, measured |
| `getNextWordNative` + `getFrequency` | a probability for **47 of 20 000** words — wrong, not just slow |

Four findings follow.

**72 seconds is the floor.** Enumeration alone — one JNI call per word into a reused array, no
property, no probability — costs 22 µs per word, which is the native side traversing the trie from
each token, not call overhead. No change at the call site gets a 3.15-million-word dictionary under
a minute.

**The cheap probability source does not work.** `getFrequency` answers for almost none of the
enumerated entries, so a walk built on it would produce a nearly empty index. Measured, not assumed.

**Per-word cost varies about threefold across trie order.** The first 20 000 words cost 243 µs each
and extrapolate to 767 s, against 275 s actually measured, because words early in trie order are the
common ones with the most ngrams for `getWordProperty` to expand. Anything that estimates remaining
time from a sample of the start will be wrong by a factor of three.

**The walk's position cannot be saved.** Read from
`app/src/main/jni/src/dictionary/structure/v2/patricia_trie_policy.cpp:484`: on `token == 0` the
native side traverses the whole trie to build an in-memory vector of terminal positions, the token is
an **index into that vector**, the vector is cleared when iteration ends, and an out-of-range token
logs `"Given token %d is invalid."` and returns 0. A token saved to disk and handed to a freshly
opened dictionary in a new process therefore finds an empty vector and is rejected. This is what
withdrew the first version of this design.

## Goals

1. A build Android **does not kill while it is running**.
2. A user who swipes before the index exists **learns that it is coming**, once, rather than meeting
   silence.
3. A build that **cannot** succeed — no indexable dictionary, every walk failed, the service refused
   — says so and can be retried, instead of caching emptiness and never trying again.

## Non-goals

- **Resumability.** A resume must re-enumerate from zero and skip, at the measured 22 µs a word: ~55 s
  to skip 80 % of the Czech dictionary, against a 72 s floor and 275 s from scratch. Cheap skipping
  needs `getNextWordNative`, which is `private static native`, so it costs a new public method on
  `BinaryDictionary.java` — a shared upstream file — plus a second on-disk format and the tie-break
  problem below. Turning a rare 275 s into a rare 72–150 s does not pay for that. **Olda dropped it on
  2026-11-30** once the mechanism above was disproven.
- Making the walk faster. The floor is 72 s and the call-site fix does not exist.
- Correcting the keys the finger passed over as a fallback while there is no index — the spec's
  "approach B". It is a feature with its own accuracy question, and it doubles as the baseline that
  says whether the shape decoder earned its keep, so it deserves its own project.
- Changing the vocabulary cap, the decoder, or what counts as an indexable word.
- Indexing anything the user has not installed.
- A progress percentage or estimated time. The threefold cost variation above makes any estimate
  drawn from early progress a lie.

## Anti-goals

Ways this fails even if it technically works:

- **A notification the user cannot explain.** A keyboard that posts a persistent notification saying
  nothing useful is worse than a slow index.
- **A strip that promises a feature which is not coming.** "Preparing gesture typing" shown while
  every dictionary walk has failed is the current silence with a friendlier face.
- **Battery spent on nothing.** A foreground service that outlives the work, or starts when there is
  no work to do.
- **Gesture typing that never arrives because the service is never allowed to start**, which is the
  present failure mode wearing a new hat. This is the one the spike exists to rule out.
- **A build that runs twice at once**, because the service and the existing executor both start one.

## Constraints

- **No `INTERNET` permission, ever** (`CLAUDE.md`). Everything stays on the device.
- New code in `helium314/keyboard/swipe/`; edits to shared upstream files one line each where
  possible, so `git merge upstream/main` stays workable. The manifest and `LatinIME` will need more
  than one line each; nothing else should.
- minSdk 21, targetSdk 37, Kotlin, no new dependencies. The manifest declares **no**
  `FOREGROUND_SERVICE` permission and no service besides `LatinIME` and the spell checker today.
- The native walk cannot run on the JVM, so it stays behind the existing `DictionarySource` seam and
  anything new around it must be testable without it.
- Measure on the device with `adb install` plus `am instrument`. **Never
  `./gradlew connectedAndroidTest`** — it uninstalls the app under test and takes its data directory
  with it.
- The existing unit tests keep passing.

## Approaches

**A. Make the walk cheaper.** Call `getNextWordNative` with a reused array and get the probability
some cheaper way, skipping `getWordProperty` and its six per-word `ArrayList`s. *Rejected by
measurement:* enumeration alone is 72 s, so the ceiling on this is a 3.8× improvement that still
leaves a build over a minute — and the cheap probability source returns nothing for 99.8 % of
entries. A faster walk shortens the window in which a kill is fatal; it does not close it.

**B. Resumable only.** Persist the walk's position and partial result periodically; after a kill,
continue. *Withdrawn:* the position cannot be persisted (see the fourth finding), and the
re-enumerate-and-skip version that remains costs an upstream edit for a bounded gain. Rejected on
2026-11-30; the reasoning is in *Non-goals*.

**C. Foreground service only.** Chosen. Run the walk in a foreground service so Android leaves it
alone. A kill — low memory, a crash, the user force-stopping the keyboard — still loses all 275
seconds, and with no resume that loss is total; the service is what makes it uncommon, and the
failure states in goal 3 are what make it visible when it happens anyway.

**D. Both.** Chosen on 2026-11-30, then **withdrawn the same day** when the builder check found that
the resumable half rests on a token that does not survive the process. Recorded here because the
first version of this document argued for it, and because the reason it failed — a mechanism asserted
from the Java signature without reading the native implementation — is the kind of mistake worth
leaving visible.

**E. Ship a prebuilt index.** *Rejected:* it would not cover the dictionaries the user installed,
which is the whole source of the vocabulary, and the spec already rejected shipping a word list on
licensing grounds.

**Olda chose C on 2026-11-30.**

## The design

### Running where Android will not kill it

A **foreground service**, not `WorkManager`: the user is waiting on a feature they have just turned
on, and a deferrable job may sit idle for hours.

Whether this works at all on Olda's phone is the open risk, so **the implementation plan opens with a
spike that starts an empty foreground service from the IME and reports what happened** — on this
device, at this target level, from a keyboard with no activity in the foreground. Everything below is
contingent on that spike; if the service cannot be started, the build falls back to today's daemon
thread and the rest of this design — the states and the strip — still stands on its own.

Platform edges the builder has to settle, each of which can reproduce the present failure in a new
form:

- **Which service type and permission.** `FOREGROUND_SERVICE` plus a typed permission is required
  from API 34, and from API 35 the `dataSync` type is capped to a few hours of runtime a day and
  Android steers new code towards user-initiated jobs instead. Which type a 5-minute on-device index
  build legitimately is, under targetSdk 37, is the spike's second question.
- **Background-start restrictions from API 31.** The service is started **when the keyboard becomes
  visible**, not from `LatinIME.onCreate`, so the app is in a state allowed to start one. Whether an
  IME showing its window counts as that state is the spike's first question.
- **The notification may be invisible.** `POST_NOTIFICATIONS` is a runtime grant from API 33 and an
  IME has no activity to ask from — only `SettingsActivity` can, which the user may never open. The
  service still runs without it; what the user sees is nothing. The builder decides whether settings
  asks, and the design does not depend on the notification being seen.
- **The service stops itself** when the walk finishes or when there is nothing to do, so it never
  outlives the work.
- **One build at a time.** The service and `SwipeIndexService`'s existing single-thread executor must
  not both start a walk. Whichever owns the work, the other defers to it.

### Build state, and what the user is told

Today the index is either present or `null`, and `null` is made to mean four different things: not
started, running, finished with nothing, and every dictionary failed. The third and fourth are the
ones that strand the feature — the integration review already found a failed walk being cached as an
empty index under the real fingerprint, so nothing ever retried.

The build therefore has **named states** rather than a nullable index: nothing to index, preparing,
ready, and failed. Two rules follow from the anti-goals:

- **Only "preparing" promises anything.** The strip says gesture typing is being prepared when a
  gesture arrives in that state, once per session — not a toast, not a dialog, not per swipe, and no
  percentage or estimate, for the reason in the non-goals.
- **"Failed" is retried, not cached.** A build where every dictionary walk failed writes no cache, so
  the next start tries again; a gesture in that state is met with silence, which is honest, and not
  with a promise.

Per-dictionary rank normalisation stays as it is: priors are normalised within each dictionary and
only then merged and capped, because raw probabilities are not comparable between dictionaries and a
single global cap would let one language crowd out another.

### One correctness fix carried along

`IndexBuilder.BoundedTop` breaks ties by heap order, and the Czech dictionary has only **253 distinct
probability values across 3.15 million words** — so the cut at the 100 000-word cap is almost entirely
ties, and which equally-probable words survive depends on heap internals rather than on anything
about the words. Two builds of the same dictionary can keep different vocabularies.

The tie-break becomes explicit — probability, then the word itself — so a build is reproducible. This
is unrelated to the service; it is here because it is one comparator and a test, and because leaving
a measured cap resting on heap layout is wrong on its own terms. **It changes which words survive at
the cap**, so the recall figure must be re-measured afterwards; that is one `am instrument` command
against the fixture already on the phone.

## What's left to the builder

- **The spike's shape**: what it starts, what it logs, and what result means "go ahead".
- **Which service type and permission**, from what the spike finds.
- **The state type and where it lives** — whether it replaces the nullable index in `SwipeTyping` or
  sits beside it.
- **Where the "preparing" message appears** in the strip, and how it gives way to real suggestions.
- **The notification's wording and channel**, and whether `SettingsActivity` asks for the grant.
- Whether the service and the existing single-thread executor in `SwipeIndexService` become one path
  or stay two.
