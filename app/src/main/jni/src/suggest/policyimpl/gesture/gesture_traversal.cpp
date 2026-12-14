/*
 * Copyright (C) 2026 The Tactus keyboard contributors
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

#include "suggest/policyimpl/gesture/gesture_traversal.h"

#include "suggest/core/dicnode/dic_node.h"
#include "suggest/core/dicnode/dic_node_vector.h"
#include "suggest/core/session/dic_traverse_session.h"

namespace latinime {

const GestureTraversal GestureTraversal::sInstance;

// Error correction, all of it, is off. A gesture has no typos to correct: the finger did pass over
// those keys, and how well it did is already a number -- the per-frame key probability. Omission,
// insertion, transposition, substitution and look-ahead all exist to repair a discrete key sequence
// that a human got wrong. A stroke is not a key sequence, so there is nothing for them to repair,
// and switching them on would widen the beam to pay for corrections to an error model that is not
// how this decoder is wrong.

bool GestureTraversal::allowsErrorCorrections(const DicNode *const) const {
    return false;
}

bool GestureTraversal::isOmission(const DicTraverseSession *const, const DicNode *const,
        const DicNode *const, const bool) const {
    return false;
}

bool GestureTraversal::isPossibleOmissionChildNode(const DicTraverseSession *const,
        const DicNode *const, const DicNode *const) const {
    // Unreachable with isOmission false. Spelled out rather than left to the base class so that
    // turning omission on cannot quietly make this reachable with an answer nobody chose.
    return false;
}

bool GestureTraversal::canDoLookAheadCorrection(const DicTraverseSession *const,
        const DicNode *const) const {
    return false;
}

// Multi-word gestures are a non-goal in v1: one stroke, one word.

bool GestureTraversal::isSpaceSubstitutionTerminal(const DicTraverseSession *const,
        const DicNode *const) const {
    return false;
}

bool GestureTraversal::isSpaceOmissionTerminal(const DicTraverseSession *const,
        const DicNode *const) const {
    return false;
}

bool GestureTraversal::shouldDepthLevelCache(const DicTraverseSession *const) const {
    // The session has exactly one cache-border helper, isCacheBorderForTyping, and it is typing's:
    // it borders on input indices where a tap could have ended a word. A gesture has no such
    // indices, so depth-level caching here would need a border rule of its own that we do not have
    // and could not measure without the decoder first working.
    return false;
}

bool GestureTraversal::shouldNodeLevelCache(const DicTraverseSession *const,
        const DicNode *const) const {
    // False in v1, which is a deliberate departure from the design spec's "true while the gesture
    // is still growing". Three findings, in order of weight:
    //
    // 1. Continuous decoding does not depend on it. The spike measured the decode re-running every
    //    90-200 ms during the stroke, six decodes per tick, with this returning false -- each tick
    //    is a fresh getSuggestions call. Node-level caching makes a tick cheaper by resuming the
    //    beam instead of restarting at the root; it is not what makes the ticks happen. Goal 4 is
    //    already met without it.
    //
    // 2. It cannot be made safe from here. Whether a cached beam is resumed is decided by
    //    Suggest::initializeSearch via isContinuousSuggestionPossible, and that check compares the
    //    new raw coordinates against the previously sampled points -- it never looks at the
    //    ProximityInfo. ProximityInfoState assigns mProximityInfo after computing the flag, and
    //    keeps it private with no accessor, so a traversal cannot tell one keyboard grid from
    //    another. Meanwhile PointerTracker::setKeyDetector swaps the key detector on live trackers
    //    without cancelling a batch input, so a layout switch mid-stroke leaves the tracker alive
    //    and the coordinate prefix intact. That is Review Focus 4, and it is reachable: a continued
    //    beam would score key indices from the old grid against the new one. Returning false means
    //    hasCachedDicNodesForContinuousSuggestion stays false, continuation never happens, and the
    //    hole cannot be entered. This is the "conservative enough that it cannot arise" answer the
    //    plan asks for, and the reason it is conservatism rather than detection.
    //
    // 3. Typing ships with this false too, so v1 is not giving up something upstream relies on.
    //
    // It stays the first dial to turn if Task 7 misses the 50 ms budget -- but turning it on means
    // closing (2) first, which needs an accessor on ProximityInfoState and so an upstream edit this
    // plan does not allow.
    return false;
}

ProximityType GestureTraversal::getProximityType(const DicTraverseSession *const traverseSession,
        const DicNode *const dicNode, const DicNode *const childDicNode) const {
    // The session's own gesture variant, which loops over both pointers and answers only MATCH_CHAR
    // or UNRELATED_CHAR. Typing calls getProximityType on proximity info state 0 with
    // checkProximityChars, which also returns the proximity and substitution types that the error
    // correction above is off for.
    return traverseSession->getProximityTypeG(dicNode, childDicNode->getNodeCodePoint());
}

// Typing's value. It is a reserve() hint on a vector, so it decides nothing about behaviour -- and
// it lives here rather than inline in the header so the header does not pull dic_node.h into the
// unit tests for a number that carries no logic.
int GestureTraversal::getDefaultExpandDicNodeSize() const {
    return DicNodeVector::DEFAULT_NODES_SIZE_FOR_OPTIMIZATION;
}

bool GestureTraversal::isGoodToTraverseNextWord(const DicNode *const dicNode,
        const int probability) const {
    // Typing's rule, on the gesture thresholds -- see gesture_scoring_params.cpp for why those
    // thresholds are typing's numbers rather than ones reasoned about for strokes. Unreachable
    // while both space-terminal methods above are false; implemented so that enabling multi-word
    // gestures is one flag and not a new rule written under time pressure.
    if (probability < GestureScoringParams::THRESHOLD_NEXT_WORD_PROBABILITY) {
        return false;
    }
    const bool shortCappedWord = dicNode->getNodeCodePointCount()
            < GestureScoringParams::THRESHOLD_SHORT_WORD_LENGTH && dicNode->isFirstCharUppercase();
    return !shortCappedWord
            || probability >= GestureScoringParams::THRESHOLD_NEXT_WORD_PROBABILITY_FOR_CAPPED;
}

int GestureTraversal::getMatchBranchCount(const DicTraverseSession *const traverseSession,
        const DicNode *const dicNode) const {
    // getInputSize() is the sampled size here, which is what the alignment measures against:
    // initializeProximityInfoStates fills proximity info state 0 from the sampled points, so the
    // two agree. See the comment at the head of gesture_weighting.cpp.
    return GestureTraversalDials::matchBranchCount(
            traverseSession->getInputSize() - dicNode->getInputIndex(0));
}

} // namespace latinime
