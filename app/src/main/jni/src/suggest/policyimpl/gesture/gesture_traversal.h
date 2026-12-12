/*
 * Copyright (C) 2026 The Tactus keyboard contributors
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

#ifndef LATINIME_GESTURE_TRAVERSAL_H
#define LATINIME_GESTURE_TRAVERSAL_H

#include "defines.h"

namespace latinime {
// Declared BEFORE traversal.h, and the order is load-bearing: traversal.h names DicNode in a dozen
// signatures without declaring it, so it only compiles for an includer that declared it first.
// typing_traversal.h happens to, by including dic_node.h. A forward declaration does the same job
// and keeps dic_node.h out of the unit-test build, which is the point of this header being light.
// Move these below the include and you get a dozen "unknown type name 'DicNode'" errors, all
// pointing at an upstream file that is fine.
class DicNode;
class DicTraverseSession;
} // namespace latinime

#include "suggest/core/policy/traversal.h"
#include "suggest/policyimpl/gesture/gesture_scoring_params.h"

namespace latinime {

/**
 * How the beam walks the trie for a gesture.
 *
 * **This is the spike's version: it expands nothing.** Every permission is refused and every
 * proximity is unrelated, so a gesture reaches this code, the beam starts at the root, and no word
 * ever comes out. That is the deliverable on purpose — the question it answers is whether a
 * decade-dormant geometric path still runs at all, and a decoder that also returns words would not
 * tell us which half worked.
 *
 * Two values are real rather than refused, and they have to be. `getMaxPointerCount` returning
 * MAX_POINTER_COUNT_G is what makes the session treat the input as a gesture and compute per-frame
 * key probabilities; `getMaxSpatialDistance` is handed to the same
 * `initializeProximityInfoStates` call and bounds that computation. Zero either of them and the
 * spike would survive by never doing the work it exists to try.
 *
 * The cache sizes are real too, for a different reason: `DicNodePriorityQueue::copyPush` with a max
 * size of zero falls through to `betterThanWorstDicNode`, which calls `top()` on an empty
 * `std::priority_queue`. That is undefined behaviour, and a crash from it would read exactly like
 * the crash this spike is looking for.
 */
class GestureTraversal : public Traversal {
 public:
    static const GestureTraversal *getInstance() { return &sInstance; }

    // Real: this is what makes the session sample the stroke and build per-frame key
    // probabilities. ASSERT(1 <= maxPointerCount && maxPointerCount <= MAX_POINTER_COUNT_G).
    AK_FORCE_INLINE int getMaxPointerCount() const {
        return MAX_POINTER_COUNT_G;
    }

    // False, and it stays false in the real policy: a gesture's letters are placed by the
    // alignment search, which may leave the tail of the stroke unexplained. The price of that is
    // COST_UNCONSUMED_FRAME, not a refusal to finish.
    AK_FORCE_INLINE bool needsToTraverseAllUserInput() const {
        return false;
    }

    // Real: bounds the probability computation in initializeProximityInfoStates.
    AK_FORCE_INLINE float getMaxSpatialDistance() const {
        return GestureScoringParams::MAX_SPATIAL_DISTANCE;
    }

    // Real: see the class comment on why zero is not safe here.
    AK_FORCE_INLINE int getMaxCacheSize(const int inputSize, const float weightForLocale) const {
        if (inputSize <= 1) {
            return GestureScoringParams::MAX_CACHE_DIC_NODE_SIZE_FOR_LOW_PROBABILITY_LOCALE;
        }
        if (weightForLocale < GestureScoringParams::LOCALE_WEIGHT_THRESHOLD_FOR_SMALL_CACHE_SIZE) {
            return GestureScoringParams::MAX_CACHE_DIC_NODE_SIZE_FOR_LOW_PROBABILITY_LOCALE;
        }
        return GestureScoringParams::MAX_CACHE_DIC_NODE_SIZE;
    }

    AK_FORCE_INLINE int getTerminalCacheSize() const {
        return MAX_RESULTS;
    }

    // Everything below refuses. Parameters are unnamed because a stub reads honestly that way; the
    // real policy in a later task names them.
    bool allowsErrorCorrections(const DicNode *const) const;
    bool isOmission(const DicTraverseSession *const, const DicNode *const, const DicNode *const,
            const bool) const;
    bool isSpaceSubstitutionTerminal(const DicTraverseSession *const, const DicNode *const) const;
    bool isSpaceOmissionTerminal(const DicTraverseSession *const, const DicNode *const) const;
    bool shouldDepthLevelCache(const DicTraverseSession *const) const;
    bool shouldNodeLevelCache(const DicTraverseSession *const, const DicNode *const) const;
    bool canDoLookAheadCorrection(const DicTraverseSession *const, const DicNode *const) const;
    ProximityType getProximityType(const DicTraverseSession *const, const DicNode *const,
            const DicNode *const) const;
    int getDefaultExpandDicNodeSize() const;
    bool isPossibleOmissionChildNode(const DicTraverseSession *const, const DicNode *const,
            const DicNode *const) const;
    bool isGoodToTraverseNextWord(const DicNode *const, const int) const;

    GestureTraversal() {}
    virtual ~GestureTraversal() {}

 private:
    DISALLOW_COPY_AND_ASSIGN(GestureTraversal);
    static const GestureTraversal sInstance;
};
} // namespace latinime
#endif // LATINIME_GESTURE_TRAVERSAL_H
