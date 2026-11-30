# Swipe index build — design

**Status:** design, awaiting Olda's approval. Follows the swipe decoder and its integration (PR #7).

## Intent

Gesture typing cannot be used until the vocabulary index exists, and building it takes **275 seconds
per dictionary** on Olda's phone. It runs on a daemon thread in a process Android kills often, and a
killed walk starts again from nothing — so on an unlucky device the index may never appear, and
until it does a swipe does nothing at all, indistinguishable from a broken keyboard.

This makes the build survive being killed, keeps Android from killing it while it runs, and tells
the user it is coming.

**It does not make the build faster.** That was the hoped-for fix and a spike ruled it out; see
*Approaches*.

## What the spike measured

On the phone (OnePlus CPH2493, Android 16), against the installed 15 MB Czech dictionary:

| | |
|---|---|
| words in the dictionary | **3 154 785** |
| enumerate every word, nothing else | **72 s** (22 µs/word) |
| the current `getNextWordProperty` walk | 275 s end to end, measured |
| `getNextWordNative` + `getFrequency` | a probability for **47 of 20 000** words — wrong, not just slow |

Three findings follow.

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

## Goals

1. A build that **survives the process being killed**: it resumes where it stopped, not from zero.
2. A build Android **does not kill while it is running**.
3. A user who swipes before the index exists **learns that it is coming**, once, rather than meeting
   silence.
4. A resumed build produces **the same index** an uninterrupted one would.

## Non-goals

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
- **A checkpoint that makes the normal build noticeably slower.** Writing ~2 MB too often turns a
  275-second build into a longer one.
- **A resumed index that differs from an uninterrupted one.** Silent divergence in what is swipeable,
  depending on whether the phone happened to kill the process.
- **A stale checkpoint.** Resuming against a dictionary that has changed would index words the user
  has removed.
- **Battery spent on nothing.** A foreground service that outlives the work, or starts when there is
  no work to do.
- **Gesture typing that never arrives because the service is never allowed to start**, which is the
  present failure mode wearing a new hat.

## Constraints

- **No `INTERNET` permission, ever** (`CLAUDE.md`). Everything stays on the device.
- New code in `helium314/keyboard/swipe/`; edits to shared upstream files one line each where
  possible, so `git merge upstream/main` stays workable.
- minSdk 21, Kotlin, no new dependencies.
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
continue. *Survives kills, but* a build interrupted repeatedly takes many sessions of wall-clock
time to finish, and nothing stops the interruptions.

**C. Foreground service only.** Run the walk in a foreground service so Android leaves it alone.
*Completes in one go, but* a kill — low memory, a crash, the user force-stopping the keyboard — still
loses all 275 seconds.

**D. Both.** Chosen. The service makes the common case complete once; resumability makes the
uncommon case cost seconds rather than everything. Neither alone gives both properties, and they
share almost no code, so doing both costs little more than doing either.

**E. Ship a prebuilt index.** *Rejected:* it would not cover the dictionaries the user installed,
which is the whole source of the vocabulary, and the spec already rejected shipping a word list on
licensing grounds.

**Olda chose D on 2026-11-30.**

## The design

### Checkpointing

The walk's position is a single `int` — the `token` that `getNextWordNative` returns and accepts.
The rest of the state is the bounded top-N heap, which is the same data the finished index is, and
that serialises to 2.2 MB at the shipped cap of 100 000.

A checkpoint therefore holds: the **dictionary fingerprint** the build is for, which dictionaries are
finished and their results, the dictionary in progress, its `token`, and its heap so far. It is
written in the index's own format rather than a second one.

**Why a resumed build matches an uninterrupted one:** the collector keeps the top N of everything it
has been shown, and the top N of a stream does not depend on where the stream was paused. Pausing
after word *k* and resuming at *k+1* visits the same words in the same order with the same
collector state.

**The fingerprint guards it.** A checkpoint whose fingerprint does not match the dictionaries now
installed is discarded, not resumed — the same rule the finished index already follows, and the
reason a changed dictionary cannot leave removed words swipeable.

Per-dictionary rank normalisation stays as it is: priors are normalised within each dictionary and
only then merged and capped, because raw probabilities are not comparable between dictionaries and a
single global cap would let one language crowd out another.

### Running where Android will not kill it

A **foreground service**, not `WorkManager`: the user is waiting on a feature they have just turned
on, and a deferrable job may sit idle for hours.

This has real platform edges the builder has to handle, and getting them wrong reproduces the
current failure in a new form:

- a notification channel on API 26+, and a notification whose text says what is happening;
- a `foregroundServiceType` and its matching permission on API 34+, where `dataSync` is the fitting
  type;
- background-start restrictions on API 31+, so the service is started **when the keyboard becomes
  visible**, not from `LatinIME.onCreate`;
- the service stops itself when the walk finishes or when there is nothing to do, so it never
  outlives the work.

### Telling the user

Once per session, the first time a gesture is made while there is no index, the suggestion strip
says that gesture typing is being prepared. Not a toast, not a dialog, and not repeated per swipe.
No percentage and no estimate, for the reason in the non-goals.

## What's left to the builder

- **The checkpoint interval.** Trade work-lost against I/O, and measure it against the anti-goal that
  the normal build must not get noticeably slower. A first guess of every few hundred thousand words
  puts the loss at seconds and the writes in the low tens.
- **The checkpoint's exact layout**, given the properties above.
- **Where the "preparing" message appears** in the strip, and how it gives way to real suggestions.
- **The notification's wording and channel**, and the per-API-level service plumbing.
- Whether the service and the existing single-thread executor in `SwipeIndexService` become one path
  or stay two.
