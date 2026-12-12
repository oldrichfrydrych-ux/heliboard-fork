/*
 * Copyright (C) 2026 The Tactus keyboard contributors
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

#ifndef LATINIME_GESTURE_WEIGHTING_H
#define LATINIME_GESTURE_WEIGHTING_H

#include "defines.h"
#include "suggest/core/dictionary/error_type_utils.h"
#include "suggest/core/policy/weighting.h"

namespace latinime {

class DicNode;
class DicTraverseSession;
struct DicNode_InputStateG;
class MultiBigramMap;

/**
 * What each step of the beam costs.
 *
 * **The spike's version: nothing is ever cheap.** Every cost is MAX_VALUE_FOR_WEIGHTING, so even if
 * a node were somehow expanded it could never win. Paired with a traversal that expands nothing,
 * that is two independent reasons for the strip to stay empty — which is what makes "the keyboard
 * survived and offered nothing" a clean result rather than a lucky one.
 *
 * Every parameter is unnamed, deliberately: a stub that ignores its arguments should read that way,
 * and the compiler then has nothing to warn about. The real weighting names them.
 *
 * The overrides are `protected` because that is where `Weighting` declares them.
 * `Weighting::addCostAndForwardInputIndex` is a static member of the base, so it reaches them
 * through a base pointer.
 */
class GestureWeighting : public Weighting {
 public:
    static const GestureWeighting *getInstance() { return &sInstance; }

 protected:
    GestureWeighting() {}
    virtual ~GestureWeighting() {}

    float getTerminalSpatialCost(const DicTraverseSession *const, const DicNode *const) const {
        return static_cast<float>(MAX_VALUE_FOR_WEIGHTING);
    }

    float getOmissionCost(const DicNode *const, const DicNode *const) const {
        return static_cast<float>(MAX_VALUE_FOR_WEIGHTING);
    }

    float getMatchedCost(const DicTraverseSession *const, const DicNode *const,
            DicNode_InputStateG *) const {
        return static_cast<float>(MAX_VALUE_FOR_WEIGHTING);
    }

    bool isProximityDicNode(const DicTraverseSession *const, const DicNode *const) const {
        return false;
    }

    float getTranspositionCost(const DicTraverseSession *const, const DicNode *const,
            const DicNode *const) const {
        return static_cast<float>(MAX_VALUE_FOR_WEIGHTING);
    }

    float getInsertionCost(const DicTraverseSession *const, const DicNode *const,
            const DicNode *const) const {
        return static_cast<float>(MAX_VALUE_FOR_WEIGHTING);
    }

    float getSpaceOmissionCost(const DicTraverseSession *const, const DicNode *const,
            DicNode_InputStateG *const) const {
        return static_cast<float>(MAX_VALUE_FOR_WEIGHTING);
    }

    float getNewWordBigramLanguageCost(const DicTraverseSession *const, const DicNode *const,
            MultiBigramMap *const) const {
        return static_cast<float>(MAX_VALUE_FOR_WEIGHTING);
    }

    float getCompletionCost(const DicTraverseSession *const, const DicNode *const) const {
        return static_cast<float>(MAX_VALUE_FOR_WEIGHTING);
    }

    float getTerminalInsertionCost(const DicTraverseSession *const, const DicNode *const) const {
        return static_cast<float>(MAX_VALUE_FOR_WEIGHTING);
    }

    float getTerminalLanguageCost(const DicTraverseSession *const, const DicNode *const,
            float) const {
        return static_cast<float>(MAX_VALUE_FOR_WEIGHTING);
    }

    // False in the spike and false in the real policy: a gesture's compound distance is already
    // priced per frame by the alignment, so normalising by word length would charge long words
    // twice.
    bool needsToNormalizeCompoundDistance() const {
        return false;
    }

    float getAdditionalProximityCost() const {
        return static_cast<float>(MAX_VALUE_FOR_WEIGHTING);
    }

    float getSubstitutionCost() const {
        return static_cast<float>(MAX_VALUE_FOR_WEIGHTING);
    }

    float getSpaceSubstitutionCost(const DicTraverseSession *const, const DicNode *const) const {
        return static_cast<float>(MAX_VALUE_FOR_WEIGHTING);
    }

    ErrorTypeUtils::ErrorType getErrorType(const CorrectionType, const DicTraverseSession *const,
            const DicNode *const, const DicNode *const) const {
        return ErrorTypeUtils::NOT_AN_ERROR;
    }

 private:
    DISALLOW_COPY_AND_ASSIGN(GestureWeighting);
    static const GestureWeighting sInstance;
};
} // namespace latinime
#endif // LATINIME_GESTURE_WEIGHTING_H
