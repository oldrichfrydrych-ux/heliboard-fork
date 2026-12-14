# Native gesture policy — design

**Give HeliBoard's own C++ decoder back the gesture policy that AOSP removed**, so a swipe is
decoded by a beam search over the real `.dict` trie instead of over a separately built, capped,
275-second index.

This is the first piece of the SwiftKey-parity work
(`docs/superpowers/notes/2026-12-12-neural-swipe-landscape.md`). It carries no neural network, no
model file and no third-party licence. It is also the scaffolding a CTC encoder plugs into later, at
one virtual function, which is why it comes first.

## Intent, and why

Engine 2 — this fork's Kotlin SHARK²-style decoder — reaches **top-1 0.557 / top-3 0.719** on a real
`main_cs.dict`, and to get there it has to:

- build its own word index, which takes **275 seconds** of background CPU per dictionary change and
  cannot resume if Android kills it;
- cap that index at **100 000 words**, chosen on the latency budget, which throws away most Czech
  inflected forms;
- score against a flat frequency prior, with **no bigram context, no personal dictionary and no
  bilingual weighting**, because none of those live in its index.

All four are consequences of having built a second vocabulary beside the one the keyboard already
has. HeliBoard's native library already holds the real trie, the bigrams, the personal dictionary and
the multilingual weighting, and already has a beam search over them — `Suggest` — which it runs for
tap typing on every keystroke.

What it does not have is a **gesture** `SuggestPolicy`. `Dictionary`'s constructor asks for one:

```cpp
mGestureSuggest(new Suggest(GestureSuggestPolicyFactory::getGestureSuggestPolicy())),
```

and `getGestureSuggestPolicy()` returns `0` unless something calls
`setGestureSuggestPolicyFactoryMethod`. Google's `libjni_latinimegoogle.so` does. Nothing in this
repository does, so `Suggest`'s `TRAVERSAL`, `SCORING` and `WEIGHTING` are null pointers and the
first gesture ever swiped on a phone killed the keyboard — which is why
`GestureAvailability.nativeCanDecodeGestures()` exists.

**The surviving sources are far more complete than that absence suggests.** AOSP removed the policy
triple; it did not remove the gesture machinery the triple drives. Present and whole in this tree:

| what | where |
|---|---|
| stroke resampling into sampled points | `ProximityInfoStateUtils::pushTouchPoint`, `trimLastTwoTouchPoints` |
| motion features: speed, direction, beeline, double letters | `refreshSpeedRates`, `getDirection`, `getBeelineSpeedPercentile` |
| **per-frame probability distribution over keys** | `updateAlignPointProbabilities`, 205 lines, fills `mCharProbabilities[frame][keyIndex]` |
| its public accessor | `ProximityInfoState::getProbability(frame, keyIndex)` |
| plausible-keys filter per frame | `updateSampledSearchKeySets`, `getProximityTypeG` |
| gesture node state | `DicNodeStateInput`: per-pointer `mInputIndex`, `mPrevCodePoint`, `mTerminalDiffCost` |
| the frame-index jump | `DicNode::updateInputIndexG`, `DicNode_InputStateG` |
| two-finger gestures | `MAX_POINTER_COUNT_G = 2` |
| continuing a beam as the finger moves | `Suggest::initializeSearch`, `isContinuousSuggestionPossible`, `continueSearch` |

And the switch that turns all of it on is **in the policy itself**. `suggest.cpp:54-57`:

```cpp
const float maxSpatialDistance = TRAVERSAL->getMaxSpatialDistance();
traverseSession->init(..., maxSpatialDistance, TRAVERSAL->getMaxPointerCount());
```

`DicTraverseSession::initializeProximityInfoStates` then derives `isGeometric` from
`maxPointerCount == MAX_POINTER_COUNT_G`, with an AOSP comment apologising for the hack. **A policy
that returns 2 from `getMaxPointerCount()` enables the entire geometric pipeline by itself**, with
no edit to any file on the decode path.

So the work is: write the triple, register it, route to it, and measure it.

## Goals

1. **A gesture decodes through `Suggest` over the real `.dict` trie**, with bigram context, the
   personal dictionary and HeliBoard's bilingual locale weighting applied by the machinery that
   already applies them to tap typing — the locale weighting at the merge across dictionary groups,
   where it actually lives (see Risks).
2. **No separate index**: no 275-second build, no 100 000-word cap, no `swipe-index.bin`, nothing to
   rebuild when a dictionary is imported. (Engine 2 and its index stay in the build and keep
   working; this goal is about the new path, not about deleting the old one.)
3. **A measured top-1 / top-3 on Czech**, from a harness, **against engine 2 over the same gesture
   set in the same run**. A number or it did not happen. It has to be an on-device A/B, not a host
   number set beside the 0.557 already on record — see Measurement for why.
4. **Decode latency p95 under 50 ms** on the OnePlus CPH2493, measured, with the decode running
   during the gesture rather than after the finger lifts.
5. **Opt-in, and reversible from settings** without a rebuild: engine 1 (the sideloaded library) and
   engine 2 (Kotlin) both keep working and keep their current behaviour for anyone who has them
   selected.
6. **Native unit tests that can actually be run**, on the PC, in seconds — over the pure functions
   this design deliberately extracts, not over a whole decode. See The test harness for what that
   does and does not cover.

## Non-goals

- Any neural network, model file, ExecuTorch dependency or CTC. The seam for them is identified
  (`getMatchedCost`) and deliberately left alone.
- Multi-word gestures (a stroke through a space). `CT_NEW_WORD_SPACE_OMISSION` exists and the
  traversal can enable it later; v1 returns false.
- Deleting engine 2, its index builder, its foreground service or its settings.
- Tuning the gesture scoring constants to their optimum. v1 ships defensible starting values and the
  instrument to tune them; the tuning is its own piece of work.
- The recorded-gesture test set Olda has yet to record (Phase 1 of the task brief).
- Resuming or fixing the engine-2 index build. If this lands, that problem stops mattering.
- Surfacing the literally-traced string when no dictionary word fits. It cannot be done within this
  change's budget — see `getMostProbableString` in the Scoring table.
- A missing-accent penalty. v1 decodes on the base keys and lets the dictionary supply the accented
  form, as the task brief chose and as tap typing already behaves.

## Anti-goals

Things that would make this a failure even if the numbers came out well:

- **A keyboard that crashes or freezes on a gesture.** This is C++ called from the batch-input
  thread while a finger is moving, where no Kotlin `catch` helps. A null dereference here already
  killed this keyboard once.
- **Silently taking gesture typing away from someone who has the sideloaded library.** Engine 1 must
  keep priority wherever it is selected.
- **Changing what a gesture does without the user choosing it.** `Suggest.kt` currently lets engine 2
  answer only when the native path returned nothing. Registering a policy makes the native path
  answer, which would demote engine 2 **silently** — see Routing below.
- **Scattering the change through upstream files.** `CLAUDE.md` requires new work in new files so
  `git merge upstream/main` stays possible.
- **Claiming accuracy from an instrument that leaks.** `2026-12-08-swipe-weight-sweep.md` records a
  sweep whose index contained the answer key. This design's harness reads real `.dict` files
  precisely so that cannot recur.

## Constraints

- **GPL-3.0-only**, notices intact. Every new C++ file carries the GPL-3.0-only SPDX line; the AOSP
  Apache-2.0 headers on files we touch stay exactly as they are.
- **No `INTERNET` permission.** Nothing here wants the network.
- **Upstream mergeability.** New files under `app/src/main/jni/src/suggest/policyimpl/gesture/`, a
  directory that already exists and holds only the factory. Two upstream files change, both
  minimally: see Registration.
- **ndk-build, with an explicit source list.** `app/build.gradle.kts` points `externalNativeBuild` at
  `src/main/jni/Android.mk`, which includes `NativeFileList.mk`. That list is explicit, not a glob,
  so new sources must be named in it. ABIs built: `armeabi-v7a`, `arm64-v8a`, `x86`, `x86_64`.
- **The native unit tests in this fork cannot be run today.** `app/src/main/jni/tests/` holds 21
  gtest files and `run-tests.sh` needs the AOSP build system (`mmm`, `gettop`, `$ANDROID_HOST_OUT`),
  which a Gradle project does not have. `HostUnitTests.mk` proves the sources compile on a host; only
  the build that drives it is missing. This is why goal 6 exists.
- **`ProximityInfo` cannot be built on a host.** Its only constructor is
  `ProximityInfo(JNIEnv *, …, jintArray proximityChars, …, jfloatArray sweetSpotRadii)`
  (`proximity_info.h:31`), and the arrays it wants are computed in Java. `DicTraverseSession`'s
  constructor also takes `JNIEnv *` and a `jstring`, though its body ignores both. So an earlier
  draft's claim that "`getMatchedCost`'s alignment … and the scoring are all pure functions of a
  `ProximityInfoState` and a `DicNode`, and both are constructible on a host" was **wrong**, and the
  existing host tests dodge the problem — they cover `geometry_utils`, `char_utils`, `dic_node_pool`
  and `trie_map`, nothing that instantiates a `ProximityInfo`. This is what forces the alignment
  search into a pure function of its own and moves every accuracy number onto the device.
- **A `.dict` cannot be opened on the JVM**, so the existing `RecordedBatchReplayTest` harness cannot
  reach this decoder. Measurement runs either on the device or through the new host harness.
- **The recorded gestures live outside the repository**, at
  `C:/Users/Oldas/AndroidStudioProjects/tactus-gesture-data/2026-11-29-swipe-decoder/`, pointed at by
  a disarmed `.superpowers/swipe-data-dir.txt.off`. No recording ever enters the repo.
- **The layout is bilingual Czech QWERTZ**, three letter rows, no persistent number row, serving
  Czech and English at once with no language switch. Both dictionaries are live in one beam.

## Approaches

Three ways to get a beam over the real trie were considered. Olda picked **A** on 2026-12-12.

### A. Rebuild AOSP's gesture policy triple — **chosen**

`GestureTraversal`, `GestureScoring`, `GestureWeighting` in `policyimpl/gesture/`, registered through
the existing factory, driving `Suggest`'s existing beam.

- **Gets for free:** the trie walk, node pooling, the priority queue, pruning, caching, the
  during-gesture continuation, bigram language cost, the personal dictionary, and the bilingual
  locale weighting. All of it is the same machinery tap typing uses, already tuned and already
  shipping.
- **Costs:** gesture scoring constants have to be invented, because `ScoringParams` carries tap
  values only — upstream's own comment is `Numerically optimized parameters (currently for tap
  typing only) … TODO: explore optimization of gesture parameters`. And the AOSP policy interfaces
  are undocumented, so each of the 16 `Traversal` methods is a decision.
- **Later friction:** a CTC decoder wants blank state on the node, which `DicNode` has no room for.
  That is real, and it is the reason C stays on the table.

### B. Expose the trie through JNI and keep the scoring in Kotlin

Engine 2 keeps its beam and its scorer; `WordIndex` is replaced by JNI calls that walk the real
`.dict`.

- **Gets:** the smallest C++ surface, and — the real attraction — the scorer stays on the JVM where
  the existing test harness and the whole replay instrument keep working. Kills the index and the
  cap.
- **Costs:** bigrams, the personal dictionary and the bilingual weighting are all inside the native
  `Suggest` path and would each have to be exposed and reimplemented. And a JNI call per beam
  expansion means thousands per decode, at a per-call cost nobody here has measured — a latency
  unknown we would be designing around rather than measuring.
- **Rejected because** the accounting item that makes this whole piece worth doing — all Czech forms
  *plus* bigrams *plus* the personal dictionary *plus* bilingual weighting — is exactly what B does
  not get.

### C. Our own native beam, in new files, behind a new JNI call

No AOSP policy interfaces at all: a new native entry point that walks
`DictionaryStructureWithBufferPolicy` with our own beam, our own pruning and our own node state,
surfaced as engine 3 behind `SwipeEngine`.

- **Gets:** total freedom in node state, so CTC blank state is trivial; zero coupling to interfaces
  that have not been exercised in a decade; new files only; the existing routing untouched.
- **Costs:** reimplements the beam, the pruning, the bigram lookup, multi-word handling and the
  continuation caching that `Suggest` already does.
- **Kept, not chosen.** If A's constants cannot be made to work, or when the CTC node state starts
  fighting `DicNode`, C is the escape. A's policy is a thin layer — three classes of mostly
  one-line methods — so replacing it is not a rewrite. That reversibility is part of why A is safe
  to try first.

## The design

### Files

New, all under `app/src/main/jni/src/suggest/policyimpl/gesture/`, all GPL-3.0-only:

| file | what |
|---|---|
| `gesture_suggest_policy.h` | the `SuggestPolicy`, a singleton returning the three policy objects; mirrors `typing_suggest_policy.h` |
| `gesture_traversal.h` / `.cpp` | the `Traversal`: what may be expanded, when to stop, cache sizes |
| `gesture_weighting.h` / `.cpp` | the `Weighting`: the costs, and the adapter onto the alignment |
| `gesture_alignment.h` / `.cpp` | the alignment search, as a **pure function** of the per-frame probability maps — the only part of this a host test can reach |
| `gesture_scoring.h` / `.cpp` | the `Scoring`: the final score |
| `gesture_scoring_params.h` / `.cpp` | the constants, in one place, so a sweep has one file to edit |

### How a letter is priced, and why this is the whole design

In tap typing there is one input point per letter: `getForwardInputCount(CT_MATCH)` is 1, and
`addCostAndForwardInputIndex` advances the node's input index by one for every matched character. **A
gesture has thirty-odd sampled frames for a five-letter word, so that model is wrong**, and the
surviving interfaces say exactly how AOSP handled it:

```cpp
if (inputStateG.mNeedsToUpdateInputStateG) {
    dicNode->updateInputIndexG(&inputStateG);     // jump to a chosen frame
} else {
    dicNode->forwardInputIndex(0, getForwardInputCount(correctionType), ...);
}
```

`getMatchedCost` receives a writable `DicNode_InputStateG *`. So:

**`GestureWeighting::getMatchedCost` does the alignment.** Given the parent node's frame index and
the child node's code point, it searches forward over frames for the one that best explains this
letter, using `ProximityInfoState::getProbability(frame, keyIndex)` — the per-frame key cost
`updateAlignPointProbabilities` already computed, which returns `MAX_VALUE_FOR_WEIGHTING`
(10 000 000) for a key that frame does not support. It then fills
`inputStateG` — `mInputIndex` with the chosen frame, `mPrevCodePoint` with this letter,
`mTerminalDiffCost` with the cost of ending the word here, `mRawLength` with the stroke length
consumed — sets `mNeedsToUpdateInputStateG = true`, and returns the letter's cost.

That is the DP. The beam over the trie supplies the letter sequences; this function supplies the
alignment and the price. Everything else in the triple is bookkeeping around it.

**And it is the seam for the neural branch.** A CTC encoder changes exactly one thing: the cost comes
from `−log p(key | frame)` over a `32 × (K+1)` emission matrix instead of from `getProbability`. The
signature, the node state and the beam do not change. The two problems that arrive with it — the
encoder's fixed 32 frames against AOSP's variable `mSampledInputSize`, and the absence of any channel
to hand a matrix to the session — are named in the landscape note and are not solved here.

**The search itself lives in a pure function of its own**, `gesture_alignment.h` / `.cpp`, taking the
per-frame probability maps, a starting frame and a key index, and returning the chosen frame and its
cost. `getMatchedCost` is then the thin adapter that reads those maps off the session and writes
`inputStateG`. This is not tidiness: it is the only way any of this gets a unit test, for the reason
in The test harness below.

### How a Czech diacritic is priced, and the trap in it

`ProximityInfoState::getProbability(frame, keyIndex)` takes a **key index**, and the only way to get
one is `ProximityInfo::getKeyIndexOf`, which folds **`toLowerCase` and nothing else**
(`proximity_info_utils.h:41`). It does *not* fold to a base code point — unlike `getProximityTypeG`,
which folds with `toBaseCodePoint`, and unlike typing's own `getMatchedCost`, which calls
`CharUtils::toBaseLowerCase`.

On this layout — three-row Czech QWERTZ, diacritics on popup keys — **`č` is not a key**, so
`getKeyIndexOf('č')` returns `NOT_AN_INDEX`, which is `-1`. And `mCharProbabilities[frame][-1]` is not
absent: it is **the probability of skipping that frame**, written deliberately at
`proximity_info_state_utils.cpp:698`, negative-logged at `:818`, and documented at `:889` as
`mCharProbabilities[index0][NOT_AN_INDEX] is the probability of skipping this point`.

So the obvious implementation returns a cheap, plausible-looking number for every accented Czech
letter, and it is the wrong number. Nothing crashes and no test fails; Czech accuracy is just quietly
bad. Two requirements follow:

1. **`getMatchedCost` folds with `CharUtils::toBaseLowerCase` before the lookup**, as both of its
   neighbours already do.
2. **`getProbability` is never called with `NOT_AN_INDEX`.** The alignment function treats a key that
   is not on the layout as a hard miss, so a routing mistake shows up as a word that cannot win
   rather than as a word that wins cheaply.

The consequence is that **`česky` and `cesky` carry identical spatial cost**, and the tie is broken by
language cost alone — frequency and bigram context. That is the behaviour the task brief already
chose ("decode on the base keys, the dictionary supplies the accented form; it already works that
way"), and it is what tap typing does. So v1 adds **no** missing-accent penalty, and
`getErrorType` keeps returning `NOT_AN_ERROR`, which deliberately bypasses typing's
`MATCH_WITH_MISSING_ACCENT` machinery. If Czech top-1 turns out to be lost on accent ties, that
machinery is where to look next.

### `GestureTraversal`, method by method

`Traversal` has 16 pure virtuals. These are the decisions. Each is my call unless marked otherwise, and several want measurement
rather than argument — flagged **[measure]**.

| method | v1 | why |
|---|---|---|
| `getMaxPointerCount` | `MAX_POINTER_COUNT_G` (2) | **this is the switch.** It makes `initializeProximityInfoStates` pass `isGeometric = true`, which is what computes the char probabilities at all |
| `getMaxSpatialDistance` | `GestureScoringParams::MAX_SPATIAL_DISTANCE` | gesture frames sit between keys far more than taps do, so this wants to be looser than the tap value **[measure]** |
| `allowsErrorCorrections` | `false` | a gesture has no typos to correct; its error model *is* the per-frame distribution. Omission, insertion, transposition and substitution all off |
| `isOmission` | `false` | as above |
| `isPossibleOmissionChildNode` | `false` | unreachable with omission off; explicit so it cannot become reachable by accident |
| `isSpaceSubstitutionTerminal` | `false` | multi-word gestures are a non-goal in v1 |
| `isSpaceOmissionTerminal` | `false` | as above |
| `getProximityType` | `traverseSession->getProximityTypeG(dicNode, childCodePoint)` | the session's own gesture variant, which already loops over pointers and returns `MATCH_CHAR` / `UNRELATED_CHAR` |
| `needsToTraverseAllUserInput` | `false` | typing returns true, meaning no terminal before every input point is consumed. A gesture's last letter aligns *near* the stroke end, not exactly at the final frame, so true would reject almost every correct word. The "did this word reach the end of the stroke" question is priced instead, in `getTerminalSpatialCost` via `mTerminalDiffCost` **[measure]** |
| `canDoLookAheadCorrection` | `false` | look-ahead belongs to the error-correction model that is off |
| `shouldDepthLevelCache` | `false` | `isCacheBorderForTyping` is the only cache-border helper in the session, and it is typing's. Depth-level caching for gestures needs a border rule we do not have |
| `shouldNodeLevelCache` | `true` while the gesture is still growing | this is what makes `isContinuousSuggestionPossible` able to continue a beam at the next sampled batch instead of restarting at the root — i.e. goal 4's "decode during the gesture". The exact predicate is a builder decision; it must be false once the stroke is final **[measure]** |
| `getDefaultExpandDicNodeSize` | `DicNodeVector::DEFAULT_NODES_SIZE_FOR_OPTIMIZATION` | same as typing; no reason to differ |
| `getMaxCacheSize` | `GestureScoringParams::MAX_CACHE_DIC_NODE_SIZE`, with typing's low-locale-weight reduction kept | the single biggest latency dial, and the one the 50 ms budget will be met or missed on **[measure]** |
| `getTerminalCacheSize` | `MAX_RESULTS` (18) | the suggestion strip shows three; 18 is what typing keeps and gives the scoring room to reorder |
| `isGoodToTraverseNextWord` | typing's rule, on gesture thresholds | only reachable once multi-word is enabled; implemented now so enabling it later is one flag |

### `GestureWeighting`, beyond `getMatchedCost`

| method | v1 |
|---|---|
| `getTerminalSpatialCost` | the node's `mTerminalDiffCost` — the cost recorded at alignment time for ending here — plus a penalty for frames left unconsumed between the last aligned frame and the end of the stroke. **This is where "the word must explain the whole gesture" is enforced**, since `needsToTraverseAllUserInput` is false |
| `getTerminalLanguageCost` | `DISTANCE_WEIGHT_LANGUAGE × languageImprobability`, as typing does. The improbability already arrives from `DicNodeUtils::getBigramNodeImprobability`, so **bigram context costs nothing extra to obtain** |
| `getCompletionCost` | a per-character penalty for letters beyond the aligned frames, so a longer word is not free |
| `needsToNormalizeCompoundDistance` | `true`. Gesture candidates differ in length far more than tap candidates, and an unnormalised compound distance would hand every decode to the shortest word |
| `getOmission/Insertion/Transposition/Substitution/AdditionalProximity/TerminalInsertion/SpaceOmission/SpaceSubstitution` cost | `MAX_VALUE_FOR_WEIGHTING` | unreachable with corrections and multi-word off; returning the maximum rather than 0 means a routing mistake shows up as a word that never wins, not as a cheap wrong answer |
| `isProximityDicNode` | `false` | there is no proximity-character notion in the gesture model |
| `getErrorType` | `ErrorTypeUtils::NOT_AN_ERROR` for `CT_MATCH` and `CT_TERMINAL` | a gesture match is not a correction, so it must not be counted as one — the error type feeds the auto-correct threshold |

### `GestureScoring`

| method | v1 |
|---|---|
| `calculateFinalScore` | typing's shape — a base score plus per-input score scaled by the normalised compound distance — on gesture constants. Must produce scores comparable to what the strip already shows, because `Suggest.kt` mixes these results with other sources **[measure]** |
| `getMostProbableString` | **adds nothing in v1.** An earlier draft wanted to surface "what the finger literally traced" when no dictionary word fits. There is no such hook: `SuggestionsOutputUtils::outputSuggestions` calls it unconditionally after the terminals (`suggestions_output_utils.cpp:75`). And it would be thrown away anyway — `DictionaryFacilitatorImpl.kt:554-567` drops any batch-mode main or user-history suggestion over two characters that fails `dictionary.isInDictionary(word)`, under an upstream comment that says `"garbage" words are produced when glide typing`. Making it work needs a third upstream file and a rule for what score a non-word carries so it cannot outrank real words. Out of scope |
| `getAdjustedWeightOfLangModelVsSpatialModel` | **`1.0f`**, which is what `TypingScoring` returns (`typing_scoring.h:39-43`) — a hardcoded constant, not an adjustment. An earlier draft said "the passed-through weight, unadjusted"; there is no weight parameter in the signature to pass through, so that was wrong twice over. This matters more than its one line suggests: `DictionaryFacilitatorImpl.kt:508` passes `NOT_A_WEIGHT_OF_LANG_MODEL_VS_SPATIAL_MODEL` (−1) on every call, so this method always runs, and its return value scales language cost against spatial cost in every candidate's final score. The native side writes it back into a **shared** `FloatArray`, so whichever locale group finishes first sets it for the others. It is the single biggest lever on cross-language ranking **[measure]** |
| `getDoubleLetterDemotionDistanceCost` | from the node's `DoubleLetterLevel`, which `getBeelineSpeedPercentile` already computes — this is how *hello* beats *helo* when the finger slows on the l |
| `autoCorrectsToMultiWordSuggestionIfTop` | `false` | multi-word is off |
| `sameAsTyped` | `false` | there is no typed word in a gesture |

### Registration

`Dictionary`'s constructor fetches the policy when the dictionary is created, so registration must
already have happened — and a self-registering static initialiser in one of our own translation units
is **not reliable**, because `Android.mk` builds `libjni_latinime_common_static` first and a linker
may drop an archive member nothing references.

So: a **three-line fallback in `gesture_suggest_policy_factory.h`**, the only upstream file on the
decode path that changes:

```cpp
static const SuggestPolicy *getGestureSuggestPolicy() {
    if (!sGestureSuggestFactoryMethod) {
        return GestureSuggestPolicy::getInstance();   // this fork's policy
    }
    return sGestureSuggestFactoryMethod();
}
```

The second upstream change is appending the new sources to `LATIN_IME_CORE_SRC_FILES` in
`NativeFileList.mk`. Both are append-only and should survive an upstream merge.

**But the rationale an earlier draft gave for this — "if Google's library calls the setter, it wins" —
is wrong about how the blob is loaded.** `JniUtils.java:79-110` tries the user-supplied library,
then Google's system one, and loads this fork's own `libjni_latinime.so` **only if neither
appeared**. The two never coexist in one process. So `sGestureSuggestFactoryMethod` is never set by
anybody in our build, and the fallback never competes with anything.

The blob still keeps priority, then — but by *replacing our library wholesale*, not by winning a
race. The consequence is not cosmetic: **on a phone with the blob installed, our policy is not in
the process at all.** `nativeCanDecodeGestures()` is true, our C++ is absent, and a user who selected
`POLICY` would be decoding with the blob while the settings screen told them otherwise — the exact
anti-goal about silently changing what a gesture does, and it would invalidate any engine-1-against-
policy comparison on a single install. So `POLICY` must **detect and refuse**: when
`JniUtils.sHaveGestureLib` is true, the setting says the built-in policy is unavailable in this
process and names why, rather than quietly aliasing `NATIVE`.

**Checked on the phone, 2026-12-12: there is no sideloaded library on the OnePlus CPH2493.** So the
policy will be in that process, the spike is runnable there, and `POLICY` will not alias the blob on
the one device that matters. The detect-and-refuse behaviour stays in the design anyway: it is
correctness for any install, and `sHaveGestureLib` flips the moment a library is loaded from
Advanced settings.

How it was established, since it cannot be read directly — the build on the phone is `optimized`,
which is not debuggable, so `run-as` is refused and `/proc/<pid>/maps` is denied:

- `/system/lib64/libjni_latinimegoogle.so` and `/system/lib/libjni_latinimegoogle.so` do not exist,
  so the Google branch cannot succeed either way.
- `MainSettingsScreen.kt:95` shows the "Gesture data gathering" entry when
  `JniUtils.sHaveGestureLib && System.currentTimeMillis() < END_DATE_EPOCH_MILLIS + TWO_WEEKS_IN_MILLIS`.
  `END_DATE_EPOCH_MILLIS` is 1 Jan 2027 (`GestureDataScreen.kt:766`), so the right-hand side is true
  today, and `&&` evaluates the flag first — visiting the screen loads `JniUtils` and runs its static
  initializer. The settings screen on the phone does **not** list that entry, so the flag is false.

Two caveats on the method. It stops working after mid-January 2027, when the date condition goes
false and the entry disappears for everyone; re-check it then by another route. And it says nothing
about the engine-1 blob being *obtainable* — only that it is not installed now.

**A consequence for the task brief's Phase 1:** engine 1 cannot be benchmarked on this phone as it
stands. The brief's benchmark app is specified to run "against Tactus (engine 1 / 2 / 3)"; engine 1
is absent, so either that column is dropped or a library gets installed first — and installing it
makes our built-in library, and therefore engine 3, vanish from the process. **They cannot be
measured on one install at the same time.**

### Routing, and the thing that must not happen silently

`Suggest.kt:308` reads:

```kotlin
val nativeResults = if (GestureAvailability.nativeCanDecodeGestures()) …
val suggestionResults = SwipeTyping.resultsFor(…, nativeResults.isNotEmpty()) ?: nativeResults
```

Engine 2 answers only when the native path returned nothing. **The moment a policy is registered the
native path starts returning words, so engine 2 would be demoted for every existing user without
anyone choosing it** — an anti-goal. And `nativeCanDecodeGestures()`, which asks "is Google's blob
here", would be answering a question it no longer poses: the real question at that line is "is it
safe to call native", and with a policy registered it always is.

The design therefore splits the one question into two and makes the new path opt-in:

- `GestureAvailability.nativeCanDecodeGestures()` keeps its current meaning and its current name —
  *the sideloaded library is present*. Its doc comment, which explains the SIGSEGV, is still true and
  stays.
- A new `GestureAvailability.builtInPolicyPresent` constant states that this build carries a gesture
  policy, parallel to the existing `BUILT_IN_ENGINE_PRESENT`.
- `SwipeEngineChoice` gains **`POLICY("policy")`**, and **`AUTO` does not change**: it stays the
  sideloaded library if it is there, else the Kotlin decoder. `POLICY` is reachable only by being
  selected. **Olda's decision, 2026-12-12**, and the phone is the reason: there is no blob on it
  (see Registration above), so an `AUTO` that preferred the policy would have nothing to fall back
  to — the policy would become what decodes every swipe the moment this merged, before measurement
  run 3 has been walked. That is the anti-goal about silently changing what a gesture does. The cost
  of the choice is that the work can land dark and someone has to remember to turn it on; that is
  the smaller risk, and run 3 is when it gets turned on.
- The enum's current single question — "may the built-in Kotlin decoder answer, given the native one
  did or did not" — still does not fit three engines, so it grows a second: "may the native path be
  called at all". `POLICY` needs that regardless of what `AUTO` does.

**There is no settings row today — found while planning, 2026-12-12, and it changes what "opt-in"
costs.** `PREF_SWIPE_ENGINE` exists in `Settings.java:137`, has a default in `Defaults.kt:125`, is
read by `SwipeTyping.choice()` (`SwipeTyping.kt:116`), and has a `Setting` with a `ListPreference`
and three translated options in `GestureTypingScreen.kt:76-83`. But that key appears in **no
screen's `items` list** — `GestureTypingScreen`'s list (`:49-63`) does not include it — so the row
is never composed. The phone confirms it: the Gesture Typing screen shows seven rows and no engine
picker.

So the engine choice is unreachable from settings as it stands, and **goal 5 is not met by the
existing code**. Worse, it collides with the routing decision above: `POLICY` off until selected,
with no way to select it, is a policy that can never run. Surfacing that row is therefore part of
this change, not a tidy-up — and it is the one step without which every other step lands dark.

Adding it also makes `NATIVE` and `BUILT_IN` reachable for the first time, which is a change to
existing behaviour that nobody asked for. That is acceptable and in the spirit of goal 5, but it
means the row's options must be correct for a phone with no sideloaded library: `NATIVE` on this
phone selects an engine that cannot answer. Whether it is hidden, disabled with a reason, or left
selectable and simply silent is a builder decision; silently selectable is the one option the
anti-goals rule out.

The row then carries a fourth option, and the new string goes in `values/strings.xml` **and in
`values-en-rGB`, `-rAU`, `-rCA` and `-rIN`**, per `CLAUDE.md`: the phone's locale list resolves
`en_CZ` to `values-en-rGB`, so an English string added only to the default file renders in American
spelling.

**One more trap in the pricing path, same vintage as the diacritic one.**
`ProximityInfoState::getProbability` is **declared** as `getProbability(const int index, const int
charCode)` in `proximity_info_state.h:184`, and **defined** as
`getProbability(const int index, const int keyIndex)` in `proximity_info_state.cpp`, where it looks
the argument up directly in `mCharProbabilities[index]`. The declaration's parameter name is wrong.
A builder reading only the header passes a code point, gets `MAX_VALUE_FOR_WEIGHTING` for nearly
every letter, and sees a decoder that returns nothing rather than one that is subtly wrong. The
alignment function's parameter is named `keyIndex` for this reason, and its tests pass key indices.

### The test harness (goal 6)

A new host build, in new files, that compiles the existing native sources and the existing
`app/src/main/jni/tests/*.cpp` with gtest, driven by CMake rather than AOSP's `mmm`:

- `app/src/main/jni/host/CMakeLists.txt` plus a short README on running it.
- It reuses `NativeFileList.mk`'s source list by parsing it, or restates it; the builder decides,
  but **the list must not be duplicated by hand** — two lists that drift is how a test suite starts
  lying.
- Upstream's `HostUnitTests.mk` is the evidence this works: those same sources already build as a
  host static library there.

**What it can and cannot cover.** `ProximityInfo` is not host-constructible (see Constraints), so the
harness cannot drive a decode end to end and cannot open a `.dict`. What it can cover is everything
that was deliberately pushed into pure functions:

- `gesture_alignment`'s search, against hand-written per-frame probability maps — including the
  `NOT_AN_INDEX` trap, which gets a test that fails if a key absent from the layout is ever looked
  up;
- `GestureScoring::calculateFinalScore`'s arithmetic, as a function of compound distance and input
  size;
- the terminal cost's unconsumed-frames penalty;
- every constant in `gesture_scoring_params.cpp`, pinned by a test so a sweep cannot change one by
  accident.

That is the part where silent arithmetic errors live, and it is enough to make the work test-first.
It is **not** enough to produce an accuracy number, which is why all three measurement runs below
are on the phone. An earlier draft also claimed this harness would unblock the weight sweep that
`2026-12-08-swipe-weight-sweep.md` records as blocked; it will not, because that needs a real `.dict`
open in the same process as the decoder. `androidTest` is where that sweep belongs.

### Measurement

Three runs, and none of them is optional, because goal 3 says a number or it did not happen. **All
three are on the phone**, for the reason above.

1. **An on-device A/B against engine 2, over one gesture set, in one run.** An instrumented test that
   decodes the same recorded gestures twice — once through the policy, once through engine 2 — with
   the same `main_cs.dict`, and reports top-1 and top-3 for each with a confidence interval and the
   sample size.

   An earlier draft wanted a host run over 1 872 Czech and 10 000 English gestures compared against
   the 0.557 / 0.719 already on record. **Those two numbers are not comparable.** The 0.557 comes
   from `2026-11-29-swipe-on-device-baseline.md`: **850** Czech gestures, on the phone, with the index
   truncated to the 100 000 cap. And engine 2 cannot be re-run on a host set at all, because a
   `.dict` cannot be opened on the JVM. One run, both engines, same gestures, or the headline number
   means nothing.

   The same draft called that corpus "clean labels". It is not: the fork's own
   `RecordedBatchReplayTest` docstring calls it "a development signal, not the baseline… not a
   quality claim" — other people's thumbs, and a set biased toward gestures that another decoder
   already accepted. It is the best available comparison and a poor absolute measure, and any number
   from it says so.

2. **Latency, same harness.** p50, p95 and max, with the beam continued during the stroke rather than
   run once at the end. The budget is 50 ms at p95. **Measure per gesture, not per beam**: the
   facilitator runs one `Suggest` per dictionary group concurrently (see Risks), so the number that
   matters is the wall-clock from sampled batch to suggestions with both locales live, on a phone
   that is also drawing the trail.
3. **Olda's thumb.** The device checklist that has never been walked: a Czech word with diacritics,
   `c-e-s-k-y` → `česky`, an English word in the same sentence as a Czech one, a tap, a scribble, a
   gesture off the edge of the keyboard, a layout switch mid-gesture. Replay numbers are a ceiling;
   this decides whether the feature is good.

Any accuracy claim names its harness, its sample size and its interval. Scoring constants are chosen
on the tuning split and reported on the held-out one, split by batch as
`2026-12-08-swipe-weight-sweep.md` learned to do.

## Calls I made, for checking

Settled here because a sensible builder could settle them without changing what gets built. Worth a
glance while reading, and any of them is cheap to overturn now and expensive later.

1. **The alignment search is a pure function** (`gesture_alignment`), with `getMatchedCost` as a thin
   adapter. Not tidiness: `ProximityInfo` needs a `JNIEnv`, so this is the only seam a test can
   reach.
2. **The host harness covers pure functions only, and all three measurement runs are on the phone.**
   It follows from the same constraint.
3. **`getAdjustedWeightOfLangModelVsSpatialModel` returns `1.0f` in v1**, matching `TypingScoring`,
   and carries a `[measure]` flag. It is the biggest cross-language lever, so v1 copies the known
   value rather than inventing one.
4. **`getMostProbableString` adds nothing in v1.** Making it work needs a third upstream file and a
   rule for what score a non-word carries; both are out of budget.
5. **No missing-accent penalty**, base folding with `CharUtils::toBaseLowerCase`, and
   `getProbability` is never called with `NOT_AN_INDEX`. The brief already chose base-key decoding;
   the rest is the bug this spec exists to avoid.
6. **`getErrorType` keeps returning `NOT_AN_ERROR`**, which deliberately bypasses typing's
   `MATCH_WITH_MISSING_ACCENT`. Follows from 5, and is the first thing to revisit if Czech top-1 is
   lost on accent ties.
7. **Measurement run 1 is an A/B in one run**, and the 0.557 / 0.719 on record is not used as the
   comparison number. It was measured on a different gesture set with a capped index.
8. **The replay corpus is described as a development signal, not clean labels**, following the
   fork's own harness docstring.
9. **`POLICY` detects a loaded sideloaded library and refuses**, rather than aliasing `NATIVE`. It
   cannot happen on the phone today, but it is correctness for any install.

The five `[measure]` flags in the `GestureTraversal` table mark the places where a starting value is
a guess that the instrument has to settle. They are not decisions, they are debts.

## What is left to the builder

- The exact alignment search in `getMatchedCost`: how far forward to look, whether to require
  monotonic frame advance, and how to price frames skipped between letters. The interface and the
  data source are fixed; the search is not.
- The `shouldNodeLevelCache` predicate, and how "the gesture is still growing" is known from the
  session.
- Starting values for every constant in `gesture_scoring_params.cpp`, with the reasoning recorded
  next to each. They will be wrong; they must be defensible and in one file.
- Whether the host harness parses `NativeFileList.mk` or restates it, and how a `.dict` fixture
  reaches it without entering the repository.
- Test order. The policy cannot be driven end to end until all three classes exist, so the first
  thing to build is the smallest useful spike: **register a policy whose traversal expands nothing,
  confirm a gesture reaches it on the phone and the keyboard survives.** That spike answers the one
  question this whole design rests on and that reading cannot settle — whether a decade-dormant
  geometric path still works. If it does not, stop and say so before writing the rest.

## Risks, named

- **The geometric code has not run in years.** AOSP removed the policy, so nothing has exercised
  `updateAlignPointProbabilities` since. "The code is present" is not "the code is correct", and the
  spike above exists to find out early.
- **The invented constants may not have a good setting.** `ScoringParams`' own TODO says gesture
  parameters were never optimised upstream either. If the beam cannot be made to rank Czech words
  sensibly, approach C is the fallback and the work spent on the harness and the routing is not
  wasted.
- **Latency is unmeasured.** Typing's beam runs over 5–10 input points; a gesture has thirty-odd
  frames and an alignment search at every node. `getMaxCacheSize` is the dial, and the 50 ms budget
  may cost accuracy — as it already did when engine 2's cap was set at 100 000 rather than 150 000.
- **Two dictionaries, and they do not meet in the beam.** An earlier draft said Czech and English
  "compete at every step on one set of constants". They do not:
  `DictionaryFacilitatorImpl.getSuggestionResults` runs **one `Dictionary`, and therefore one
  `Suggest` beam, per dictionary group, in parallel coroutines** (`:510-529`), then merges the
  results by score with `weightForLocale` applied per group. So they compete **at the merge**, on
  final-score comparability and the locale weight.

  Two consequences, and both move work out of `gesture_scoring_params.cpp`:
  **`calculateFinalScore` has to produce numbers comparable across groups**, or the merge ranks by
  an artefact; and `getMaxCacheSize(inputSize, weightForLocale)` is called once per group, so the
  latency budget is the maximum over concurrent beams, not one beam's cost. Cross-language ranking is
  then as much a `weightForLocale` and final-score problem as a scoring-constants one — and
  `getAdjustedWeightOfLangModelVsSpatialModel`, written back into a shared `FloatArray` by whichever
  group finishes first, sits right in the middle of it.

  FUTO measured that a frequency prior does not transfer between languages. This design inherits that
  problem and does not solve it; it only now knows where the problem lives.
