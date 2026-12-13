# Where the native beam loses the word

**The policy's shortfall is recall inside the search, and the loss is concentrated in long
words.** Over the same 850 labelled gestures the A/B used, the right word is somewhere in the
policy's own answer for 0.609 ± 0.033 of them and nowhere in it for the rest — while every one of
the 847 distinct targets is in the phone's dictionaries, exactly as spelled. Nothing is missing
before the search starts; the search is where it goes.

That splits the 0.305 top-3 gap against the Kotlin engine into two terms that call for different
work:

| | |
|---|---|
| 0.824 → 0.609 | **0.215** — the answer never arrives at all. No ranking change touches it. |
| 0.609 → 0.519 | **0.090** — the answer carries it and the strip cuts it off below rank three. |

The ranking term is the smaller one, which is consistent with the two ranking defects fixed in
`6a13709b` moving top-3 by only +0.019.

## What was measured

`GesturePolicyAbTest` grew two measurements, run on the phone against the installed dictionaries
(`cs/main_user.dict`, `en-GB/main.dict`) and the same fixture the A/B replayed:

- `theTwoEnginesDidNotSearchTheSameVocabulary` — does either vocabulary hold the answer at all.
- `howDeepTheAnswerSitsWhenItComesBackAtAll` — where in the returned list the answer sits, by
  target length. `max` truncates only after the native side has answered, so asking for a thousand
  asks for everything it was willing to return; it returned 36 every time, 18 per dictionary.

### Vocabulary: not the explanation

| vocabulary | holds the target |
|---|---|
| engine index, 21 034 words | 1.000 ± 0.000 |
| policy `.dict`, exact spelling | **1.000 ± 0.000** |
| policy `.dict`, any case form | 1.000 ± 0.000 |

Zero of 847 distinct targets are outside the policy's vocabulary. A figure of 1.000 is a reason to
doubt the instrument before believing it, so the test carries a negative control: six nonsense
strings, all six correctly absent. `isInDictionary` discriminates, so the 1.000 stands.

The engine's 1.000 is not a coincidence and is now asserted rather than noted:
`SwipeHarness.indexFrom` puts **every record's own target word** into the index, so its vocabulary
contains the answer to every gesture in the set by construction.

### Recall by target length: the signature

| target length | gestures | anywhere in the list | top-3 |
|---|---|---|---|
| 2–3 | 19 | 0.895 ± 0.138 | 0.579 ± 0.222 |
| 4–5 | 117 | 0.718 ± 0.082 | 0.513 ± 0.091 |
| 6–7 | 255 | 0.655 ± 0.058 | 0.549 ± 0.061 |
| 8–9 | 270 | 0.622 ± 0.058 | 0.559 ± 0.059 |
| 10+ | 189 | **0.434 ± 0.071** | 0.418 ± 0.070 |

Two failure modes, cleanly separated by length. **Short words** the beam finds easily and ranks
badly — 0.895 found against 0.579 at top-3. **Long words** it mostly never finds, and ranks well
when it does: at 10+ characters, 0.418 of the 0.434 it finds are already in the top three, so
nothing is being cut off. A miss comes back with candidates whose median length is 6 against a
median target of 8.

## What the probes eliminated

Each was one variable, reverted afterwards; none is a value anyone should ship, and tuning them
against the only gesture set available is what [the rulings](2026-12-12-native-gesture-rulings.md)
rule out.

- **Beam width.** `MAX_CACHE_DIC_NODE_SIZE` 170 → 1000, a 5.9× wider queue: recall 0.609 → 0.622,
  top-3 0.519 → 0.529. Inside the interval. The word is not being evicted from a full queue, so
  the comment on that constant — "let the measurement argue for more" — has its answer, and the
  answer is no. Recall@30 → recall@36 adds 0.001, so the list is not short of the word either: it
  genuinely is not in the terminal set.
- **The spatial cut.** `MAX_SPATIAL_DISTANCE` 1.5 → 12.0: every figure identical to three
  decimals. Reading `proximity_info_state_utils.cpp:608` afterwards says why —
  `maxPointToKeyLength` **clamps** a point-to-key distance (`std::min`), it does not decide which
  keys are admitted. So this probe eliminated a dial, not a mechanism. The question it looked like
  it was asking — whether the right keys are reachable from the stroke at all — is answered below,
  by the horizon probe, and the answer is yes: they are.
- **The unexplained-frame price**, and **the reachability horizon**. Each has its own section below:
  the shape of their refutations is the most informative result here.

## The unexplained-frame price: refuted, and informatively

`needsToTraverseAllUserInput()` is false, so a word may end before the stroke does, and
`terminalCostForUnconsumedFrames` is the only thing that charges it for the difference. If that
price were too low, short complete words would terminate more cheaply than the deeper path to a long
word — which is what the length signature looks like. It was tested by scaling that one term, at two
levels, each its own rebuild and run, both reverted.

| unexplained-frame price | anywhere | top-3 | 2–3 | 4–5 | 6–7 | 8–9 | **10+** |
|---|---|---|---|---|---|---|---|
| ×1 (shipped) | 0.609 | 0.519 | 0.895 | 0.718 | 0.655 | 0.622 | **0.434** |
| ×4 | 0.605 | 0.516 | 0.789 | 0.709 | 0.651 | 0.622 | **0.434** |
| ×32 | 0.574 | 0.472 | 0.632 | 0.650 | 0.592 | 0.619 | **0.434** |

Same 850 gestures and the same buckets each time, so the intervals are the ones in the table above:
±0.033 on the two overall columns, ±0.071 at 10+, ±0.18 at 2–3 where n is 19. The ×32 drop in
the overall columns is the only move that clears its interval; every per-bucket move except 2–3
sits inside one.

**The hypothesis is refuted, and the way it fails says more than a null result would.** The dial is
live: raise the price 32-fold and the overall figures fall past their interval, carried by the short
buckets — which is the predicted direction, since short words are the ones leaving stroke
unexplained. But the long words the price was supposed to promote do not move at all. At 10+
characters the figure is 0.434 at every level, identical to three decimals, which at n = 189 is the
same count of 82 coming back across a 32× range of a cost they were meant to compete against. The
measurement records counts, not identities, so "the same 82 words" is an inference; "no long word
the price lifted into the answer" is what it shows.

A word that is not in the competition cannot win it by having its rivals taxed. Long words are not
sitting just behind short ones in the terminal set; they are not reaching it.

### Why the price cannot touch them

Reading the routing afterwards says why, and it is not a defect. `DicNode::isCompletion` is
`getInputIndex(0) >= inputSize`, and `Suggest::weightChildNode` (`suggest.cpp:400`) sends such a
node to `CT_COMPLETION` rather than `CT_MATCH`. A word whose letters outrun the stroke therefore
never calls `alignLetter` again and never accrues an unexplained tail — its tail is empty by
construction, so the multiplier multiplied zero for exactly the words the probe was aimed at.
Running out of stroke is cheap and survivable: it costs `COST_COMPLETION_PER_CHAR`, 0.02 a
character.

## There is a second gate, above the alignment

Looking for where to put a search over placements turned up something the plan never knew: **a
letter passes two gates, and the first one is not ours.** For each trie child `suggest.cpp` asks
`TRAVERSAL->getProximityType`, which for us is `ProximityInfoState::getProximityTypeG`. That reads
`mSampledSearchKeyVectors[frame]` — the keys reachable from this frame — and answers `MATCH_CHAR`
only if the letter is in it. Otherwise `UNRELATED_CHAR`, and the loop's own comment says what
happens: "Just drop this dicNode and do nothing." No cost, no alignment, no trace, and
`getMatchedCost` is never called. Had this been what kills long words, every conclusion in this note
about what the alignment charges would have been about a function the dying letter never reaches.

That set has a horizon. `updateSampledSearchKeySets` fills it forward from frame `i` until the
stroke has travelled `readForwordLength` — the keyboard diagonal times
`ProximityInfoParams::SEARCH_KEY_RADIUS_RATIO`, 0.95 — then breaks. At the measured frame spacing
that is about 6.65 frames against the alignment's own `ALIGNMENT_LOOKAHEAD_FRAMES` of 8: two
windows of different sizes, and the narrower one decides, invisibly to our layer. It also runs only
for geometric input, and nothing but `getProximityTypeG` reads the result
(`isKeyInSerchKeysAfterIndex` is dead code) — so the ratio is a clean single variable for gestures
alone.

### The horizon is live, and it is not the constraint

| `SEARCH_KEY_RADIUS_RATIO` | anywhere | top-1 | top-3 | 10+ | run |
|---|---|---|---|---|---|
| 0.95 (shipped) | 0.609 | 0.388 | 0.519 | 0.434 | 96 s |
| 2.0 | 0.609 | 0.388 | 0.519 | 0.434 | 93 s |
| 8.0 | 0.609 | 0.388 | 0.519 | 0.434 | 93 s |
| **0.05 (negative control)** | **0.001** | 0.001 | 0.001 | 0.000 | 21 s |

Three values, every figure identical to three decimals — which is the exact shape of the inert dial
that `MAX_SPATIAL_DISTANCE` turned out to be, so this one carries a negative control. Strangling
the horizon to 0.05 collapses recall to 0.001, cuts the run to a fifth, and brings back candidates
of median length 3. The constant unmistakably reaches the gesture path. The gate is real; widening
it does nothing.

In hindsight the reason is plain, and it is worth stating because it is also the reason the fix has
to be what it is. **The gate is only ever asked about the immediately next letter**, and two
consecutive letters of a word are always within a keyboard diagonal of travel, so at 0.95 the
`break` almost never fires for a real word. The horizon's *length* was never the constraint. Its
*direction* is: `j` starts at `i`, so the set looks forward only, and a letter the frame index has
already passed is unreachable at any radius. Widening a forward-only window cannot recover
something behind you.

## How to read the 0.215

The native side returns 18 words per dictionary because `GestureTraversalDials::terminalCacheSize()`
is `MAX_RESULTS` and `DicTraverseSession` allocates its output arrays at that size — a cap in the
JNI contract, not a beam dial. "Anywhere in the list" therefore means *among the 18 best-scoring
terminals of at least one dictionary*, and widening the search queue does not widen it. That is why
probe 1 could raise the beam 5.9× and move nothing: the queue was never the binding cap.

So 0.215 is exactly "the word was not among the 18 best terminals". It is still the term no ranking
change reaches, but on its own it does not distinguish a path that died from one that terminated
nineteenth. The price probe settles that: a word terminating nineteenth would have risen when its
rivals were taxed 32-fold, and at 10+ characters not one did.

## The divisor is load-bearing, and not the lever

One thing had to be ruled out before building the placement search, because it would have made the
search pointless. `DicNodeStateScoring::addDistance` divides the accumulated cost by
`getTotalInputIndex()`, and `weighting.cpp` advances that index *before* charging the cost, so a
letter placed later in the stroke divides by a larger number. A node that ran further ahead can
outrank a cheaper node that stayed put — the comparison rule rewards overshoot, as arithmetic rather
than as a suspicion. If that bias were doing the decoder's work, no improvement in how candidate
placements are generated could ever prefer the conservative one.

The probe turned the divisor off: `needsToNormalizeCompoundDistance()` returning false, nothing else
touched, reverted before this note was committed.

| | normalised (shipped) | unnormalised |
|---|---|---|
| top-1 | 0.388 | **0.231** ± 0.028 |
| top-3 | 0.519 | **0.326** ± 0.032 |
| anywhere | 0.609 | **0.458** ± 0.033 |
| 2–3 | 0.895 | 0.789 |
| 4–5 | 0.718 | 0.607 |
| 6–7 | 0.655 | 0.506 |
| 8–9 | 0.622 | 0.452 |
| 10+ | **0.434** | **0.275** |

`OK (1 test)`, 850 gestures, the same fixture as every row above. Every figure falls, each past its
interval, and the long words fall hardest: the 10+ bucket loses a third of what it had. The comment
in `gesture_weighting.h` had already said why, so the probe confirms it rather than discovering it —
without the divisor the cost is a running sum, the shortest candidate wins every decode, and the
words this project cares about are the long ones.

The divisor stays, and the question it was probed for gets a sharper answer than yes or no: **the
overshoot bias is real, and the divisor is not the place to fix it.** Removing it costs far more
than the bias can be worth. What the result settles is where a fix has to live. The bias distorts
comparisons between nodes at *different* input indices — which is what the priority queue does, and
what this work does not touch. It cannot distort a comparison between two nodes at the *same* input
index, because they divide by the same number, and that is exactly the comparison dominance makes.
The placement search is therefore built on the one comparison the divisor leaves undistorted, and
nothing in it needs the envelope widened to `dic_node_state_scoring.h`.

## What is left

Four dials are eliminated — beam width, the spatial clamp, the unexplained-frame price, the
reachability horizon — and every one of them narrows to the same remaining thing: **the stroke
position only ever moves forward, and what moves it is a greedy choice.** `alignLetter` places each
letter at its own cheapest frame within an eight-frame window with no regard for what the letters
after it will need, and `gesture_scoring_params.cpp` says so already, in the comment on
`ALIGNMENT_LOOKAHEAD_FRAMES`: "no window size makes it right." The horizon probe says the other
half: nothing behind the frame index can be recovered, by any constant, in either gate. The divisor
probe above rules out the one remaining shortcut: the normalisation is load-bearing and removing it
is far worse, so the placement search has to live with the overshoot bias rather than legislate it
away.

The two compound. A greedy placement overshoots — a letter takes a frame seven ahead because that
frame is cheapest for *it* — and from there both the search-key set and the alignment look only
forward, so every letter the overshoot skipped past is gone. That is the one mechanism whose damage
grows with word length, which is the signature the measurement keeps producing: a two-letter word
has one placement that can go wrong, a twelve-letter word has eleven, and there is no backtracking.

It is also the one remaining candidate no constant can test. Replacing greedy placement with a
search over placements — a Viterbi pass over frames × letters — is a change to the alignment, not
value in a file. Two routes were checked against the code and both are open: run the pass at
`CT_TERMINAL`, where the node already carries its whole word (`getOutputWordBuf` is public) and the
terminal cost is additive, so a correction term can replace the accumulated greedy sum from inside
our own weighting; or let the beam itself be the table, one node per (prefix, frame), which is
cleaner and needs `suggest.cpp` to let a traversal emit several children per letter. **Olda chose
that second route on 2026-12-13**, and widened the upstream envelope to the six files it needs.

Still not measured, and still cheap: **how many words each vocabulary holds.** The engine searched
21 034. The policy searched two roughly one-megabyte tries whose word count this measurement never
counted — likely an order of magnitude more, which would mean far more wrong words fitting any given
stroke. Coverage is equal; density is not, and density is not a defect in the policy.

## A correction to the measurement note

[`2026-12-12-native-gesture-measurement.md`](2026-12-12-native-gesture-measurement.md) opened by
calling the 850 gestures "Olda's own swipes, recorded on this phone". **They are not.**
`DeviceFixtureWriterTest` builds `device-cs/gestures.json` by parsing the three Czech
`*.gestures.json.zst` batches and taking the first thousand labelled active-mode records from
them; `fixture.txt` beside the data records the same thing ("records read: 1872" is the batch
count exactly). They are the **HeliBoard Gesture Data Project's** recordings, by other people on
other devices, and the attribution is theirs. The error is corrected in that note and in
`tactus-gesture-data/README.md`.

Nothing measured changes: both engines replayed the same strokes against the same recorded
geometry, which is what made the comparison a comparison. What changes is who the strokes belong
to, and therefore what they are evidence about — they say nothing yet about how this decoder
handles Olda's own hand.
