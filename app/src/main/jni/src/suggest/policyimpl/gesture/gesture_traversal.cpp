/*
 * Copyright (C) 2026 The Tactus keyboard contributors
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

#include "suggest/policyimpl/gesture/gesture_traversal.h"

#include "suggest/core/dicnode/dic_node_vector.h"

namespace latinime {

const GestureTraversal GestureTraversal::sInstance;

// The spike expands nothing: every permission is refused, and no child is ever a continuation of
// the stroke. See the class comment for why this is the deliverable rather than a shortcut.

bool GestureTraversal::allowsErrorCorrections(const DicNode *const) const {
    return false;
}

bool GestureTraversal::isOmission(const DicTraverseSession *const, const DicNode *const,
        const DicNode *const, const bool) const {
    return false;
}

bool GestureTraversal::isSpaceSubstitutionTerminal(const DicTraverseSession *const,
        const DicNode *const) const {
    return false;
}

bool GestureTraversal::isSpaceOmissionTerminal(const DicTraverseSession *const,
        const DicNode *const) const {
    return false;
}

bool GestureTraversal::shouldDepthLevelCache(const DicTraverseSession *const) const {
    return false;
}

bool GestureTraversal::shouldNodeLevelCache(const DicTraverseSession *const,
        const DicNode *const) const {
    return false;
}

bool GestureTraversal::canDoLookAheadCorrection(const DicTraverseSession *const,
        const DicNode *const) const {
    return false;
}

// Nothing on the keyboard relates to anything in the trie, so no child is ever matched.
ProximityType GestureTraversal::getProximityType(const DicTraverseSession *const,
        const DicNode *const, const DicNode *const) const {
    return UNRELATED_CHAR;
}

// Typing's value. It is a reserve() hint on a vector, so it decides nothing about behaviour -- and
// it lives here rather than inline in the header so the header does not pull dic_node.h into the
// unit tests for a number that carries no logic.
int GestureTraversal::getDefaultExpandDicNodeSize() const {
    return DicNodeVector::DEFAULT_NODES_SIZE_FOR_OPTIMIZATION;
}

bool GestureTraversal::isPossibleOmissionChildNode(const DicTraverseSession *const,
        const DicNode *const, const DicNode *const) const {
    return false;
}

bool GestureTraversal::isGoodToTraverseNextWord(const DicNode *const, const int) const {
    return false;
}

} // namespace latinime
