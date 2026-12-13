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
#include "suggest/policyimpl/gesture/gesture_scoring_params.h"

namespace latinime {

class DicNode;
class DicTraverseSession;
class SuggestionResults;

/**
 * How much the language model counts against the spatial model.
 *
 * One line, and the single biggest lever on cross-language ranking. Three things make it that:
 * DictionaryFacilitatorImpl passes NOT_A_WEIGHT_OF_LANG_MODEL_VS_SPATIAL_MODEL (-1) on every call,
 * so this always runs rather than deferring to something the Kotlin side chose; the value scales
 * language cost against spatial cost inside every candidate's compound distance; and the native
 * side writes it back into a FloatArray SHARED across locale groups, so on a bilingual layout
 * whichever group finishes first sets it for the other.
 *
 * 1.0f is what TypingScoring returns -- equal weight, no adjustment. It is a constant and not an
 * adjustment because the interface hands in no weight to adjust: an earlier draft of the design
 * said "the passed-through weight, unadjusted", which was wrong twice over.
 */
inline float langModelVsSpatialModelWeight() {
    return 1.0f;
}

/**
 * What a surviving candidate is worth to the suggestion strip.
 *
 * Typing's shape -- a base score less the distance as a fraction of the worst plausible distance,
 * scaled to the strip's integer range -- with one deliberate difference, and it is the difference
 * that matters.
 *
 * **The input size is accepted and not used.** Typing's denominator grows with it:
 * DISTANCE_WEIGHT_LANGUAGE + inputSize * MAX_OUTPUT_SCORE_PER_INPUT, which is how typing turns a
 * running sum of per-letter costs into something comparable between a three-letter word and a
 * ten-letter one. Typing can do that because TypingWeighting::needsToNormalizeCompoundDistance is
 * false, so what arrives here really is a raw sum. Ours is true -- the beam needs it, or the
 * shortest candidate wins every search -- so the distance arriving here has already been divided by
 * the input index. Dividing again by an input-size term would normalise twice, and the same
 * candidate would score quite differently on a short stroke and a long one.
 *
 * That is not merely untidy. The two locale groups of a bilingual layout are separate beams merged
 * by score, so an input-size artefact in here reorders Czech against English rather than reordering
 * words within either. Hence a constant denominator, and a test that pins the two sizes as exactly
 * equal rather than close.
 *
 * The promotions typing applies -- exact match, perfect match, force commit -- are all absent, and
 * the parameters they would read are unnamed below. Every gesture candidate carries the same error
 * type, because GestureWeighting::getErrorType answers NOT_AN_ERROR for every matched letter, so
 * each promotion would add the SAME constant to every candidate in the beam. That cannot reorder
 * anything within a gesture decode; all it does is move gesture results as a block against the
 * other sources Suggest.kt mixes into the strip. Whether they should be moved, and by how much, is
 * a measurement (Task 7), not a guess -- and the scale is already matched to typing's through
 * FINAL_SCORE_BASE and DISTANCE_WEIGHT_LANGUAGE.
 */
inline int gestureFinalScore(const float compoundDistance, const int /* inputSize */) {
    const float maxDistance = GestureScoringParams::DISTANCE_WEIGHT_LANGUAGE
            + GestureScoringParams::FINAL_SCORE_PER_INPUT;
    const float score = GestureScoringParams::FINAL_SCORE_BASE - compoundDistance / maxDistance;
    return static_cast<int>(score * SUGGEST_INTERFACE_OUTPUT_SCALE);
}

/**
 * What the beam's survivors are worth to the suggestion strip.
 *
 * Four of the six methods are one line each. getMostProbableString is the interesting one, and what
 * it does is nothing -- see the comment on it in gesture_scoring.cpp, which is also where the proof
 * that the policy ran at all comes from.
 */
class GestureScoring : public Scoring {
 public:
    static const GestureScoring *getInstance() { return &sInstance; }

    GestureScoring() {}
    virtual ~GestureScoring() {}

    // The error type, the force-commit flag, the exact-match flag and the zero-probability flag are
    // all deliberately unused; see gestureFinalScore above for why.
    int calculateFinalScore(const float compoundDistance, const int inputSize,
            const ErrorTypeUtils::ErrorType, const bool, const bool, const bool) const {
        return gestureFinalScore(compoundDistance, inputSize);
    }

    // Writes nothing, and says so to the device log. Out of line in gesture_scoring.cpp because the
    // log line needs <android/log.h>, which has no business in a header the unit tests include.
    void getMostProbableString(const DicTraverseSession *const traverseSession,
            const float weightOfLangModelVsSpatialModel,
            SuggestionResults *const outSuggestionResults) const;

    float getAdjustedWeightOfLangModelVsSpatialModel(DicTraverseSession *const, DicNode *const,
            const int) const {
        return langModelVsSpatialModelWeight();
    }

    float getDoubleLetterDemotionDistanceCost(const DicNode *const terminalDicNode) const;

    // Multi-word is off in the traversal, so there is no multi-word suggestion to auto-correct to.
    bool autoCorrectsToMultiWordSuggestionIfTop() const {
        return false;
    }

    // There is no typed word in a gesture. Typing compares the candidate against what the finger
    // literally hit key by key; a stroke has no such sequence, which is the whole reason this
    // decoder exists.
    bool sameAsTyped(const DicTraverseSession *const, const DicNode *const) const {
        return false;
    }

 private:
    DISALLOW_COPY_AND_ASSIGN(GestureScoring);
    static const GestureScoring sInstance;
};
} // namespace latinime
#endif // LATINIME_GESTURE_SCORING_H
