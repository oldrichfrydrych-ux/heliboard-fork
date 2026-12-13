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
        const float unreachable = static_cast<float>(MAX_VALUE_FOR_WEIGHTING);
        const Alignment miss = { NOT_AN_INDEX, unreachable, unreachable };

        // A letter that is not a key on this layout. Never looked up: see above.
        if (keyIndex == NOT_AN_INDEX) {
            return miss;
        }
        // A tap, a stroke already fully consumed, or a caller that lost its place.
        if (fromFrame < 0 || fromFrame >= sampledInputSize) {
            return miss;
        }

        const int endFrame = std::min(sampledInputSize,
                fromFrame + GestureScoringParams::ALIGNMENT_LOOKAHEAD_FRAMES);
        int bestFrame = NOT_AN_INDEX;
        float bestCost = unreachable;
        // What the stroke has already charged for the frames passed over to get here. Accumulated
        // in frame order, so at the top of each iteration it holds the cost of frames
        // [fromFrame, frame) and nothing else.
        float skippedSoFar = 0.0f;
        for (int frame = fromFrame; frame < endFrame; ++frame) {
            const float probability = probabilityAt(frame, keyIndex);
            if (probability < unreachable) { // otherwise the frame does not support this key at all
                const float cost = probability + skippedSoFar;
                if (cost < bestCost && cost < unreachable) {
                    bestCost = cost;
                    bestFrame = frame;
                }
            }
            // Charged whether or not the frame could hold the letter: either way the search is
            // about to step past it.
            const float skip = probabilityAt(frame, NOT_AN_INDEX);
            if (skip < unreachable) {
                skippedSoFar += skip;
            }
        }
        if (bestFrame == NOT_AN_INDEX) {
            return miss;
        }

        Alignment placed;
        placed.frame = bestFrame;
        placed.cost = bestCost;
        placed.terminalDiffCost =
                terminalCostForUnconsumedFrames(probabilityAt, bestFrame, sampledInputSize);
        return placed;
    }

 private:
    DISALLOW_IMPLICIT_CONSTRUCTORS(GestureAlignment);
};
} // namespace latinime
#endif // LATINIME_GESTURE_ALIGNMENT_H
