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

The second half is false, and the reason is `DicNodePriorityQueue`: it caps the live nodes at the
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
  (0.564), so the beam is holding words the strip never shows. Collapsing duplicate words in the
  native output was put out of scope deliberately; it is now the cheapest thing left on the table.

Nothing here changed anyone's keyboard. `SwipeEngineChoice.AUTO` still does not route to `POLICY`,
so the policy stays off unless it is chosen by hand.
