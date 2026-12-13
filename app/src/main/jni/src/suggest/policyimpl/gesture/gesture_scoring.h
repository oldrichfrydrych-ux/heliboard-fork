/*
 * Copyright (C) 2026 The Tactus keyboard contributors
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

#ifndef LATINIME_GESTURE_SCORING_H
#define LATINIME_GESTURE_SCORING_H

#include "defines.h"
// Before scoring.h, and it has to be: scoring.h names ErrorTypeUtils::ErrorType in
// calculateFinalScore's signature without including it, so it only compiles for an includer that
// pulled this in first. typing_scoring.h gets away with it by including typing_weighting.h, which
// does. Dropping this line gives three errors that all point at scoring.h.
#include "suggest/core/dictionary/error_type_utils.h"
#include "suggest/core/policy/scoring.h"

namespace latinime {

class DicNode;
class DicTraverseSession;
class SuggestionResults;

/**
 * What the beam's survivors are worth to the suggestion strip.
 *
 * **The spike's version: it writes nothing.** `getMostProbableString` is the one that matters here
 * -- `SuggestionsOutputUtils` calls it unconditionally after the terminals loop, so it runs on
 * every gesture whether or not the beam found anything. An empty body there is what makes "the
 * keyboard offered nothing" true rather than merely likely.
 */
class GestureScoring : public Scoring {
 public:
    static const GestureScoring *getInstance() { return &sInstance; }

    GestureScoring() {}
    virtual ~GestureScoring() {}

    int calculateFinalScore(const float, const int, const ErrorTypeUtils::ErrorType, const bool,
            const bool, const bool) const {
        return 0;
    }

    // Writes nothing, and says so to the device log. Out of line in gesture_scoring.cpp because the
    // log line needs <android/log.h>, which has no business in a header the unit tests include.
    void getMostProbableString(const DicTraverseSession *const traverseSession,
            const float weightOfLangModelVsSpatialModel,
            SuggestionResults *const outSuggestionResults) const;

    // Typing's 1.0f: the language model and the spatial model are weighted equally until a
    // measurement says otherwise. The interface takes no weight to adjust, so there is nothing to
    // scale -- this is the whole answer, not a modification of one.
    float getAdjustedWeightOfLangModelVsSpatialModel(DicTraverseSession *const, DicNode *const,
            const int) const {
        return 1.0f;
    }

    float getDoubleLetterDemotionDistanceCost(const DicNode *const) const {
        return 0.0f;
    }

    bool autoCorrectsToMultiWordSuggestionIfTop() const {
        return false;
    }

    bool sameAsTyped(const DicTraverseSession *const, const DicNode *const) const {
        return false;
    }

 private:
    DISALLOW_COPY_AND_ASSIGN(GestureScoring);
    static const GestureScoring sInstance;
};
} // namespace latinime
#endif // LATINIME_GESTURE_SCORING_H
