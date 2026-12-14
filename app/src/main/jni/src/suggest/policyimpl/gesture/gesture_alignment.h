/*
 * Copyright (C) 2026 The Tactus keyboard contributors
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

#ifndef LATINIME_GESTURE_ALIGNMENT_H
#define LATINIME_GESTURE_ALIGNMENT_H

#include <algorithm>

#include "defines.h"
#include "suggest/policyimpl/gesture/gesture_scoring_params.h"

namespace latinime {

/**
 * Which sampled frame of a stroke a letter belongs to, and what that costs.
 *
 * This is the whole gesture decoder in one function. Tap typing has one input point per letter, so
 * the beam advances the input index by one for every matched character. A gesture has thirty-odd
 * frames carrying five letters, so the beam instead asks this: given the frame the parent node
 * stopped at, where does *this* letter sit, and what does putting it there cost? The beam over the
 * trie supplies the letter sequences; this supplies the alignment and the price.
 *
 * It is a template on the probability source, and a pure function of its arguments, for one
 * reason: ProximityInfo's only constructor wants a JNIEnv and arrays computed in Java, so anything
 * that takes a ProximityInfoState cannot be unit-tested at all. Production passes a one-line
 * adapter over ProximityInfoState::getProbability; the tests pass a hand-written table.
 *
 * It is also the seam for the neural branch. A CTC encoder changes exactly one thing -- the source
 * of `probabilityAt` becomes -log p(key | frame) from an emission matrix instead of AOSP's
 * per-frame key distribution. This signature does not change.
 *
 * **Three decisions live here, all of them guesses with the right sign, all of them things a
 * measurement will argue with.** How far forward to look (ALIGNMENT_LOOKAHEAD_FRAMES: a letter
 * further away than that cannot be placed at all, which bounds the search to linear in frames
 * rather than quadratic). Whether frame advance is monotonic (it is: the search never looks before
 * the frame it was handed, so a word's letters are placed in stroke order). And what a skipped
 * frame costs -- which, since 2026-12-13, is not a decision here at all: it is
 * probabilityAt(frame, NOT_AN_INDEX), the -log probability the pipeline already computed that this
 * frame belongs to no key, from the speed and the straightness of the stroke at that point. It had
 * been a flat constant two orders of magnitude below the per-letter costs it was compared against,
 * which made abandoning a stroke cheaper than explaining it.
 */
/**
 * What a word pays for not reaching the end of the stroke.
 *
 * It lives here rather than in gesture_weighting.h, where the plan put it, because the alignment
 * search computes exactly this number when it places a letter and the weighting charges it again at
 * the terminal. Two copies of one rule drift apart on the first edit; this way the rule has one
 * home, and the weighting includes this header anyway for alignLetter.
 *
 * Clamped at zero, and that clamp is the whole reason this is a function. The obvious arithmetic,
 * sampledInputSize - 1 - lastAlignedFrame, goes negative as soon as the last letter lands at or past
 * the final frame -- and a negative terminal cost does not merely fail to charge a word for ignoring
 * the stroke, it pays the word a refund for doing so.
 */
template <typename ProbabilitySource>
inline float terminalCostForUnconsumedFrames(const ProbabilitySource &probabilityAt,
        const int lastAlignedFrame, const int sampledInputSize) {
    const float unreachable = static_cast<float>(MAX_VALUE_FOR_WEIGHTING);
    float total = 0.0f;
    for (int frame = lastAlignedFrame + 1; frame < sampledInputSize; ++frame) {
        if (frame < 0) {
            continue;
        }
        const float skip = probabilityAt(frame, NOT_AN_INDEX);
        if (skip >= unreachable) {
            continue;
        }
        total += skip;
    }
    return total;
}

class GestureAlignment {
 public:
    /**
     * The most placements one call will ever return, as a compile-time bound so the candidate array
     * can live on the stack. GestureScoringParams::MAX_ALIGNMENT_CANDIDATES is a runtime constant
     * and cannot size an array; it is the dial, this is the ceiling. A branch past this ceiling is
     * a miss rather than a silent truncation, so raising the dial beyond it loses placements
     * visibly -- see alignLetterAt.
     */
    // constexpr, not const: a test comparing against it odr-uses it, and an in-class const int has
    // no definition to link against. A constexpr static member is implicitly inline from C++17,
    // which is what both ndk-build and the host suite compile at.
    static constexpr int MAX_CANDIDATES = 8;

    struct Alignment {
        // The chosen frame, or NOT_AN_INDEX when this letter cannot be placed in this stroke.
        int frame;
        // What placing the letter there costs.
        float cost;
        // What ending the word there costs: the frames after it that no letter explains. With
        // Traversal::needsToTraverseAllUserInput false, nothing else prices them.
        float terminalDiffCost;
    };

    /**
     * Place one letter.
     *
     * `probabilityAt(frame, keyIndex)` returns the -log probability of that key at that frame, and
     * MAX_VALUE_FOR_WEIGHTING when the frame does not support the key -- exactly the contract of
     * ProximityInfoState::getProbability.
     *
     * `keyIndex` is a **key index**, never a code point. That distinction is easy to lose:
     * getProbability's declaration calls the parameter `charCode` while its definition calls it
     * `keyIndex` and looks it up directly, and mCharProbabilities[frame][NOT_AN_INDEX] is the
     * probability of *skipping* that frame. So a code point, or a letter that is not a key on this
     * layout, would come back as a cheap and entirely meaningless number. Hence the first guard
     * below: NOT_AN_INDEX is a hard miss and the source is never consulted.
     */
    template <typename ProbabilitySource>
    static Alignment alignLetter(const ProbabilitySource &probabilityAt,
            const int sampledInputSize, const int fromFrame, const int keyIndex) {
        return alignLetterAt(probabilityAt, sampledInputSize, fromFrame, keyIndex, 0);
    }

    /**
     * Place one letter, keeping the `maxCandidates` cheapest placements instead of only the best.
     *
     * Fills `out[0 .. n)` in increasing cost order and returns `n`, which is between zero and
     * `maxCandidates`. Nothing past `n` is written: a stroke that supports fewer placements than
     * were asked for returns what it has rather than padding the array with a placement that was
     * never found.
     *
     * Why several, when the beam only ever walks forward: because the cheapest frame for *this*
     * letter is not the frame that leaves the following letters anywhere to go. Taking the argmin
     * commits to an overshoot that no later letter can undo, and that is the one failure whose
     * damage grows with word length -- a twelve-letter word has eleven chances to make it. Handing
     * the beam several placements lets it keep a node per (prefix, frame) and decide which
     * placement was right once the rest of the word has been seen. `alignLetter` above is this
     * function at `maxCandidates == 1`, which is why every test written against the argmin still
     * holds this code to account.
     *
     * The candidates sit at **distinct frames**, one per frame the stroke supports, rather than
     * being the n cheapest costs. That is what a search over placements wants: two entries for one
     * frame are the same state twice, and would crowd out the alternative the search exists to
     * consider.
     *
     * Ties go to the earlier frame. Not tidiness -- without a rule the beam's output would vary
     * between builds, and no measurement could attribute the difference to anything.
     */
    template <typename ProbabilitySource>
    static int alignLetterCandidates(const ProbabilitySource &probabilityAt,
            const int sampledInputSize, const int fromFrame, const int keyIndex,
            Alignment *const out, const int maxCandidates) {
        const float unreachable = static_cast<float>(MAX_VALUE_FOR_WEIGHTING);

        // A caller with no room for an answer is not given one, and does not pay for the search.
        if (maxCandidates <= 0) {
            return 0;
        }
        // A letter that is not a key on this layout. Never looked up: see alignLetter's comment.
        if (keyIndex == NOT_AN_INDEX) {
            return 0;
        }
        // A tap, a stroke already fully consumed, or a caller that lost its place.
        if (fromFrame < 0 || fromFrame >= sampledInputSize) {
            return 0;
        }

        const int endFrame = std::min(sampledInputSize,
                fromFrame + GestureScoringParams::ALIGNMENT_LOOKAHEAD_FRAMES);
        int count = 0;
        // What the stroke has already charged for the frames passed over to get here. Accumulated
        // in frame order, so at the top of each iteration it holds the cost of frames
        // [fromFrame, frame) and nothing else.
        float skippedSoFar = 0.0f;
        for (int frame = fromFrame; frame < endFrame; ++frame) {
            const float probability = probabilityAt(frame, keyIndex);
            if (probability < unreachable) { // otherwise the frame does not support this key at all
                const float cost = probability + skippedSoFar;
                if (cost < unreachable) {
                    // A bounded insertion sort over at most maxCandidates entries. Frames arrive in
                    // increasing order and each offers at most one placement, so the strict `<`
                    // below is what keeps an earlier frame ahead of a later one of equal cost.
                    int at = count < maxCandidates ? count : maxCandidates - 1;
                    if (count < maxCandidates || cost < out[at].cost) {
                        while (at > 0 && cost < out[at - 1].cost) {
                            out[at] = out[at - 1];
                            --at;
                        }
                        out[at].frame = frame;
                        out[at].cost = cost;
                        out[at].terminalDiffCost = terminalCostForUnconsumedFrames(
                                probabilityAt, frame, sampledInputSize);
                        if (count < maxCandidates) {
                            ++count;
                        }
                    }
                }
            }
            // Charged whether or not the frame could hold the letter: either way the search is
            // about to step past it.
            const float skip = probabilityAt(frame, NOT_AN_INDEX);
            if (skip < unreachable) {
                skippedSoFar += skip;
            }
        }
        return count;
    }

    /**
     * The one placement an ordinal names: the `branchIndex`-th cheapest, or a miss.
     *
     * This is what the beam's fan-out charges. `suggest.cpp` emits one child per placement and the
     * ordinal rides to the weighting in the `DicNode_InputStateG` that `getMatchedCost` already
     * receives, so the weighting itself holds no new logic -- it asks this, and the selection stays
     * in the pure layer where it can be tested without a device.
     *
     * A branch the stroke cannot offer is a **miss, not the last placement served again**. Serving
     * it again would hand the beam the same state several times and call them alternatives, which
     * is the one thing the fan-out must not do: the duplicates would crowd out the real options and
     * fill the eighteen terminal slots with one word.
     */
    template <typename ProbabilitySource>
    static Alignment alignLetterAt(const ProbabilitySource &probabilityAt,
            const int sampledInputSize, const int fromFrame, const int keyIndex,
            const int branchIndex) {
        const float unreachable = static_cast<float>(MAX_VALUE_FOR_WEIGHTING);
        const Alignment miss = { NOT_AN_INDEX, unreachable, unreachable };

        // Past the stack array's bound, or nonsense. Either way nothing is looked up.
        if (branchIndex < 0 || branchIndex >= MAX_CANDIDATES) {
            return miss;
        }
        Alignment candidates[MAX_CANDIDATES];
        const int found = alignLetterCandidates(probabilityAt, sampledInputSize, fromFrame,
                keyIndex, candidates, branchIndex + 1);
        if (found <= branchIndex) {
            return miss;
        }
        return candidates[branchIndex];
    }

 private:
    DISALLOW_IMPLICIT_CONSTRUCTORS(GestureAlignment);
};
} // namespace latinime
#endif // LATINIME_GESTURE_ALIGNMENT_H
