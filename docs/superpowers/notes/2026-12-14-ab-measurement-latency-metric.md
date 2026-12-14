# The A/B measurement, and the latency metric it was being judged by

2026-12-14. First run of the native gesture policy's A/B suite through
`tools/run-device-tests.sh`, on the OnePlus CPH2493 (Android 16, sdk 36), over the 850 labelled
gestures of `tactus-gesture-data/2026-11-29-swipe-decoder/device-cs` after 150 warm-up records.
Native library built optimised, not `-O0`.

The numbers below are copied off the phone rather than retyped from memory. The run that produced
them is the third of the day; the first measured nothing and the second used the old latency metric.

## The headline is not a number, it is that the metric was wrong

The latency test summed every dictionary's decode time and asserted that, and said in a comment that
the sum was "what a swipe on this phone really waits for". It is not.

`dictionary.cpp:42` builds `mGestureSuggest` inside *each* `Dictionary`, so gesture decoding happens
per dictionary. `DictionaryFacilitatorImpl.getSuggestionResults` hands each locale's
`DictionaryGroup` to its own thread and joins them on a `CountDownLatch`. This phone runs `cs` and
`en-US`, two locales, so the two beams decode **concurrently**. Only dictionary *types* within one
locale run in sequence. The wait is therefore the sum inside a locale group and the maximum across
groups — which is what the test now computes and asserts.

| | p50 | p95 | max |
|---|---|---|---|
| slowest locale group — the wait | 10.8 ms | **22.6 ms** | 38.7 ms |
| every dictionary summed in sequence | 19.8 ms | 41.0 ms | — |

Against the spec's 50 ms budget that is **27 ms of headroom, not 9**, and the slowest single gesture
now fits where the summed 64 ms did not. Every latency decision taken against the old figure was
correspondingly more pessimistic than the phone.

It does not rescue `CT_OMISSION`: its p95 of 240 ms was measured the same way, so it roughly halves,
to about 120 ms — still twice the budget. See `2026-12-14-ct-omission-latency.md`.

Per beam: `cs/main_user.dict` p50 10.4 ms / p95 22.3 ms, `en-US/main.dict` p50 9.2 ms / p95 18.9 ms.
A deliberate scribble of 240 points decodes in 80 ms against a 500 ms bound, so the beam does not
widen without limit.

## Accuracy: unchanged, and still well behind the Kotlin engine

| engine | top-1 (95% CI) | top-3 (95% CI) |
|---|---|---|
| native policy | 0.427 ± 0.033 | 0.564 ± 0.033 |
| Kotlin engine | 0.481 ± 0.034 | **0.824 ± 0.026** |

Answered at all: policy 850, Kotlin 847. Candidates returned per gesture: median 12, max 31.

Where the target sits in the policy's list: top-1 0.427, top-3 0.564, top-10 0.619, top-30 0.631,
anywhere 0.631. **`anywhere` sits barely above top-3, so the beam is not holding the word** — a
longer suggestion strip cannot help. By target length:

| length | gestures | anywhere | top-3 |
|---|---|---|---|
| 2-3 | 19 | 0.895 ± 0.138 | 0.579 ± 0.222 |
| 4-5 | 117 | 0.726 ± 0.081 | 0.547 ± 0.090 |
| 6-7 | 255 | 0.671 ± 0.058 | 0.596 ± 0.060 |
| 8-9 | 270 | 0.641 ± 0.057 | 0.600 ± 0.058 |
| 10+ | 189 | 0.476 ± 0.071 | 0.476 ± 0.071 |

At 10+ characters `anywhere` equals top-3, which is the collapse `CT_OMISSION` was built for.

These figures **reproduce the earlier measurement exactly** — 0.631 anywhere, 0.564 top-3, 0.895 at
2-3 against 0.476 at 10+ are the same values recorded in `gesture_omission.h`'s KDoc. Nothing about
the decoder's accuracy has moved; this run is the first that produced a report which survived.

## Vocabulary is not the limit

Of 850 targets, 847 distinct. Both vocabularies hold **1.000 ± 0.000** of them: the engine index
(21034 words) and the policy's tries, in exact spelling and in any case form. Nothing lies beyond
the policy's vocabulary, 0 of 847. The negative control passes, 6 of 6 nonsense strings absent.

So the loss is in the search, not in what the decoder knows. The policy line is only a ceiling: a
word the trie holds need not be reachable.

## Against the spec

The spec wants top-1 >= 90 %, top-3 >= 97 %, finger-lift to word < 50 ms, engine memory < 30 MB.
Latency passes. Both accuracy targets are far off, for both engines. Memory was not measured here.

Worth repeating because it keeps being forgotten: the spec defines its gate **on Olda's own swipes**,
recorded with HeliBoard's gesture data gathering. That has still never been done. Every figure above
is from HeliBoard Gesture Data Project recordings, so it says how the decoder does on other people's
strokes.

## Caveats on these specific numbers

- The Czech dictionary reports as `cs/main_user.dict`, where the November run had a hand-added
  `main_<id>.dict`. The 1.000 ceiling says coverage is fine, but whether it is the *same* vocabulary
  as November cannot be told from the report. The earlier one was destroyed by the uninstall this
  morning and re-added by hand afterwards.
- The on-device `ab-report.txt` is **appended to, not replaced**, so a pulled copy can hold several
  runs' sections interleaved. The accuracy figures of today's second and third runs are identical,
  which is why the mixture is harmless here, but a future reader should check which block is which.
  Clearing the file before a run would remove the ambiguity.

## What this says to do next

Not "make it faster" — the budget passes, and the gap is recall. The 27 ms of real headroom is what
buys the next accuracy attempt, which the old metric made look unaffordable.

Before optimising anything, profile. The beam has never been profiled, so where its time goes is
unknown; `simpleperf` on the instrumented build would say. Two candidates to confirm or refute there:
the uniform fan-out of `MAX_ALIGNMENT_CANDIDATES = 3` placements per letter regardless of how
unambiguous the placement is, which could be made adaptive, and the repeated
`alignLetterCandidates` work across siblings sharing an input index, which could be memoised on
(input index, key index). Both buy time without paying recall, which matters when top-3 is 0.564
against a 0.97 target.

## The beam, profiled

2026-12-14, later the same day. `simpleperf record --app cz.olda.keyboard.debug -g -f 1000` over a
full run of the A/B class on the optimised native library: 26,265 samples, none lost.

Profiling an unrooted phone needs the package to be debuggable or `profileable`, and a debuggable
build carries a `-O0` native library measuring about 15x slower, so it would profile the compiler
rather than the decoder. Hence `app/src/instrumented/AndroidManifest.xml`, a one-tag overlay adding
`<profileable android:shell="true" />` to the instrumented variant only. The shipping variants do not
carry it; verified absent from the optimized packaged manifest.

Where the cycles go, by shared object: **85.2 % in `libjni_latinime.so`**, 5.0 % libart, 4.0 % JIT
cache, 3.9 % libc. Within the library:

| share | symbol |
|---|---|
| **69.9 %** | `ProximityInfoState::getProbability(int, int)` |
| 7.8 % | `GestureWeighting::getMatchedCost(...)` |
| 3.3 % | `GestureDominance::admit(...)` |
| 2.1 % | `DicNodePriorityQueue` sift-down |
| 1.4 % | `Suggest::expandCurrentDicNodes` |

So about **59 % of all CPU is one function**, and it is this:

```cpp
float ProximityInfoState::getProbability(const int index, const int keyIndex) const {
    std::unordered_map<int, float>::const_iterator it = mCharProbabilities[index].find(keyIndex);
    ...
}
```

A hash lookup per (frame, key). `mCharProbabilities` is
`std::vector<std::unordered_map<int, float>>` (`proximity_info_state.h:219`), so every probe hashes
an int and chases a pointer, and the beam probes constantly: `getMatchedCost` at 7.8 % is its caller.

This refutes one of the two guesses recorded above and sharpens the other. The uniform fan-out is
not itself the cost; the cost is the lookups inside it. Memoising repeated work is the right
direction, but the cheaper fix comes first: `keyIndex` is bounded by the key count of the layout,
a few dozen, so each frame's map could be a dense array indexed by key, with no hashing and no
pointer chasing. One wrinkle to handle: `mCharProbabilities[frame][NOT_AN_INDEX]` holds the
probability of *skipping* the frame, which a key-indexed array needs a separate slot for.

The structure is contained, which is what makes this tractable: it is filled in one place through
`ProximityInfoStateUtils` and read through this single accessor, whose gesture callers are
`gesture_weighting.cpp:53` and `:118` plus the lambda in `gesture_alignment.h`.

Not attempted here, and not costed. What the profile establishes is only where the time is.

## The bundled dictionary does not survive an install

Found while profiling, and it invalidates any A/B run taken right after an install. After
`adb install -r`, the app saw only `cs/main_user.dict` -- the hand-added Czech one, which is user
data in `filesDir/dicts` and is never re-extracted. The bundled `en-US/main.dict` was gone, so the
latency test failed its `>= 2 dictionaries` precondition and the other tests measured against half
the vocabulary.

A full 30-second run did not bring it back, so this is not extraction lag. The reading that fits all
of it: the bundled dictionary is re-extracted from assets only when the IME actually runs, which a
headless instrumentation run never does. It also explains the day's first run, which measured
nothing at all on a freshly installed app with an empty `filesDir/dicts`.

**So an A/B run needs the keyboard to have run once since the last install.** The runs that produced
the figures above qualified only because Olda had been using the phone in between. Until the wrapper
handles this itself, check `dictionaries live: 2` in the report before believing any number from it.

Not verified, and worth verifying before it is relied on: no run has yet been made that starts the
IME deliberately and then measures.

## The dense probability grid

Acting on the profile above. `ProximityInfoState::getProbability` was 69.9 % of the library's cycles
and its whole body was `std::unordered_map<int, float>::find`.

**A mirror, not a replacement.** `ProximityInfoStateUtils` fills these maps, rescales every entry
through `-logf`, erases the ones below `MIN_PROBABILITY`, and a few of its loops iterate the present
entries. Rewriting all of that is a much larger change in an upstream file for no further gain, since
the hot path is the read and not the writes. So `mCharProbabilityGrid` is built once the maps are
final and the maps stay authoritative. One row of `keyCount + 1` floats per sampled point: slot k is
key k, the last slot is the `NOT_AN_INDEX` entry (the probability of skipping that point, which the
utils write as a real entry), and anything absent holds `MAX_VALUE_FOR_WEIGHTING` — which is what the
accessor already returned for a miss, so a miss costs no branch of its own.

Three steps, each measured with `simpleperf` over the same class on the same fixtures with the same
single dictionary:

| step | total cycles | in the library | in `getProbability` |
|---|---|---|---|
| before | 59.4 G | 50.6 G | 35.4 G |
| dense grid | 38.5 G | 25.7 G | 6.8 G |
| whole accessor marked inline | 37.3 G | 24.4 G | 6.1 G |
| fast path inline, map fallback out of line | **31.8 G** | **19.4 G** | inlined, no symbol of its own |

Native work fell to **2.6x fewer cycles**, the process as a whole to 1.87x.

The order of those steps is the lesson. Marking the whole accessor inline did nothing measurable
(6.8 G to 6.1 G, inside the noise of two recordings of unequal length): with the map fallback in the
body the compiler kept emitting an out-of-line copy and calling it, and the profile still showed the
symbol at 24.8 % with 6.2 % in `@plt` beside it. Only splitting it — a few lines of arithmetic and a
load in the header, the map lookup left in the .cpp — got it inlined. After that it has no symbol at
all and `GestureWeighting::getMatchedCost`, which absorbed it, is top at 40.3 %.

**Equivalence.** Five runs, before the change and after each step, all report policy top-1 0.449 and
top-3 0.572 over the 850 gestures. The grid is a cache and provably behaves like one.

### Wall clock, after the fact

The scribble test reports one decode of a 240-point path, and comparing it within the
one-dictionary configuration turns out to be the cleanest number of the day:

| build | scribble decode |
|---|---|
| before | **52 ms** |
| dense grid | 22 ms, then 19 ms |
| whole accessor inline | 18 ms |
| fast path inline | **10 ms**, twice |

5.2x, wall clock, reproduced. The 2-dictionary runs all read 74 ms, consistently, for the same test.

And a second equivalence check that is stronger than the ranking figures: candidates returned per
gesture is median 5, max 17 in every one-dictionary run, before the change and after each step. The
beam returns the same candidates in the same order; it just gets there faster. (The median 12 / max
31 seen elsewhere in this file belongs to the two-dictionary configuration.)

**What is not established.** These are total cycles over a whole test class, not the spec's p95 for
one decode. The recordings differed in length, and all of them ran with one dictionary rather than
two, because the bundled `en-US/main.dict` had not been re-extracted (see above), so the latency test
failed its precondition every time and never produced a figure. **The 22.6 ms p95 from earlier in the
day has no post-change counterpart yet.** The next run made with both dictionaries live is the one to
compare against it.

### The bundled dictionary did not come back

Recorded so the next attempt does not start where this one did. Since an install cycle around 18:40
on 2026-12-14, `en-US/main.dict` has not been present in `filesDir/dicts`, and every run since has
measured against the Czech dictionary alone.

Things tried that did **not** bring it back:

- Reinstalling the app, repeatedly, with `adb install -r`.
- Running a full 30-second instrumentation rather than a single test, in case extraction lagged.
- Focusing a text field so the IME actually ran, which is what "the keyboard must run once since the
  last install" predicted. It did not help, so that reading is wrong.

What is known: `filesDir/dicts` is shared by every variant of the package, so an hour of ordinary
typing on the optimized build did not restore it either. The Czech `main_user.dict` persists
throughout, being user data that is never re-extracted.

### Found it, in the code rather than on the phone

`AppUpgrade.kt:91`, reached from `App.kt:37` whenever the stored `PREF_VERSION_CODE` differs from
the build's:

    // clear extracted dictionaries, in case updated version contains newer ones
    DictionaryInfoUtils.getCacheDirectories(context).forEach {
        for (file in it.listFiles()!!) {
            if (!file.name.endsWith(DictionaryInfoUtils.USER_DICTIONARY_SUFFIX))
                file.delete()
        }
    }

Every change of `versionCode` deletes every extracted dictionary except the ones ending in
`user.dict`. That is exactly what was seen: `cs/main_user.dict` survived every install,
`en-US/main.dict` did not. Re-extraction happens only in `DictionaryFactory.getMainDictsForLocale`,
which pulls a bundled dictionary out of the assets for one locale at a time, so it needs the app to
build a dictionary group for English.

**`versionCode` here is derived from the commit count, so every commit wipes the extracted English
dictionary at the next install.** The two-dictionary runs earlier in the day sat between installs of
the same commit, so no upgrade ran and nothing was cleared; the loss arrived with the first commit
after them. Any future A/B session should expect this, not be surprised by it.

What is still unresolved: if English is an enabled or secondary locale and the IME ran, the
dictionary should have come back, and it did not. So either English is not currently among the
locales, or the keyboard was not building dictionary groups at that moment. One look at the app's
language list settles it; the phone was unplugged when this was written.

## The number the spec actually asks for

Measured at last with both dictionaries live, after enabling multilingual cs plus en so the app
builds a dictionary group for English and extracts the bundled dictionary again. 850 gestures,
optimised native, locale groups `cs(1), en-US(1)` decoded concurrently.

| | before | after |
|---|---|---|
| p50 | 10.8 ms | **4.16 ms** |
| p95 | **22.6 ms** | **7.19 ms** |
| max | 38.7 ms | 11.5 ms |

p95 is 3.1x lower and headroom under the 50 ms budget goes from 27.4 ms to 42.8 ms. The slowest
single gesture of 850 now takes 11.5 ms, comfortably inside a budget the old maximum of 38.7 ms came
close to. Per dictionary, Czech `main_user.dict` p95 6926 us and English `main.dict` p95 6144 us, so
the wait is set by the Czech beam.

This is the figure the earlier sections were missing, and it agrees with both of the cruder ones: the
2.6x in native cycles and the 5.2x on the scribble decode bracket it.

### Two faults in the guard that found it

The guard worked on its first live run -- it caught versionCode 4313 to 4316, said the dictionaries
had just been wiped, reported one live and failed the run -- but the second, successful run exposed
two faults in it.

The grep that looked for the dictionary count matched nothing, because the latency section writes
`gestures: 850, dictionaries live: 2` while only the accuracy section writes a line starting
`dictionaries:`. Under `set -euo pipefail` a command substitution that fails takes the script with
it, so the run died silently right after pulling the reports, **before the restore** -- the same
class of fault as the one this script exists to prevent, reintroduced by the check added to it. It
had been tested in an interactive shell, which has no `set -e`, which is exactly why the test passed.

Fixed by reading both shapes, allowing every step that may legitimately find nothing to find
nothing, and moving the whole check to after the restore, so a bug in it can never cost the restore
again. Re-tested under `set -euo pipefail` against four cases: the latency report (2), an accuracy
report (2), a one-dictionary report (1, fails the run) and a directory with no report (fails the run
without dying).

## The whole suite, both dictionaries, green

`OK (7 tests)`, `Dictionaries live: 2`, the guard satisfied rather than tripped.

**Equivalence, now in the configuration the phone actually runs.** Earlier sections could only show
it against the Czech dictionary alone. With both live, before and after the optimisation:

| run | policy top-1 | top-3 | candidates per gesture |
|---|---|---|---|
| 18:16, before | 0.427 +- 0.033 | 0.564 +- 0.033 | median 12, max 31 |
| 18:52, before | 0.427 +- 0.033 | 0.564 +- 0.033 | median 12, max 31 |
| 22:30, after | 0.427 +- 0.033 | 0.564 +- 0.033 | median 12, max 31 |

Identical to three decimals, and the same number of candidates in the same order. The rest of the
suite agrees: Kotlin 0.481 / 0.824 unchanged, vocabulary ceiling 1.000, 0 of 847 distinct targets
outside the policy's vocabulary, negative control 6 of 6.

**Latency, second independent measurement:** p50 3916 us, p95 **6611 us**, max 10874 us, against
7187 us p95 in the first post-change run. So p95 is 22.6 ms to 6.6-7.2 ms across two runs, call it
**3.4x**, and the scribble decode is 74 ms to 14 ms with both dictionaries, matching the 52 to 10 ms
seen with one.

Everything the day produced now agrees: 2.6x in native cycles, ~5.3x on a single scribble decode,
3.4x on the metric the spec is written against, and not one digit of accuracy moved.

## No tap needed any more

The fixture now puts the bundled dictionaries on disk itself, asking for exactly the locales the
keyboard would: every enabled subtype plus its secondary locales, which is what
`DictionaryFacilitatorImpl.getUsedLocales` collects. Extracting more than that would measure a
vocabulary the phone does not actually swipe against, which is the one thing the fixture is careful
about everywhere else.

Proven on the hardest case rather than a clean one: the install for this very run moved versionCode
4318 to 4319, so the app wiped the extracted dictionaries exactly as before, the wrapper said so --
and the run still came back `OK (7 tests)` with `Dictionaries live: 2` and `cs(1), en-US(1)`, with
nobody touching the phone. Accuracy 0.427 / 0.564 and candidates median 12 / max 31, matching every
earlier two-dictionary run, and p95 7003 us alongside the 6611 and 7187 already measured.

`--expect-dicts` stays, demoted to a backstop: if the extraction ever fails the run still refuses to
report a number taken against the wrong vocabulary.
