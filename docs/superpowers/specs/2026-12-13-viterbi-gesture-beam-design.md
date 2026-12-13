# The beam as the alignment table — design

**Let one beam node stand for a (prefix, frame) pair instead of a prefix**, so the choice of where
each letter sits in the stroke is made by the search rather than committed greedily, one letter at a
time, before the letters that follow are known.

This is a change to the native `GestureSuggestPolicy` built in
[`2026-12-12-native-gesture-policy-design.md`](2026-12-12-native-gesture-policy-design.md). It
carries no neural network, no model file and no third-party code. It is the last structural thing
standing between that policy and the Kotlin engine's accuracy, and it is also what the CTC branch
would want anyway: a decoder that searches over alignments is the decoder an emission matrix plugs
into.

## Intent, and why

The policy decodes 850 labelled gestures at **top-1 0.388 / top-3 0.519** against engine 2's
**0.481 / 0.824** over the same strokes. Four measurements, each one variable and each reverted,
say where that gap is and what it is not
([`2026-12-13-native-gesture-recall.md`](../notes/2026-12-13-native-gesture-recall.md)):

- It is **not vocabulary**. All 847 distinct targets are in the phone's dictionaries, exactly as
  spelled — 1.000, with a negative control behind it.
- It is **not ranking**, mostly. The right word is somewhere in the answer for 0.609 and nowhere in
  it for the rest, so 0.215 of the 0.305 gap is out of reach of any reordering.
- It is **not the queue**. Widening the beam 5.9× moved recall 0.013, inside the interval.
- It is **not the unexplained-frame price**. Scaling it 32× demoted short words as predicted and
  left the 10+ bucket at 0.434, identical to three decimals at ×1, ×4 and ×32.
- It is **not the reachability horizon**. 0.95, 2.0 and 8.0 are identical to three decimals, and
  0.05 collapses recall to 0.001 — so the gate is live, and it is not the constraint.

What is left is one mechanism, and the loss it predicts is the loss the measurement keeps showing:
**the stroke position moves only forward, and a greedy choice is what moves it.** `alignLetter`
places each letter at its own cheapest frame in an eight-frame window with no regard for what the
letters after it will need. When that overshoots, both gates — the search-key set and the alignment
— look forward only, so every letter the overshoot skipped past is unreachable at any radius and any
price. A two-letter word has one placement that can go wrong; a twelve-letter word has eleven.

Recall by target length is that signature: 0.895 at 2–3 characters falling to **0.434 at 10+**,
where 0.418 of the 0.434 found are already in the top three — nothing is being cut off down there,
the words simply are not arriving.

## Goals

- **Recall at 10+ characters**, measured by `howDeepTheAnswerSitsWhenItComesBackAtAll` over the same
  850 gestures. This is the number the design exists to move; 0.434 is the figure to beat.
- **Top-3 overall**, the headline the A/B reports, with engine 2's 0.824 as the standard.
- **Stay inside 50 ms p95** per decode, the budget the original design set.
- **Keep the host gtest harness honest**: the placement search stays a pure function of a
  probability source, so it is testable without a JNIEnv, as `alignLetter` is today.

## Non-goals

- Multi-word gestures. One stroke, one word, as in v1.
- Error correction, transposition, substitution. Still off.
- Changing how the strip merges per-locale results, or the score scale it merges on.
- Beating engine 2 on latency. Matching it on accuracy at an acceptable latency is the goal.

## Anti-goals — what would make this a failure even if recall moved

- **Recall bought with beam width and reported without latency.** The width × fan-out product is the
  cost, and a recall figure from a build whose latency was never measured is not a result. See
  "The harness cannot measure latency today", which is a prerequisite, not a caveat.
- **Values tuned on these 850 gestures.** It is the only labelled set available and it is the test
  set. Dials get derived from geometry or from first principles and left alone, as
  `ALIGNMENT_LOOKAHEAD_FRAMES` was.
- **A second decoder.** If the fan-out ends up reimplementing the beam beside `Suggest`, the reason
  for decoding over the real trie is gone.

## Constraints

- **`applicationId` stays `cz.olda.keyboard`; GPL-3.0 notices intact; no `INTERNET`.** Unchanged.
- **Upstream native files.** `CLAUDE.md` allows changes only to `gesture_suggest_policy_factory.h`
  and `NativeFileList.mk`. **Olda widened that envelope on 2026-12-13 to the five or six files the
  ordinal route needs**, after being given the real figure — the first draft had said one, and that
  was wrong. What the rule protects is measurable: across this repo's whole history and upstream
  HeliBoard's, `app/src/main/jni/src/suggest/core/` has been touched by exactly **two** commits, a
  package rename and a folder move. Upstream has never changed the decoder core's behaviour, so the
  merge cost of a surgical patch there is close to nothing. The files are named in "What the
  upstream patch actually costs"; nothing outside that list changes without asking again.
- **The 50 ms p95 budget** is per decode, and the facilitator runs one beam per dictionary group
  concurrently, so the real cost is the slowest beam, not the sum. See "What one decode means".

## Approaches

Three were put up, after the four eliminations above pointed at the alignment. Olda chose the third.

1. **Earliest-adequate placement.** Keep one frame per node but pick the earliest frame within a
   margin of the cheapest, conserving stroke for the letters behind. One function, host-testable,
   no structural change. Dropped: it is still greedy, the margin is a dial that cannot be set on
   this gesture set, and it cannot recover a letter the index has passed.
2. **The pass at the terminal.** Loosen the per-letter admission so the beam keeps candidates, then
   at `CT_TERMINAL` run the DP over the word's letters × frames and replace the accumulated greedy
   sum with a correction term. Mechanically confirmed: the node carries its whole word
   (`getOutputWordBuf` is public) and the terminal cost is additive. Not chosen — but it is the
   fallback if the latency budget turns out unreachable, because it needs no upstream file at all.
3. **The beam as the table.** Chosen. One node per (prefix, frame), with the existing priority queue
   as the pruning. Needs `suggest.cpp` patched so a traversal may emit several children per letter
   and four or five files beyond it, which Olda approved on 2026-12-13.

## The design

### The beam is the table, but it is not free of merges

The first draft of this document argued that no merge step is needed, because "the trie makes
prefix → path a bijection, so exactly one path reaches each cell". **That argument is wrong and the
design depends on not believing it.** The bijection is prefix → *letter sequence*. The cell is
(prefix, frame), and with several candidates per letter a cell is reachable by several *alignment*
paths: `("ab", frame 5)` arrives both from `("a", frame 2)` and from `("a", frame 3)`. Those are two
nodes with the same prefix, the same input index, identical futures and different accumulated cost
— exactly the collision a Viterbi table collapses.

Nothing in this codebase collapses it. `DicNodePriorityQueue::copyPush` pushes unconditionally, and
`DicNode::compare` orders equal nodes without merging them. So **a dominance step is part of this
design, not an optimisation of it**: when two live nodes share (prefix, input index), the costlier
one is strictly dominated — same options ahead, more paid to get there — and keeping it spends a
beam slot on an answer that cannot win.

The cost of getting this wrong is the design failing quietly. Without dominance the live node count
for an L-letter prefix is the number of monotone placements, up to `K^L` rather than `K`, so a width
of 170 at `K = 3` would hold a handful of distinct prefixes and many alignments of each — the exact
opposite of the intent. Long-word recall would not move, and the result would read as "the fan-out
does not work" when what happened is that the fan-out was never given a node budget.

### The four pieces

**1. The placement search returns candidates, not an argmin.** `GestureAlignment::alignLetter`
becomes `alignLetterCandidates`: the same pure template over a probability source, the same
monotonic forward window of `ALIGNMENT_LOOKAHEAD_FRAMES`, returning up to `K` placements ordered by
cost. The existing function is the `K = 1` case, which is how the host tests stay meaningful across
the change. `K` is a new dial in `GestureScoringParams`.

**2. The match branch fans out.** In `suggest.cpp`, the `MATCH_CHAR` / `PROXIMITY_CHAR` branch emits
up to `K` copies of the trie child, differing only in where the letter was placed, with the count
coming from the traversal so typing answers one and is untouched.

**3. Dominance.** Before a fanned-out node is pushed, a node already live with the same prefix and
input index and a lower cost means this one is dropped. The structure is ours and small; where the
check can be *called* from is part of the envelope question below.

**4. The width is re-derived, not raised until it works.** `MAX_CACHE_DIC_NODE_SIZE` is 170 and the
width probe says 1000 costs almost nothing in recall — but that was recall at `K = 1`, and width × K
is what costs time. Width and `K` are decided together against measured latency.

### The comparison rule currently rewards overshoot

This is the risk that could make the whole change measure as a null result, and it was found by
reading rather than predicted:

- `weighting.cpp` calls `updateInputIndexG` — the jump to the chosen frame — **before** `addCost`.
- `DicNode::addCost` passes `getTotalInputIndex()`, which for a single-pointer gesture is that
  just-updated frame index.
- `DicNodeStateScoring::addDistance` sets
  `mNormalizedCompoundDistance = (spatial + language) / max(1, totalInputIndex)`.

So of two placements of the same letter, the one placed later divides its cost by the larger number.
A copy at frame 7 having paid 6.5 scores 0.81; a copy at frame 3 having paid 5.0 scores 1.25 — and
the queue prefers the smaller. **The cheaper placement loses to the one that ran further ahead.**
The skipped-frame charges offset this only partly.

Under `K = 1` this is not inert either, which is the part worth noticing: different prefixes consume
the stroke at different speeds, so a word whose letters raced ahead is already being flattered today.
That makes it a live hypothesis for the present 0.434, testable before any of this is built —
`needsToNormalizeCompoundDistance()` is ours, in `gesture_weighting.h`, and flipping it is one line
in one of our own files. **That probe should run before the build starts**, because if the
comparison rule rewards overshoot then the fan-out cannot prefer a conservative placement however
well its candidates are generated.

Changing the divisor properly — dividing by letters placed rather than frames consumed — is not
ours: it is inside `addDistance`. That it may be needed is a further reason the envelope question
below has to be settled before work starts rather than during it.

### Duplicate terminals and the 18 slots

`GestureTraversalDials::terminalCacheSize()` returns `MAX_RESULTS`, 18, pinned by `defines.h` to the
Java constant and the JNI output arrays. Every terminal node pushes its own terminal, so `K`
alignments of one word can occupy several of those 18 slots and crowd out a different word.

The measurement itself is safe: `NativeGesturePolicyRunner` sorts by score and calls `.distinct()`
on the words, so duplicate alignments do not consume ranks in the reported list. The crowding
happens upstream of that, in the native terminal queue, where the harness cannot see it. One useful
consequence: the report's existing "candidates returned per gesture" line — 36 today, 18 per
dictionary with no duplicates possible at `K = 1` — becomes a free duplicate-rate signal the moment
`K > 1`. If it falls below 36, alignments are crowding words out.

Whether to collapse duplicate words inside the native output, and whether `MAX_RESULTS` may move at
all, is not settled here: both reach Java and the JNI arrays.

### What the escape hatch is for

`GestureTraversal::isOmission` returns false, and `CT_OMISSION` forwards the input index by zero —
letter advances, frame does not. That is the transition for a letter the stroke genuinely never
drew, and it needs no upstream change at all. It is **not** part of this design: it prices a
different thing and it would over-admit. It is recorded because it is the obvious next lever if the
fan-out moves recall and leaves a residue at long lengths.

## What the upstream patch actually costs

Olda chose this route on the understanding that it needed `suggest.cpp`, and that the cheaper of the
two fan-out shapes touched that file alone. **Both halves of that were wrong**, and the correction
runs the other way from the recommendation it was attached to:

- *The nudge* — set a copy's input index before weighting — cannot be done from `suggest.cpp`.
  `DicNode::forwardInputIndex`, `updateInputIndexG` and `addCost` are all **private**, and
  `friend class Weighting` is the only friend. It needs a new public setter or a new friend in
  `dic_node.h`: three files, one of them a loosening of `DicNode`'s encapsulation.
- *The ordinal* — thread a defaulted branch index — runs through `Weighting`, which is **already**
  the friend, so it never touches `dic_node.h`. It costs `suggest.cpp`, `suggest.h`, `traversal.h`
  (one new non-pure virtual defaulting to 1, so typing's traversal is untouched), `weighting.h` and
  `weighting.cpp`, plus the typing weighting if `getMatchedCost` is pure virtual there.

So the ordinal is the cleaner route after all, and the first draft recommended the wrong one. The
honest envelope is **three files at best, five or six for the shape that does not weaken
encapsulation** — against the one the rule permits. Dominance and any divisor change are on top.

Olda approved the five-or-six-file ordinal route on 2026-12-13, with that figure in front of him.
Approach 2 stays on the shelf as the fallback if latency turns out unreachable; it needs no upstream
file at all.

## The harness cannot measure latency today, and that is a prerequisite

The instrumentation runs on `debugNoMinify`, which is `isDebuggable = true`. AGP derives the native
build type from `isDebuggable`, not from `isJniDebuggable`, so the library under test is built
`NDK_DEBUG=1` at `-O0` — roughly fifteen times slower. Latency measured there means nothing.

`runTests` is not debuggable and does get `-O2`, but it is also unsigned, `testBuildType` is set
globally to `debugNoMinify`, and several existing tests key their known-failure skips off
`BuildConfig.BUILD_TYPE == "runTests"`. So this is not only the `run-as` problem the first draft
described: reading the fixture from the app's external files directory solves reading, not
installing or signing. Whether `runTests` gains a signing config, or a new unminified
non-debuggable test variant appears, or `testBuildType` moves, is the first thing the plan has to
answer, and it decides whether this step is an afternoon or a build-config detour.

### What one decode means

The budget is 50 ms p95 "per decode", and the harness and the app do not agree on what that is. The
harness decodes each dictionary **sequentially** inside one call per gesture; the app runs one beam
per dictionary group in **parallel** coroutines, and `shouldNodeLevelCache` is false so the real
keyboard re-decodes from the root on every sampled batch. A harness sum over two dictionaries is
roughly twice the app's wall clock, so the same `K` can pass one reading and fail the other.

**The figure to defend is the app's: the slowest single beam, not the sum.** That is what a person
waits for. The harness should therefore report per-dictionary timings rather than a per-gesture
total, which is a small change and belongs with the variant fix.

## When the work is done

Put to Olda on 2026-12-13 as a proposal and not contested, so it stands as my call rather than his
decision. It exists because without it the plan cannot tell whether it is one pass or a loop, and
because the instrumentation that answers it — a per-length recall breakdown and a duplicate-rate
line — is cheap up front and expensive to retrofit after a run.

- **Recall at 10+ moves and top-3 reaches engine 2's 0.824**: the approach has done its job.
- **Recall at 10+ moves and top-3 still lags**: an iteration, not an ending. The `CT_OMISSION`
  escape hatch is the next lever, and it needs no upstream file.
- **Recall at 10+ does not move**, with dominance in place and the normalization probe already run:
  the diagnosis was wrong, and that is a finding to write down rather than a dial to turn.
- **Latency fails at every workable `K`**: approach 2, not tuning.

None of this changes anyone's keyboard while it happens. `SwipeEngineChoice.AUTO` deliberately does
not route to `POLICY`, so the policy stays off unless it is selected by hand — Olda's decision of
2026-12-12, and the reason this work can be measured honestly instead of defended.

## What is left to the builder

- `K`, and the beam width beside it, derived from the keyboard's geometry and the latency budget —
  not from these 850 gestures.
- How `alignLetterCandidates` returns its candidates (a small fixed array is the obvious shape;
  nothing here needs a heap allocation per letter).
- Whether the candidates should be the `K` cheapest or the cheapest at `K` distinct frames; these
  differ when one frame dominates, and the second is what a DP actually wants.
- The shape of the dominance structure, given where it ends up being called from.
- The order of work, with the harness fix before any latency claim, and the normalization probe
  before the build.
