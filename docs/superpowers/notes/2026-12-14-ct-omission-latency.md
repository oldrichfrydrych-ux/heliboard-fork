# CT_OMISSION: the hatch works and costs six times the budget

Measured on the OnePlus CPH2493, Android 16, `instrumented` variant (non-debuggable, `-O2` native),
over the same 850 labelled gestures every other native figure comes from.

| | baseline (Viterbi, committed dials) | with CT_OMISSION |
|---|---|---|
| decode p95, every dictionary summed | 37 ms | **240 ms** |
| decode p50 | — | **97 ms** |
| longest scribble | under the 500 ms bound | **525 ms** |
| spec budget | p95 < 50 ms | failed |

`latencyPerGestureWithBothLocalesLive` and `aScribbleIsBoundedWork` both failed as asserts, which is
the guard working: the budget is only applied to a non-debuggable build, and this was one.

**Recall was not measured.** Not "measured and flat" -- not measured at all, and the run cannot be
read back: AGP's connected-test task uninstalls the app afterwards, which deletes
`/sdcard/Android/data/cz.olda.keyboard.debug/`, taking `ab-report.txt` and the pushed fixtures with
it. The logcat copy the test also writes had already rolled over. So the only figures that survived
are the two the JUnit XML carries, above. Anyone repeating this should run the instrumentation by
hand -- `adb install -r` both APKs, then `am instrument` -- rather than through Gradle, so nothing is
uninstalled and the report can be pulled.

## Why it is slow, which is not a tuning problem

The gate is "a letter the stroke offers no placement", and that is true of most of the alphabet at
any given frame. So `isOmission` says yes for nearly every child of nearly every expanded node, and
`Suggest::processDicNodeAsOmission` then fetches **all** children of that child and charges and
weights each one. Every unsupported letter therefore buys a whole extra level of trie expansion, each
grandchild paying its own alignment search on top.

That is exactly the flood AOSP's own comment on `processDicNodeAsOmission` warns about -- "skipping
the current letter without any other conditions tends to flood the search DicNodes cache" -- arriving
as latency rather than as recall. The budget of one omission per word does not help: it bounds the
*depth* of skipping, not the *breadth*, and the breadth is where the cost is. Neither dial
(`MAX_OMISSIONS_PER_WORD`, `COST_OMISSION`) can reach a 6.5x overrun, so there is no sweep worth
running against this shape.

## The shape that should replace it

Do not route through CT_OMISSION at all. The expensive part is the extra expansion level, and nothing
needs it: the word does not have to *skip* to a grandchild, it only has to survive the letter it is
already on.

So make `GestureWeighting::getMatchedCost` return a finite penalty instead of
`MAX_VALUE_FOR_WEIGHTING` when `alignLetterAt` comes back `NOT_AN_INDEX`, bounded by the same
per-word budget, and leave the traversal's `isOmission` false. The semantics are the hatch's -- the
word survives a letter the stroke misses, at a price -- while the node count and the alignment-search
count are both unchanged, because the search that establishes "no placement" is the one
`getMatchedCost` already ran. The frame then advances by one as it does on any unexplained letter,
rather than standing still, which is a difference worth measuring but not obviously a worse reading:
a letter the finger never drew plausibly sat somewhere in the stroke.

Keeping the budget needs a counter that is not `getEditCorrectionCount`, since nothing calls
`addCost` with an error type on that path. The cheapest honest option is to carry it in
`DicNode_InputStateG` beside `mBranchIndex`, which already rides from the weighting to the node.

**What this run does establish**, and what the next one should not re-establish: the hatch is
reachable, it fires, the budget and the fold both behave, and 85 host tests plus 8 new ones cover the
pure layer. What it does not establish is whether skipping a missed letter buys any recall at all.
That question is still open and is the only reason to build the cheaper shape.

Branch `feat/gesture-omission`, commit `3eb5ba89`, unmerged and not to be merged as it stands.
