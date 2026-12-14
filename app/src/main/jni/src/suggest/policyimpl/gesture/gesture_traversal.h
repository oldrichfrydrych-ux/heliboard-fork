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
 * The dials: every Traversal answer that depends on nothing but its arguments and the scoring
 * params.
 *
 * Separate from GestureTraversal, and the reason is the test harness. Constructing a
 * GestureTraversal means linking DicNode, ProximityInfoState, ProximityInfoStateUtils,
 * ProximityInfo, AdditionalProximityChars and CharUtils -- a large slice of the native decoder
 * dragged in so that a singleton can exist, for six functions that return constants. Measured, not
 * assumed: adding gesture_traversal.cpp to the host build produced twenty undefined symbols across
 * six translation units. So the values live here, where a test reaches them with no linking at all,
 * and GestureTraversal delegates.
 *
 * The same shape as GestureAlignment in Task 2, for the same reason: the part worth testing is the
 * part that is pure.
 */
class GestureTraversalDials {
 public:
    // THE switch. initializeProximityInfoStates passes isGeometric = (maxPointerCount > 1), and
    // isGeometric is what computes per-frame key probabilities at all. At 1 the decoder silently
    // becomes a tap decoder being fed gesture coordinates.
    // ASSERT(1 <= maxPointerCount && maxPointerCount <= MAX_POINTER_COUNT_G) in the session.
    static int maxPointerCount() {
        return MAX_POINTER_COUNT_G;
    }

    // Typing returns true here, which forbids a terminal before every input point is consumed. A
    // gesture's last letter lands near the end of the stroke, not on its final frame, so true would
    // reject almost every correct word. The unexplained tail is priced instead, by
    // terminalCostForUnconsumedFrames, which charges the stroke's own per-frame skip cost for
    // every frame after the last letter.
    static bool needsToTraverseAllUserInput() {
        return false;
    }

    // Bounds the probability computation in initializeProximityInfoStates. Looser than the tap
    // value because gesture frames sit between keys far more than taps do.
    static float maxSpatialDistance() {
        return GestureScoringParams::MAX_SPATIAL_DISTANCE;
    }

    // The single biggest latency dial, and the one the 50 ms budget will be met or missed on. Note
    // that none of these may be zero: DicNodePriorityQueue::copyPush falls through to
    // betterThanWorstDicNode once the queue is full, and that calls top() on the underlying
    // std::priority_queue -- undefined behaviour for a queue that can never hold anything.
    static int maxCacheSize(const int inputSize, const float weightForLocale) {
        if (inputSize <= 1) {
            // A tap routed here has one sampled frame and nothing to expand into.
            return GestureScoringParams::MAX_CACHE_DIC_NODE_SIZE_FOR_LOW_PROBABILITY_LOCALE;
        }
        if (weightForLocale < GestureScoringParams::LOCALE_WEIGHT_THRESHOLD_FOR_SMALL_CACHE_SIZE) {
            return GestureScoringParams::MAX_CACHE_DIC_NODE_SIZE_FOR_LOW_PROBABILITY_LOCALE;
        }
        return GestureScoringParams::MAX_CACHE_DIC_NODE_SIZE;
    }

    // The strip shows three; the surplus is what lets scoring reorder rather than truncate.
    static int terminalCacheSize() {
        return MAX_RESULTS;
    }

    // How many children one matched letter may produce: one per placement the alignment offers it.
    // A gesture letter has no touch point of its own, so where it sits in the stroke is the search's
    // decision rather than the input's, and taking only the cheapest frame commits to an overshoot
    // no later letter can undo.
    // How many placements of one letter are worth asking the beam to carry, given how much of the
    // stroke is left. The alignment searches [fromFrame, fromFrame + ALIGNMENT_LOOKAHEAD_FRAMES)
    // clipped to the stroke, so it can never return more placements than there are frames left, and
    // a branch past that is a copy, a weighting pass and a dominance probe spent on a certain miss.
    // Never below one: that is the single-call path the decoder has always taken, and the node it
    // produces is dropped by the existing unreachable-cost guards if the letter does not fit.
    static int matchBranchCount(const int framesRemaining) {
        const int dial = GestureScoringParams::MAX_ALIGNMENT_CANDIDATES;
        if (framesRemaining < 1) {
            return 1;
        }
        return framesRemaining < dial ? framesRemaining : dial;
    }

 private:
    DISALLOW_IMPLICIT_CONSTRUCTORS(GestureTraversalDials);
};

/**
 * How the beam walks the trie for a gesture.
 *
 * The dials above, plus the three answers that need a live session: which children of a node the
 * stroke relates to, whether a beam may be continued at the next sampled batch, and whether a word
 * is probable enough to continue past. Those three are in the .cpp, and they are why this class
 * cannot be reached from the unit tests.
 *
 * Error correction is off in all its forms, multi-word is off in v1, and both kinds of caching are
 * off -- each for a reason written beside it in gesture_traversal.cpp. What is left is a beam that
 * walks the real .dict trie scored by where the finger actually went.
 */
class GestureTraversal : public Traversal {
 public:
    static const GestureTraversal *getInstance() { return &sInstance; }

    // All five delegate: the reasoning lives on the dials, and keeping it in one place is what
    // lets the tests check the values a wrong edit would silently change.
    AK_FORCE_INLINE int getMaxPointerCount() const {
        return GestureTraversalDials::maxPointerCount();
    }

    AK_FORCE_INLINE bool needsToTraverseAllUserInput() const {
        return GestureTraversalDials::needsToTraverseAllUserInput();
    }

    AK_FORCE_INLINE float getMaxSpatialDistance() const {
        return GestureTraversalDials::maxSpatialDistance();
    }

    AK_FORCE_INLINE int getMaxCacheSize(const int inputSize, const float weightForLocale) const {
        return GestureTraversalDials::maxCacheSize(inputSize, weightForLocale);
    }

    AK_FORCE_INLINE int getTerminalCacheSize() const {
        return GestureTraversalDials::terminalCacheSize();
    }

    int getMatchBranchCount(const DicTraverseSession *const traverseSession,
            const DicNode *const dicNode) const;

    // The rest are out of line, each with its reasoning beside it in the .cpp.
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
