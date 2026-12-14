# Native gesture policy — the decisions taken while building it

Every call made on Olda's behalf during the eight tasks of
[the plan](../plans/2026-12-12-native-gesture-policy.md), and the findings from the final review
that were deliberately not acted on. Each line says what was decided, why, and what it costs if the
decision is wrong.

This lived in the plan's scratch ledger, which is git-ignored and is deleted when the plan closes.
It is here instead because a decision nobody can find later is a decision nobody made.

The ones most likely to matter, if you read nothing else: **46** (the frame-skip cost), **52** (where
the normalisation fix had to go), **48** (the A/B compared unequal vocabularies), **21** (a third
upstream native file was touched), **42 and 44** (a wrong conclusion and its correction).

## Rulings

1. T3 writes the six session-free Traversal methods (getMaxPointerCount, needsToTraverseAllUserInput, getTerminalCacheSize, getDefaultExpandDicNodeSize, getMaxSpatialDistance, getMaxCacheSize) as inline bodies in gesture_traversal.h from the start, not in the .cpp — because T4's host tests must reach them and gesture_traversal.cpp includes dic_traverse_session.h, which wants jni.h. T4 step 1 anticipates this; doing it in T3 avoids restructuring later. Cost if wrong: an uneven split, some methods inline in the header and the session-taking ones in the .cpp. Cosmetic.

2. Scoring::calculateFinalScore takes only floats, ints, bools and an ErrorType — no session — so it is host-callable in principle, but GestureScoring's other methods need DicNode's full header. Extract the arithmetic into a free function in gesture_scoring.h, as the plan's T6 step 3 already permits, and test that. Cost if wrong: one more free function than strictly needed.

3. no host C++ toolchain on this machine — NDK clang defaults to x86_64-w64-windows-gnu but has no host libc++ (`#include <cstdio>` fails), and there is no cmake outside the SDK, no MSVC, no MinGW. The gtest harness therefore builds for arm64-v8a with the SDK's cmake 3.22.1 + the NDK toolchain file and runs on the phone over adb, in one command, ~20s cold. Deviates from goal 6's "on the PC" in letter; keeps its purpose, and adds that results come from the shipping compiler and ABI. Cost if wrong: unit tests need the phone attached, coupling a unit-test cycle to hardware. Installing MSVC Build Tools or MinGW would restore a PC-only harness with only a toolchain change — that is Olda's call, being a new dependency on his machine.

4. FINAL_SCORE_BASE and FINAL_SCORE_PER_INPUT are float, not int as the plan's Interfaces said. They mirror TYPING_BASE_OUTPUT_SCORE (1.0f) and TYPING_MAX_OUTPUT_SCORE_PER_INPUT

5. C++17, not the plan's stated C++11. Android.mk sets no -std=, so ndk-build takes the NDK r28 default, which is 17; the plan's Tech Stack line was an assumption. The NDK's googletest also needs at least 14. Cost if wrong: none found — the harness and the production build now agree.

6. CMakeLists.txt and run-tests.sh were written in step 1 with the test, not in step 4, because RED cannot be observed without something to build with. Build scaffolding, not production code. Cost if wrong: none.

7. added app/src/main/jni/host/run-tests.sh, which the plan's file list did not name. It is what makes the harness one command across the seven remaining tasks, and it carries three things that are easy to get wrong twice: the pinned NDK, the Git Bash path conversion (off for adb's device paths, on for cmake's source paths, local push path converted by hand), and wiping a cmake cache configured against another NDK. Cost if wrong: one more small file to maintain.

8. added .gitattributes with `*.sh text eol=lf`, a repo-level file the plan did not name. core.autocrlf=true here, and with no attribute a fresh checkout hands bash a CRLF script; bash does not strip the \r, so a variable holds "\r", a path built from it points nowhere, and the script fails claiming the SDK is missing. Verified by running a CRLF copy. It also fixes upstream's own app/src/main/jni/run-tests.sh. Cost if wrong: a top-level file that may conflict if upstream ever adds one — one line, trivially merged.

9. the plan's run command for the native tests (`./build/host-gtest/gesture_host_tests

10. alignLetter also rejects a negative fromFrame, which the plan's test list did not name (it named only fromFrame == sampledInputSize). The guard is one condition and the alternative is reading mCharProbabilities out of bounds. Added a test for it. Cost if wrong: none.

11. added two tests beyond the plan's seven — a letter beyond ALIGNMENT_LOOKAHEAD_FRAMES cannot be placed at all, and a nearer frame wins a tie on probability. Both pin behaviour a measurement will want to argue with (the lookahead edge is what keeps the search linear; the tie-break is the only thing COST_SKIPPED_FRAME does when probabilities are equal), and neither was covered. Cost if wrong: two tests to change when a sweep changes the behaviour, which is the point.

12. terminalDiffCost is `(sampledInputSize - 1 - frame) * COST_UNCONSUMED_FRAME` — linear in the frames after the chosen one, zero on the last frame. The spec left the formula to the builder. Linear, not quadratic, because the finger genuinely under-draws the end of a long word and the cost should not explode; zero on the last frame because a word that explains the whole stroke owes nothing. Cost if wrong: the single biggest lever on short-word-wins-long-stroke errors, and the first thing to sweep if top-1 shows truncated words.

13. the stub's getMaxSpatialDistance and both cache sizes are REAL values, not the 0 the plan's step 5 asked for. Two reasons found by reading, not by guessing. getMaxSpatialDistance is handed to initializeProximityInfoStates alongside getMaxPointerCount, so zeroing it would stop the per-frame probability computation the spike exists to exercise -- it would survive by never doing the work. And a cache size of 0 makes DicNodePriorityQueue::copyPush skip its `getSize() < mMaxSize` branch and call betterThanWorstDicNode, which calls top() on an EMPTY std::priority_queue: undefined behaviour whose crash would read exactly like the crash this spike is hunting. The deliverable is unchanged -- the stub still expands nothing, by getProximityType returning UNRELATED_CHAR and every weighting cost being MAX_VALUE_FOR_WEIGHTING, which is two independent reasons rather than one. Cost if wrong: if the real sizes let something through after all, a word appears in the strip and the spike note records that instead.

14. added GestureScoringParams::LOCALE_WEIGHT_THRESHOLD_FOR_SMALL_CACHE_SIZE = 0.99f

15. getMaxCacheSize returns the SMALL cache size for inputSize <= 1, the opposite of typing, which returns its LARGEST there (MAX_CACHE_DIC_NODE_SIZE_FOR_SINGLE_POINT = 310) because one tap constrains nothing. A gesture is the other way round: one sampled frame cannot carry a word, and a tap belongs to the typing policy anyway, so a wide beam there buys nothing and costs latency. Cost if wrong: a very short flick decodes worse; it shows up in the measurement.

16. getDefaultExpandDicNodeSize is defined in gesture_traversal.cpp, not inline in the header -- refining the earlier six-inline ruling. Inlining it means including dic_node_vector.h, which includes dic_node.h, in every unit-test translation unit, for a number that is a vector reserve() hint and carries no logic. Cost if wrong: none; a host test that wants it can call the out-of-line one.

17. GestureSuggestPolicy::getInstance() uses a function-local static rather than typing's static data member, so the plan's file list stays exact (no gesture_suggest_policy.cpp for one line). Thread-safe since C++11, and the policy is stateless. Cost if wrong: one guard-variable check per suggest call, not per node.

18. GestureAvailability's new constant is BUILT_IN_POLICY_PRESENT, not the plan's

19. the routing entry point is SwipeTyping.nativeMayBeCalled(policyPresent, libraryPresent), not SwipeEngineChoice called directly from Suggest.kt as the plan's step 7 wrote it. Suggest.kt is an upstream file on the decode path; routing through SwipeTyping keeps the preference read, its default and its `catch (Throwable)` in the one place that already owns them, and keeps the upstream change to a single expression (CLAUDE.md: minimise edits to shared files). The flags stay parameters because touching JniUtils.sHaveGestureLib loads a native library, which a unit test cannot. Cost if wrong: one more hop; the truth table is tested either way.

20. the native engine that cannot answer in this process is LABELLED in the list

21. added per-gesture logging the plan does not ask for (SwipeTyping routing line, GestureScoring native line) and made Android.mk link -llog in every variant, not only the debug ones — three rounds of "swipe does nothing" were spent guessing at a state the build could simply report, and the spec's three measurement runs need to see which engine answered anyway — costs a symbol table entry and one log line per decode; if wrong, it is noise in logcat and a trivial revert.

22. GestureScoring::getMostProbableString moved out of line into the .cpp — the log line needs <android/log.h>, which has no business in a header the host gtest build includes — costs one out-of-line call per decode, which is already the per-decode boundary.

23. the scribble and off-the-edge robustness cases stay unwalked and go to Task 8's tests rather than being chased by hand — a hand walk proves one instance, a test proves the class, and the policy demonstrably survives a real gesture now — costs the gap if those inputs crash before Task 8 lands, on a debug build only this phone runs. Task 3: Measured: the native policy provably runs (60 TactusGesture lines), engine=policy was selected the whole time with builtInAnswers=false, state=READY, locale=en_GB; the decode re-runs during the stroke every 90-200 ms with six parallel decodes per tick, so one gesture costs 24-36 policy invocations.

24. the brief expected six host tests to go RED and all six passed on first run — Task 3's ruling had already implemented those values to avoid the copyPush UB — so they went in as regression pins and the genuine RED came from the three new multi-word thresholds — costs a reviewer's trust if unsaid: those six pins never failed, so they prove wiring, not new behaviour.

25. shouldNodeLevelCache returns false against the spec's "true while the gesture is still growing" — continuous decoding was measured not to depend on it, Review Focus 4's layout switch is reachable and cannot be detected from a traversal, and typing ships false — costs a latency dial left off; if Task 7 misses the 50 ms budget this is the first thing to turn on, and turning it on first needs an accessor on ProximityInfoState, i.e. a third upstream native file.

26. the five pure dials extracted into GestureTraversalDials rather than linking gesture_traversal.cpp into the host build — measured: twenty undefined symbols across six translation units, because the singleton drags in most of the native decoder — costs one indirection, and the tests now pin the dials rather than the virtuals that delegate to them.

27. --system-header-prefix on suggest/core/ and utils/ instead of marking the whole include path SYSTEM — upstream AOSP headers do not build warning-clean and are not ours to fix, but gesture_alignment.h is header-only and its warnings are the ones worth keeping — costs silence on upstream headers, which is where we would not act anyway.

28. the three multi-word thresholds take typing's exact values (40 / 120 / 4) — "is this word probable enough to continue past" is a language-model question answered by the same model tap typing reads, and multi-word is off in v1 so no harness can reach them — costs nothing measurable now; they are the first thing to measure when multi-word is enabled, not the first thing to trust. Task 4: Finding: Review Focus 4 is reachable, not theoretical. PointerTracker.setKeyDetector (PointerTracker.java:244) swaps the key detector on live trackers without cancelling batch input; checkAndReturnIsContinuousSuggestionPossible (proximity_info_state_utils.cpp:904) compares coordinates only; ProximityInfoState assigns mProximityInfo after computing the flag and exposes no accessor. Closed by conservatism, not detection.

29. needsToNormalizeCompoundDistance is true, correcting the Task 3 stub which returned false with the reasoning "normalising by word length would charge long words twice" — that was wrong: dic_node_state_scoring.h:206 addDistance DIVIDES the compound distance by the input index when the flag is on — the spec's true was right — costs nothing; the stub's comment was the error and it is gone.

30. terminalCostForUnconsumedFrames lives in gesture_alignment.h, not gesture_weighting.h as the brief specifies — alignLetter computes exactly that number when it places a letter and the weighting charges it again at the terminal, and two copies of one rule drift apart on the first edit — costs a reader looking for it in the file the plan names; the weighting header says where it went.

31. getErrorType returns EDIT_CORRECTION in the default branch where typing returns NOT_AN_ERROR — those correction types are unreachable and already cost MAX_VALUE_FOR_WEIGHTING, so this is the same defensive stance as the costs: an error type of "no error" would let a routing mistake into isExactMatch and past the auto-correct threshold as though the decoder were certain — costs nothing reachable today.

32. getErrorType answers COMPLETION for CT_COMPLETION, which the spec's table does not mention (it names only CT_MATCH and CT_TERMINAL) — a completed word really is partly a guess and ErrorTypeUtils::isCompletion is what increments the node's completion count — costs a slightly higher auto-correct bar for completed words, which is the honest direction.

33. completionCost is charged on (inputIndex - inputSize + 1) — getCompletionCost runs before addCostAndForwardInputIndex forwards the index, so without the plus one the first character past the stroke is free and a word one letter too long ties with the word that fits — costs a reader one line of arithmetic; CT_COMPLETION forwards by 1 (weighting.cpp:190) so the charge really is per character.

34. getTerminalSpatialCost adds a term re-derived from the node's own input index on top of the recorded mTerminalDiffCost, and when the recorded value is MAX_VALUE_FOR_WEIGHTING (an unset node, per DicNodeStateInput::init) uses only the derived term — otherwise a terminal reached without passing through getMatchedCost either ends the stroke for free or becomes unreachable — costs double-counting if a path both records and re-derives; the two terms are the same rule, so the risk is a word charged twice for the same unexplained tail, which Task 7 would show as short words losing too often.

35. inputStateG.mRawLength is filled from the sampled length cache although nothing but DUMP_WORD reads it — DicNodeStateInput::updateInputIndexG takes the parameter and discards it — costs one subtraction per letter, against a debug dump of zeros misleading whoever turns FLAG_DBG on. Task 5: Verified: the production native build really compiled the new code rather than reporting up-to-date — gesture_weighting.o rewritten at 10:20 across all four ABIs (122 KB arm64), checked on the object files because the ndk-build task prints nothing on success.

36. gestureFinalScore uses a CONSTANT denominator and ignores inputSize, where the spec asks for typing's shape — the spec also asks for needsToNormalizeCompoundDistance true, and the two together normalise twice, since typing's inputSize-scaled denominator IS typing's normalisation (TypingWeighting returns false) — costs the per-input constant becoming an additive term rather than a scaled one; if Task 7 shows gesture scores sitting wrong against the other strip sources, this denominator is the dial, and the plan's own comparability test is the regression pin.

37. none of typing's promotions (exact match, perfect match, force commit) are applied — GestureWeighting::getErrorType answers NOT_AN_ERROR for every matched letter, so each promotion adds the same constant to every candidate and cannot reorder a gesture decode; it only shifts gesture results as a block against the other sources Suggest.kt mixes in — costs gestures possibly ranking too low against tap suggestions in the strip, which is a Task 7 measurement and a one-line fix.

38. getDoubleLetterDemotionDistanceCost returns 0.0f, but mDoubleLetterLevel is now plumbed from ProximityInfoState::getDoubleLetterLevel through inputStateG onto the node — the mechanism was complete and uncalled in this fork, and the plumbing is the half that can be done without inventing a number; the sign is a genuine design choice (demote when the finger did not linger, or promote when it did) and both readings rank differently — costs "hello" not yet beating "helo"; enabling it is one constant and one switch.

39. langModelVsSpatialModelWeight extracted as a free function rather than a literal in the method — it is the single biggest lever on cross-language ranking, written into a FloatArray shared across locale groups, so it gets a name and a test rather than being a 1.0f buried in an override — costs one indirection.

40. the checklist was walked with adb-driven touch events (input motionevent), not a finger — the implementer has no thumb and the brief still wants the walk; every point is a real event through the real input stack and mIsBatchMode was true, but the timing is machine-even and nothing from it is quoted as accuracy — costs nothing if wrong, since the spec's run 3 (Olda's thumb) is unchanged and still decides.

41. ALIGNMENT_LOOKAHEAD_FRAMES 12 → 8, derived from measurement (5-key stroke = 11 frames, longest key-to-key leg = 5 frames, keyboard diagonal ≈ 7 frames at ~165 px/frame), with 4 tried and rejected because it is built from the average rather than the longest leg — the change did NOT fix the two-letter cap and is kept on the placement-histogram evidence alone — costs a window that is still wrong in some direction; Task 8's A/B is what has the standing to move it, and its test pins the derivation not the number.

42. the two-letter beam cap is NOT fixed in Task 7 — the brief limits this task to constants that are orders out or signs that are wrong, and this is neither: two-letter nodes with trie children and finite costs are never expanded, with getProximityType called on a two-letter parent exactly zero times — costs the whole feature until it is fixed, and it must be fixed before Task 8, because an A/B over a decoder capped at two letters is a real number about nothing.

43. AKLOGE is compiled out at FLAG_DBG ?= false, so the absence of upstream index errors in logcat was discarded as evidence rather than read as confirmation — costs nothing; it stopped one wrong hypothesis from being called proven.

44. CORRECTION to the ruling above — the "two-letter beam cap" was an instrument artefact, not a defect: the per-placement probe saturated logcat and the dropped lines were read as zeros; with a low-volume probe the beam builds 3-, 4-, 5- and 6-letter candidates over 15-22 levels — the real defect is COST_UNCONSUMED_FRAME at 0.05 against per-letter costs of 0.1-12, confirmed by temporarily setting it to 1.0 and watching the strip go from two letters to three — costs nothing now that it is corrected in the note and the commit; it cost one wrong commit message, which stands in history with its correction.

45. COST_UNCONSUMED_FRAME left at 0.05 despite being ~2 orders out, where the brief says a constant that far out gets fixed — because the right value is not one to invent and mCharProbabilities[frame][NOT_AN_INDEX] already holds the per-frame skip cost on the correct scale, which the design spec marked a trap and which therefore needs its own argued change with a test — costs the feature staying unusable until that change lands, and it must land before Task 8's A/B.

46. COST_SKIPPED_FRAME and COST_UNCONSUMED_FRAME DELETED, not retuned, and replaced by the pipeline's own per-frame skip cost mCharProbabilities[frame][NOT_AN_INDEX] — the design spec marked that lookup a trap, but the trap is looking it up FOR A LETTER (a code point that is not a key); using it for a frame is what it is computed for, and it is the only number on the correct scale that is measured rather than invented — costs one extra probability lookup per frame stepped over, in the innermost loop, and latency is not yet measured; verified on the phone: h-e-l-l-o now commits "Hello" and c-e-s-k-y commits "Český" with diacritics.

47. a skip entry that comes back >= MAX_VALUE_FOR_WEIGHTING contributes nothing to the sum rather than poisoning it — ProximityInfoStateUtils writes the entry for every sampled frame so this cannot happen in production, and making it unreachable instead would turn a broken source into an undecodable stroke — costs a silently free skip if the contract is ever broken; the test helper strokeWithSkipCost exists so no test accidentally relies on the fallback.

48. the A/B compares UNEQUAL vocabularies — the policy walks the phone's two installed .dict tries, the Kotlin engine a 21,034-word index built for the fixture — rather than shrinking the policy's dictionary or rebuilding the index to match, because both would measure a configuration neither engine ships in, and the note leads with the asymmetry instead of hiding it — costs a gap (0.32 on top-3) that is an upper bound of unknown tightness, so the policy may be less far behind than it looks.

49. the latency measurement was taken on the runTests variant via a TEMPORARY, reverted edit to app/build.gradle.kts (applicationIdSuffix ".debug" + debug signing key, testBuildType "runTests"), not on debugNoMinify as the brief's commands assume — debugNoMinify is debuggable, so AGP builds the native library -O0 and the number came out 15x wrong — costs a measurement that cannot be reproduced by the brief's command line alone; the note carries the full procedure and the reason.

50. the latency test SKIPS the budget comparison on a debuggable build (Assume.assumeFalse on FLAG_DEBUGGABLE) rather than failing or asserting a looser bound — a red test that means "you built it debuggable" trains people to ignore it, and a looser bound would be an invented constant — costs a silent pass if someone only ever runs it debuggable; the report line and the skip reason both say so.

51. the report is written to logcat as well as to the app's files directory — the non-debuggable build is exactly the one whose latency matters and the one run-as cannot read — costs gesture-derived text in logcat during a test run; no recorded coordinates or user text are logged, only aggregate numbers.

52. C1 is fixed inside getDoubleLetterDemotionDistanceCost, which is a repurposing of a named hook — it is the ONLY method in the policy's surface that receives the terminal node, calculateFinalScore takes floats/int/bools, and the plan forbids changing a third upstream native file; upstream already adds its return straight onto the compound distance, so a distance correction is exactly what it is for — costs a surprising place to find the fix, mitigated by naming both jobs in the comment and leaving the double-letter deferral intact beside it. Final: fixed I2 (getTerminalSpatialCost charged the unexplained tail twice on every terminal reached from a match, and once on terminals reached through completions, so the doubling fell on the words that FIT the stroke) — the recorded term was deleted, not clamped. NO unit test: the composition needs a DicNode and a DicTraverseSession, neither of which the host harness can build; verified by tracing the data flow in the source and by re-running the A/B. Suite 47/47. Final: fixed I3 (app/src/main/jni/host/run-tests.sh was never tracked — .gitignore's blanket *.sh caught it — so a fresh clone could not run the 44-test harness the branch's verification rests on, while host/README.md told it to) — .gitignore negation plus git add, so it cannot be lost again by the same rule. Final: fixed I4 (completionCost was documented and named as a word total but the beam calls it once per completed character with a count that grows, so a k-too-long word pays the triangular sum) — the SHAPE is right and wanted; the contract was wrong. Renamed completionCostForCharacter, documented the quadratic total, runningPastTheStrokeCostsMoreThanOncePerCharacter RED→GREEN, suite 47/47.

53. I4's constant COST_COMPLETION_PER_CHAR stays at 0.02f although it is two orders of magnitude below the per-letter costs it competes with — raising it is tuning, and the only gesture set available is the one the A/B just ran on; tuning on it would be tuning on the test set — costs an over-extension term that does almost nothing today, with the work actually done by DicNode::compare's exact-match promotion; recorded in the function's own comment so a sweep finds it. Final: fixed M9, re-graded from Minor to Important by effect (the "gesture policy ran" line logged unconditionally once per decode per locale group in the OPTIMIZED build that lives on the phone — permanent instrumentation in a production build and a record of when its owner swipes) — one-shot static guard, so the proof survives and the stream does not.

54. the A/B was re-run after the fixes and the gap barely moved (top-1 0.378→0.388, top-3 0.500→0.519, marginal interval ±0.033, no paired test) — the reviewer's hypothesis that C1 and I2 explained the accuracy shortfall is NOT supported, and the note says so and treats it as evidence for the recall hypothesis instead — costs nothing if wrong except a wrong pointer for the next investigation; the raw numbers are in the note for anyone who wants to re-read them.

55. the reviewer's "declined to judge" list needs no behaviour change — the constant values and the double-letter sign are explicitly deferred to a sweep on a held-out split, the multi-word thresholds are unreachable in v1, the AUTO→POLICY routing is Olda's recorded decision, and whether a 0.3 top-3 gap is acceptable for merge is his call, not a code question — costs nothing; all four are surfaced in the final message rather than silently settled.

## Deferred minors

From the final review. Each is a real observation, graded by effect and left alone; none changes
what a person using the keyboard gets today.

- the pre-existing swipe_engine, _summary, _auto, _native and _builtin labels are in values/strings.xml only, not in values-en-rGB / -rAU / -rCA / -rIN. On this phone (locale list en_CZ, which Android resolves to values-en-rGB) three engine labels now resolve from -rGB and the other two fall back to values/. The text is identical either way, so nothing renders wrongly today; the cost is that a later edit to one copy can drift from the other. Backfilling the two old labels is a four-file change in upstream translation files and belongs to its own commit.

- M5 — static_cast<int> of an out-of-range float in gestureFinalScore is UB by the standard, and gesture_scoring_test.cpp:151 exercises it; arm64 and x86 both saturate to INT_MIN, which is the intended "ranked last", so there is no reachable wrong behaviour. A std::max clamp would cost nothing.

- M6 — gesture_traversal.h's comment says initializeProximityInfoStates passes isGeometric = (maxPointerCount > 1); the code is maxPointerCount == MAX_POINTER_COUNT_G. Equivalent while that constant is 2, and the test has it right.

- M7 — terminalCostForUnconsumedFrames is recomputed inside the innermost loop, so every candidate letter pays O(sampledInputSize - frame) lookups for a number used only at terminals. A suffix sum makes it O(1). Measured p95 7.8 ms against a 50 ms budget, so this is headroom.

- M8 — a two-pointer batch would degrade to an empty decode rather than a crash (getInputSize sums both states while the alignment bounds on state 0), unreachable in v1 and worth one line of comment.

- Review Focus 1 caveat — a one-frame stroke yields a CHEAP single-letter placement rather than "cannot place". Arguably correct, since frame 0 really is under the finger, but no test states which answer is wanted.

