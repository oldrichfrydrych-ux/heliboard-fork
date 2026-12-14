# What the beam bought when a node became a (prefix, frame) pair

**The fan-out works and is too small to finish the job.** Letting the search decide where each
letter sits, instead of committing to the cheapest placement before the following letters are
known, moved top-3 over the same 850 labelled gestures from 0.519 to 0.564 ± 0.033 — a real move,
just outside its own interval — against the 0.824 the Kotlin engine reaches on those gestures. The
gap closed by about a seventh. By the design's own stop rule this is the second branch: an
iteration, not an ending.

Two things in the result were not what the design expected, and they matter more than the headline:

| | |
|---|---|
| **The fan-out earned nearly all of it.** | Emitting one child per placement moved top-3 by +0.041. Dominance, the piece the design argued was a prerequisite for the fan-out to be worth anything, added +0.004 on top — inside the interval. |
| **Dominance costs latency rather than saving it.** | It refuses 28.2% of the children the fan-out emits, so it is anything but inert, and the slowest single beam still went *up*, 20.5 ms to 22.1 ms p95. |

## What was built

Four pieces, in the order they were measured:

1. `GestureAlignment::alignLetterCandidates` returns up to `K` ranked placements for one letter
   instead of the single argmin `alignLetter` returned, cheapest first, at distinct frames.
2. A branch ordinal rides in the `DicNode_InputStateG` that `getMatchedCost` already receives, so
   `Weighting::addCostAndForwardInputIndex` gained one defaulted parameter and no virtual signature
   changed.
3. `suggest.cpp`'s `MATCH_CHAR` / `PROXIMITY_CHAR` branch asks the traversal how many children the
   matched character has and emits that many, each on its own copy of the child.
4. `GestureDominance` keeps the first node to reach a (prefix, input index) pair and a later one
   only if it is strictly cheaper.

Steps 1 and 2 are behaviour-preserving plumbing, and were measured as such: with `K` at 1 the
per-length table came back identical to the pre-change baseline to three decimals.

## What moved

Every figure below is over the same 850 gestures and the same two dictionaries, on an
`instrumented` build — unminified, **not** debuggable, so `ndk-build` optimises the decoder. That
distinction is not cosmetic: a debuggable variant gets `NDK_DEBUG=1` and a `-O0` decoder, about 15×
slower, and every latency figure from such a build is unusable. Getting a build where latency means
something was a prerequisite task, not a caveat.

| | baseline, `K`=1 | `K`=3, no dominance | `K`=3, dominance |
|---|---|---|---|
| top-1 | 0.388 | 0.426 | 0.427 ± 0.033 |
| top-3 | 0.519 | 0.560 | 0.564 ± 0.033 |
| top-10 | 0.589 | 0.611 | 0.618 |
| anywhere in the list | 0.609 | 0.620 | 0.631 ± 0.032 |
| slowest single beam, p95 | 4.5 ms | 20.5 ms | 22.1 ms |

Those latency rows are single runs, each taken on the day its column was measured. The drift that
makes them worth less than they look is quantified under "The dials, and what picked them".

By target length, where the design expected the gain to sit:

| letters | gestures | `K`=1 | `K`=3, dominance |
|---|---|---|---|
| 2–3 | 19 | 0.895 | 0.895 ± 0.138 |
| 4–5 | 117 | 0.718 | 0.726 ± 0.081 |
| 6–7 | 255 | 0.655 | 0.671 ± 0.058 |
| 8–9 | 270 | 0.622 | 0.641 ± 0.057 |
| 10+ | 189 | 0.434 | 0.476 ± 0.071 |

The point estimates do lean the way the diagnosis predicted — the longest words gain most, 2–3
letters gain nothing, and there is nothing for a one-placement letter to gain. But 10+ has only 189
gestures, so its ±0.071 cannot resolve a move of +0.042. **The claim that survives its own interval
is the one on top-3 over all 850, not the one on long words**, which is the opposite of how the
diagnosis was phrased. Long words remain where the loss is concentrated; this run cannot show that
they are where the gain is concentrated.

## Dominance: firing hard, and still the wrong lever

The design's argument was that without dominance the live nodes for an L-letter prefix grow as
`K^L` rather than `K`, so a beam of width 170 would hold few distinct prefixes and the fan-out would
be worth little. The first half of that is true and measurable. A probe counting refusals, reverted
with its commit, found **5.97M of 21.2M fanned-out children refused as dominated duplicates, 28.2%**.

**The 28.2% is an overstatement, and the review caught it after this was first written.** On a miss
`getMatchedCost` returns `MAX_VALUE_FOR_WEIGHTING` and leaves `mNeedsToUpdateInputStateG` false, so
`addCostAndForwardInputIndex` forwards the input index by one -- for *every* missing branch of one
parent. They therefore all land on the same key at the same cost: branch 0 records it and branches 1
to K-1 are counted as refused duplicates. An unknown share of that 28.2% was the fan-out asking for
placements that do not exist, which is not what dominance is for. `admit` now refuses to treat an
unreachable cost as a state at all, and the branch count is clamped to the frames the stroke still
has, so a future probe would report something meaningful -- but **the true duplicate rate at the
committed dials is not known**, and the argument below rests on it being well above zero rather than
on 28.2%.

The second half of the design is false either way, and the reason is `DicNodePriorityQueue`: it caps the live nodes at the
beam width whatever they are. The `K^L` growth therefore never cost latency — the queue was already
throwing those nodes away. It cost *coverage*, because the nodes it threw away included distinct
words crowded out by duplicates of one word at several frames. Collapsing the duplicates frees
slots, distinct words fill them, and those words then get expanded further. The decoder does **more**
work and finds slightly more: +0.011 anywhere for 8% more time.

The visible symptom the design named for this — "if the candidates returned per gesture falls below
36, alignments are crowding words out" — fired exactly as written. It fell from 36 to a median of 10
at `K`=3 without dominance, and dominance brought it back only to 12. So the crowding is real, it is
upstream of the 18 terminal slots, and collapsing equal-prefix duplicates is not what relieves it.

The honest conclusion is that dominance is not a prerequisite for the fan-out. It is a trade of
latency for coverage at a fixed width, which is the same trade raising the width makes — and that is
why the two have to be chosen together against the clock rather than argued about separately.

## The divisor, and why it was not touched

Recorded in full in [the recall note](2026-12-13-native-gesture-recall.md). In short:
`DicNodeStateScoring::addDistance` divides the accumulated cost by the input index, and
`weighting.cpp` advances that index before charging the cost, so a node that ran further ahead
divides by a larger number — the comparison rule rewards overshoot. Removing the divisor was probed
before any of this was built, and it is strongly load-bearing: top-1 fell 0.388 → 0.231 ± 0.028 and
every other figure with it. The bias is real and the divisor is not where to fix it. Dominance
compares nodes at one input index, where the divisor cancels exactly, which is the one place the
cost model leaves undistorted.

## The dials, and what picked them

Width × `K` was swept for latency alone. Each pair ran twice, once going up the list and once coming
back down it, because a single run on this phone is not trustworthy at the resolution the sweep
needs: `(170, 1)` has returned 3.95, 4.48, 4.51 and 5.27 ms for the slowest beam across four runs of
identical dials. The two passes below agree within 2%, which is what makes the differences between
pairs readable at all.

| width | `K` | whole decode, p95 (up / down) | slowest single beam, p95 |
|---|---|---|---|
| 170 | 1 | 8.9 / 9.1 ms | 4.48 / 4.51 ms |
| 170 | 3 | **37.0 / 38.7 ms** | 20.0 / 20.5 ms |
| 512 | 3 | 50 ms | — |
| 170 | 5 | 73 ms | — |

The last two rows come from the harness's own budget assertion rather than its report, because it
refuses the run that breaks the budget before printing the per-dictionary split. That is why they
carry no slowest-beam figure.

**Chosen: width 170, `K` = 3.** It is the largest pair inside the budget, and the sweep says
something the design did not predict: at `K` = 3, *widening* the beam costs more than *fanning it
out* for the same slots — 512 × 3 breaks the budget while 170 × 3 sits inside it. `K` = 3 also has
the geometry argument, which is the one the anti-goals require: a stroke passing a key has one cost
minimum near it, and the placements worth carrying are that minimum and its neighbours either side.
A fourth is a second minimum, and a second minimum belongs to a different letter.

One figure in the plan had to be overruled. Its constraint names "the slowest single beam, not the
harness's sum over dictionaries" as the figure to defend, on the reasoning that a user with one
language active pays for one beam. This phone runs two — `cs` and `en-GB` — and they decode one
after the other, so what is actually waited for is the total. The budget is therefore read on the
total here, which is the stricter of the two: on the slowest-beam reading, `(512, 3)` and probably
`(170, 5)` would both have passed.

At the chosen pair the dominance table never fails open: 170 × 3 is 510 insertions a round against
the 1536 at which it stops refusing. A wider pair would have needed its capacity raised, which is
one more reason the sweep's answer is convenient.

## Where this lands against the design's stop rule

The design named four outcomes. This run lands on the second — **an iteration, not an ending** —
though not cleanly, and the way it misses is worth stating.

Branch two is "recall at 10+ moves and top-3 still lags". Top-3 lags, unambiguously: 0.564 against
engine 2's 0.824. Recall at 10+ moved from 0.434 to 0.476, which is the right sign and the largest
move of any length band — but 189 gestures give it a ±0.071 interval, so that move does not survive
its own error bar. Branch three, "recall at 10+ does not move", would need the figures to be flat,
and they are not: top-3 over all 850 moved by +0.045 against a ±0.033 interval, and every length
band above three letters moved the same way. **What the measurement supports is that the fan-out
helped overall; what it cannot support is the claim that it helped long words specifically**, which
is how the diagnosis was phrased and how a reader of the recall note would expect this to read.

So the next lever is the one the design already named for this branch: `CT_OMISSION`, the escape
hatch for a letter the stroke never passes near, which needs no upstream file and no new dial. What
this run rules out is that the remaining 0.26 of top-3 is a placement problem — placements have now
been searched rather than guessed, and they were worth 0.045.

Two smaller findings for whoever picks this up:

- **Dominance can come out.** It costs 8% latency, buys +0.004 top-3, and the argument that the
  fan-out needs it is disproved above. It is kept here only because removing it is a measurement of
  its own and this run had no budget left for one. The case for keeping it is that it is the piece
  that would matter if the width ever rises; the case against is that the width is now measured as
  the wrong thing to raise.
- **The 18 terminal slots are the next crowding.** Candidates returned per gesture is 12 at the
  chosen pair against 36 before any of this, and `anywhere in the list` (0.631) sits well above top-3
  (0.564), so the beam is holding words the strip never shows. ~~Collapsing duplicate words in the
  native output was put out of scope deliberately; it is now the cheapest thing left on the table.~~
  **That last sentence is wrong, and it was acted on before anyone checked it** -- see "The
  duplicate collapse was already done" at the end of this note. Both the measurement path and the
  keyboard already collapse duplicates, so there is no cheap win here and the 0.067 is a ranking gap.

Nothing here changed anyone's keyboard. `SwipeEngineChoice.AUTO` still does not route to `POLICY`,
so the policy stays off unless it is chosen by hand.

## What the review changed, and what it leaves open

A fresh reviewer read the whole branch after the dials were committed. No Critical findings: no input
loses a word, reads out of bounds, corrupts a node, leaks the branch ordinal or perturbs tap typing,
and it verified the divisor-cancellation argument above end to end rather than taking it on trust.
Four Important findings, three of them acted on here and one declined.

**Fixed: the refusal statistic counted misses as duplicates.** Described above. `admit` now returns
early on a cost at or above `MAX_VALUE_FOR_WEIGHTING` without recording or counting it.

**Fixed: the beam asked for `K` children even where the stroke had fewer frames left than `K`.**
`getMatchBranchCount` was a constant. It is now clamped to `inputSize - inputIndex`, never below one,
so a tap routed here fans out to one child rather than three, and the last frames of every stroke stop
paying for copies, weighting passes and dominance probes that could only come back misses. **Recall is
bit-identical after this change** — 0.427 / 0.564 / 0.631 and every length band to three decimals —
which is the proof that what it stopped emitting was only ever dropped.

**Fixed, as a claim rather than as code: the dominance table's capacity is a budget, not a bound.**
Insertions in a round are not width × `K`; they are (active nodes × the children of each that come
back `MATCH_CHAR` × `K`), and `getProximityTypeG` answers `MATCH_CHAR` for any key in the sampled
search-key vector, so one node routinely has several. 170 × 4 × 3 is past the 1536 at which pruning
stops, so a dense wandering stroke can cross it **at the committed pair**, not only at a wider one.
Raising the capacity would spend stack on a mechanism measured at +0.004 top-3, so the code stands and
the comment now says what it really guarantees, with a test pinning the threshold.

**Declined: the alignment search runs `K` times per child and two thirds of the work is discarded.**
`alignLetterAt(b)` calls `alignLetterCandidates(..., b + 1)`, which rescans the whole lookahead window
and recomputes the terminal tail for every insertion. Computing the candidate array once per child
needs a per-round memo keyed on (`fromFrame`, `keyIndex`), which is a design change with its own
measurement, not a fix. **It matters for a reason worth stating plainly: the latency figures in this
note are a property of this implementation, not of the algorithm.** `K` = 5 was ruled out at 73 ms and
width 512 at 50 ms; a 3× reduction in alignment work could move both verdicts. Anyone revisiting the
dials should do this first and re-sweep, rather than treating 73 ms as a law.

One consequence for the committed figures. The fixes strictly remove work — fewer children, and no
hash or probe for an unreachable cost — and recall is unchanged, so the committed pair cannot be
slower than the 37.0 / 38.7 ms measured before them. A clean re-measurement was attempted four times and is not
reported, because the phone was no longer in a state to give one. `dumpsys thermalservice` read
**71.9 °C and thermal status 1** after ninety minutes of continuous builds, installs and 850-gesture
runs, and consecutive passes on identical code returned p50 18.5 then 23.4 ms and p95 47.9 then
78.1 ms. A figure from that is not comparable to the 37.0 / 38.7 ms taken when the phone was cool, in
either direction. So the pre-fix figures stand as an **upper bound** on the committed pair -- which is
an argument from the fixes removing work, not a measurement -- and a fresh number belongs to whoever
next touches the alignment, taken on a cold phone. The lesson for the next sweep is to read the
thermal status alongside the timings rather than only repeating the passes: the repeats showed the
spread, they did not explain it.

### Minor findings left alone, worth knowing about

None of these changes behaviour today. They are here rather than in a ledger because the ledger is
scratch and this file is not.

- **The dominance key pairs `getOutputWordBuf()` with `getNodeCodePointCount()`** (`suggest.cpp`).
  The first is the whole-suggestion buffer, previous words included; the second is the current word's
  depth. They agree only while `getPrevWordsLength() == 0`, which holds because both space terminals
  return false for gesture — and `gesture_traversal.cpp` is one flag away from multi-word. Flip that
  flag and the key starts including the previous word's letters, collapsing unrelated states. Use
  `getTotalNodeCodePointCount()` if that day comes.
- **The digraph path bypasses the fan-out and dominance.** `processDicNodeAsDigraph` weights at
  ordinal 0, so for a dictionary with umlaut processing the digraph-expanded letters keep the greedy
  argmin. Not a regression — it is what `K` = 1 did everywhere — but the phone's locale list includes
  `de_CZ`, so it is a live corner with no coverage.
- **`weightChildNode` passes no ordinal on the completion path.** Unreachable today: a child inherits
  its parent's input index, so `isCompletion` matches the parent's and `suggest.cpp` short-circuits
  it earlier. If that invariant changes, all `K` branches would weight identically and produce `K`
  byte-identical nodes — the exact duplicate the fan-out exists to avoid.
- **`processDicNodeAsMatch`'s `branchIndex` parameter is now dead**, since the fan-out calls
  `weightChildNode` directly. It is gratuitous merge surface in an upstream file.
- **The dominance table costs 32 KB of stack and a 32 KB `memset` per round** — roughly 2 MB of
  clearing per two-dictionary swipe. Both vanish with a per-entry round stamp instead of the
  `mReady` flag.
- **CI named a task this AGP does not create** — fixed after this note was written, in `9b628bdc`.
  `build-test-auto.yml` ran `testRunTestsUnitTest`, and no such task is generated, so the job failed
  at task resolution without running a single test. `main` had this before this branch.
  `testBuildType` is now overridable and CI passes `-PtestBuildType=runTests`, which also makes the
  `BUILD_TYPE == "runTests"` skips in `app/src/test` fire for the first time — their never firing is
  the whole source of the 8-versus-11 confusion. Six failures survive the skips and are not this
  fork's code: four ParserTest cases where Robolectric does not see the layout assets (`qwerty` is
  present, and this branch does not touch assets at all), and two XLinkTest cases that fetch Codeberg
  and get 404. Those are their own task.

## The duplicate collapse was already done, 2026-12-14

The bullet above sent the next session to collapse duplicate words in the native output. **Do not:
they are already collapsed, twice over, and doing it in C++ would move no figure in this note.** The
claim was inferred from `anywhere in the list` (0.631) sitting above top-3 (0.564), and never checked
against the code that produced those two numbers.

- **The measurement path collapses them.** `NativeGesturePolicyRunner.decode` ends
  `sortedByDescending { it.second }.map { it.first }.distinct().take(max)` -- `distinct()` *before*
  the truncation, so it keeps the best-scoring instance of each word and leaves the order alone,
  which is exactly what a collapse in `SuggestionResults` would produce. Every figure in this note
  comes through it, `howDeepTheAnswerSitsWhenItComesBackAtAll` included, which asks for `max = 1000`.
  So "candidates returned per gesture: median 12" is 12 *distinct* words rather than 12 entries, and
  top-3 is already measured as-if-collapsed.
- **The keyboard collapses them too.** `getSuggestedWordsForBatchInput` calls
  `SuggestedWordInfo.removeDupsAndTypedWord(null, suggestionsContainer)` before anything reaches the
  strip, so a duplicate was never going to be shown to anyone.

**What the 0.067 actually is.** With both numbers counted over the same deduplicated, score-ordered
list, "in the list but not in the top 3" can only mean the word ranks below third. That is a scoring
problem, which is what `CT_OMISSION` is for -- so the lever this note names next was right, for a
reason it did not give.

**The one real residue, and why it is still not worth taking.** `SuggestionResults::addSuggestion`
compares scores with no word-identity check, so at a median of 12 distinct words some six of the 18
slots do go to copies, and some distinct word is evicted. But **eviction is by score, from the
bottom**: anything a collapse rescued would arrive at the end of the list, never in the top three. It
can lift `anywhere in the list` -- the ceiling, which is not a gate -- and nothing else. Worth
revisiting only if something downstream ever reranks the whole list, where a truer ceiling would
start to matter.
