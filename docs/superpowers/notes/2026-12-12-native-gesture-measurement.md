# Native gesture policy — measured against the engine that ships

**2026-12-13. The policy is fast, bounded, and less accurate than the Kotlin engine it would
replace.** Over 850 recorded gestures from the HeliBoard Gesture Data Project's Czech batches,
top-1 is 0.388 ± 0.033 against the Kotlin engine's 0.481 ± 0.034, and top-3 is 0.519 ± 0.034
against 0.824 ± 0.026. The top-3 intervals are nowhere near touching. Latency is not the problem:
p95 is 7.8 ms against a 50 ms budget.

> **Two corrections, 2026-12-13**, both from
> [the recall measurement](2026-12-13-native-gesture-recall.md). This note first said the gestures
> were Olda's own swipes recorded on this phone. They are not: `DeviceFixtureWriterTest` builds the
> fixture from the three Czech batches of the **HeliBoard Gesture Data Project**, recorded by other
> people on other devices, and the attribution is theirs. Nothing measured changes — both engines
> replayed the same strokes against the same recorded geometry — but these numbers say nothing yet
> about how the decoder handles Olda's own hand. Second, the vocabulary asymmetry below is **not**
> about coverage: every one of the 847 distinct targets is in the phone's dictionaries, exactly as
> spelled, measured at 1.000 with a negative control. What differs is density, not coverage.

**The two engines did not search the same vocabulary, and the asymmetry favours the Kotlin one.**
It searched a 21 034-word index built for this fixture; the policy walked the two full
dictionaries the phone actually has installed — `cs/main_user.dict` and `en-GB/main.dict`, about
1 MB each — which hold an order of magnitude more words and therefore an order of magnitude more
ways to be wrong. Everything else was held equal: the same 850 gestures, the same recorded
keyboard geometry, three candidates asked of each. The gap is real but it is not a clean
like-for-like, and closing the vocabularies would move the policy's numbers up by an unknown
amount.

Second caveat, the same one every gesture number in this fork carries: one person, one thumb, one
phone, one recording session. It says whether this decoder is better than that decoder here. It
says nothing about SwiftKey, and nothing about anyone else's hand.

Nothing was tuned on this set. The constants were fixed before it ran.

## What ran

`GesturePolicyAbTest`, three tests, driven with `am instrument` against a hand-installed build —
never through `connectedAndroidTest`, which uninstalls the keyboard and takes its data.

The policy is called the way the keyboard calls it: `BinaryDictionary.getSuggestions` with
`mIsBatchMode` set, which is the path the native `GestureSuggestPolicy` sits on.
`NativeGesturePolicyRunner` builds only the two things a recording does not carry — a
`BinaryDictionary` over a real `.dict`, and a `ProximityInfo` over the **recorded** geometry. Using
the phone's current layout instead would have measured the policy against a keyboard the gesture
was never drawn on, and would have made the comparison two different questions.

## Accuracy

850 labelled active-mode gestures, after 150 discarded for warm-up. Wald 95%.

| engine | top-1 | top-3 | answered |
|---|---|---|---|
| native policy | 0.388 ± 0.033 | 0.519 ± 0.034 | 850 / 850 |
| Kotlin engine | 0.481 ± 0.034 | 0.824 ± 0.026 | 847 / 850 |

The policy answers everything and is right less often. The shape of the gap matters: top-1 is
0.10 apart, top-3 is 0.32 apart. A decoder whose right answer is usually *somewhere* in the strip
has a ranking problem; this one often does not have the word at all within three. That points at
recall — the beam dropping the right candidate — rather than at the final score ordering a good
set badly.

### What the review fixes moved: almost nothing, and that is the finding

A fresh-context review of the branch found two scoring defects that both pushed the same way, and
argued they were a credible mechanical explanation for the gap. They were real:

- `calculateFinalScore` was handed the **raw** compound distance, not the normalised one. The beam
  prunes and ranks by `mNormalizedCompoundDistance`; `SuggestionsOutputUtils` passes
  `getCompoundDistance(weight)`, which is the running sum. So the strip was reordering the beam in
  favour of shorter words — the exact failure normalisation exists to prevent, reintroduced at the
  output stage.
- `getTerminalSpatialCost` charged the unexplained tail **twice** on every terminal reached from a
  matched letter, and once on terminals reached through completions. The doubling fell on precisely
  the words that fit the stroke and spared the ones that ran past it.

Both were fixed and the A/B re-run over the same 850 gestures, same build configuration:

| | top-1 | top-3 |
|---|---|---|
| before the fixes | 0.378 | 0.500 |
| after | 0.388 | 0.519 |

**+0.010 and +0.019.** The marginal interval on each estimate is ±0.033, and no paired test was run,
so this is not a difference this measurement can distinguish from none. Two real ranking defects,
corrected, and the gap to the Kotlin engine is where it was.

That is worth more than the fixes themselves: it is evidence against the mis-ranking hypothesis. If
the policy were finding the right word and ordering it badly, repairing the two places it ordered
badly should have shown up here. It did not, which points back at recall — the beam not having the
word at all — and says the next investigation should be where the correct candidate leaves the
search, not how survivors are scored.

## Latency, and a trap worth naming

Both dictionaries live, the same 850 gestures, decode only.

| native build | p50 | p95 | max |
|---|---|---|---|
| `-O2` (what ships) | **4.4 ms** | **7.8 ms** | 15.9 ms |
| `-O0` (`NDK_DEBUG=1`) | 61.9 ms | 106.8 ms | 183.2 ms |

The first row meets the spec's 50 ms budget with room to spare. The second row is what the first
run of this test produced, and it would have been a false verdict: more than twice the budget, on
a decoder that is actually seven times inside it.

The cause is that `debugNoMinify` sets `isDebuggable = true`, so AGP builds the native library
with `NDK_DEBUG=1`; `Application.mk` sets no `APP_OPTIM`, so ndk-build takes that as `debug` and
compiles `-O0`. The gradle task name says it plainly — `buildNdkBuildDebug` against
`buildNdkBuildRelease` — and `app/build/.cxx/Debug/*/android_gradle_build_mini.json` carries the
`NDK_DEBUG=1` on its command line. `isJniDebuggable = false` does **not** prevent this.

The measurement above was taken on the `runTests` variant instead, which is not debuggable and so
builds the native side Release, with a temporary `applicationIdSuffix = ".debug"` and the debug
signing key so it installed over the keyboard and saw its dictionaries. That edit to
`app/build.gradle.kts` was reverted immediately; it is not in the branch.

Accuracy came out *identical* on both builds, to three decimals, which is the cross-check that the
optimiser changed the speed and nothing else.

The test now refuses to pass judgement on a debuggable build rather than failing on one: it reads
`FLAG_DEBUGGABLE` off the app under test, still measures, still logs the number, and skips only
the comparison with the budget. Verified on that build -- the latency test reports OK with the
skip reason and `native: -O0 (debuggable build); budget not applied` in its report, where before
the change it failed at 106 ms.

**Any latency claim from a debuggable build of this app is off by about 15x.** The earlier Kotlin
decoder measurements in `2026-11-29-swipe-replay-signal.md` are pure Kotlin and unaffected; this
applies to the native decoder only.

## A scribble

240 points sweeping the full width of the keyboard, descending and returning, so nearly every
frame supports nearly every key — a path nobody draws, chosen because a beam that widens with
every frame would show up here and nowhere in the recorded set.

Decoded in 10 ms and returned three suggestions: the same order as an ordinary gesture's worst
case. The search is bounded.

## What this means

The policy is not ready to replace the Kotlin engine. It is fast enough, it is bounded, it decodes
whole words and it reconstructs Czech diacritics the finger never drew — but it finds the right
word less often, and the top-3 gap says the beam is losing candidates rather than mis-ranking
them.

The honest next question is recall, not score: where in the search the correct word leaves the
beam. That was a hypothesis when this note was first written; repairing both scoring defects and
seeing the gap stay put is the first evidence for it. The vocabulary asymmetry has to be closed
first, or any recall number will be measuring the dictionary size instead.

## What is not measured

- The policy against the Kotlin engine over **equal vocabularies**. Until that exists, the 0.32
  top-3 gap is an upper bound on how much worse the policy really is.
- Anything from a live finger. These are replayed coordinates; the real thing also pays for touch
  delivery, the trail renderer, and the UI thread.
- Cold start. Every number here is after 150 warm-up gestures, and the first swipe of a session
  pays for a cold trie and an uncompiled path.
- Czech and English separately. Both dictionaries were live for every decode, which is the real
  configuration but hides which language each error came from.
- Anybody else's gestures.
