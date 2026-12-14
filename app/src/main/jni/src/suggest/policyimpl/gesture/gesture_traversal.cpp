/*
 * Copyright (C) 2026 The Tactus keyboard contributors
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

#include "suggest/policyimpl/gesture/gesture_traversal.h"

#include "suggest/core/dicnode/dic_node.h"
#include "suggest/core/dicnode/dic_node_vector.h"
#include "suggest/core/layout/proximity_info.h"
#include "suggest/core/layout/proximity_info_state.h"
#include "suggest/core/session/dic_traverse_session.h"
#include "suggest/policyimpl/gesture/gesture_omission.h"
#include "utils/char_utils.h"

namespace latinime {

const GestureTraversal GestureTraversal::sInstance;

// Error correction, as suggest.cpp means it, is off. A gesture has no typos to correct: the finger
// did pass over those keys, and how well it did is already a number -- the per-frame key
// probability. Insertion, transposition, substitution and look-ahead all exist to repair a discrete
// key sequence that a human got wrong. A stroke is not a key sequence, so there is nothing for them
// to repair, and switching them on would widen the beam to pay for corrections to an error model
// that is not how this decoder is wrong.
//
// Omission is the exception, and it is NOT reached through the flag below -- see isOmission. It is
// not repairing a typo either; it is the hatch for a letter the stroke never passes near, which is
// this decoder's measured failure mode rather than a borrowed one. gesture_omission.h holds the
// whole argument, including why the flag stays false.

bool GestureTraversal::allowsErrorCorrections(const DicNode *const) const {
    return false;
}

// The caller passes allowsErrorCorrections and this ignores it, which is the one surprise here:
// that flag is false for gesture and should stay false, because it also gates transposition and
// insertion, whose gesture costs are MAX_VALUE_FOR_WEIGHTING. Reaching the hatch through it would
// buy one correction and pay for two dead expansions per node. gesture_omission.h spells this out.
bool GestureTraversal::isOmission(const DicTraverseSession *const traverseSession,
        const DicNode *const dicNode, const DicNode *const childDicNode, const bool) const {
    // The cheap predicates first: the alignment query below is bounded but not free, and a node
    // that has spent its budget cannot use the answer whatever it is.
    if (!GestureOmission::isWithinBudget(dicNode->getEditCorrectionCount())) {
        return false;
    }
    // Past the end of the stroke there is no placement for ANY letter, so the query below would say
    // "skip it" for every remaining character and the hatch would quietly become a second, much
    // cheaper completion path. CT_COMPLETION already prices running long, per character and
    // triangularly; this must not undercut it.
    if (dicNode->isCompletion(traverseSession->getInputSize())) {
        return false;
    }

    const ProximityInfoState *const pInfoState = traverseSession->getProximityInfoState(0);
    // Folded to a base lowercase letter for the same reason getMatchedCost folds: the trie offers
    // "cesky" and "ceský" alike, and an accented form looks up a key no keyboard has. Without the
    // fold every diacritic in the dictionary would look unplaceable, and the hatch -- which fires
    // precisely on unplaceable letters -- would open on all of them at once.
    const int codePoint = CharUtils::toBaseLowerCase(childDicNode->getNodeCodePoint());
    const int keyIndex = traverseSession->getProximityInfo()->getKeyIndexOf(codePoint);
    return !GestureOmission::strokeSupportsLetter(
            [pInfoState](const int frame, const int key) {
                return pInfoState->getProbability(frame, key);
            },
            pInfoState->size(), dicNode->getInputIndex(0), keyIndex);
}

bool GestureTraversal::isPossibleOmissionChildNode(const DicTraverseSession *const,
        const DicNode *const, const DicNode *const) const {
    // True, where typing checks that the letter after the omission matches the input: that check is
    // typing's way of not flooding the cache, and here the flooding is already answered upstream by
    // isOmission, which fires only on a letter with no placement at all and only within a budget.
    //
    // What this would otherwise re-ask is whether the NEXT letter has a placement -- and by the time
    // suggest.cpp calls this, weightChildNode has already charged that letter CT_MATCH, so a letter
    // with none is sitting at MAX_VALUE_FOR_WEIGHTING and DicNodePriorityQueue drops it on its own.
    // Asking again would mean a second alignment search per grandchild to reach a verdict the beam
    // reaches for free, and against a frame index the match has already moved.
    return true;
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
