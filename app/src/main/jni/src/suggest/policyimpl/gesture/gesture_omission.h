/*
 * Copyright (C) 2026 The Tactus keyboard contributors
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

#ifndef LATINIME_GESTURE_OMISSION_H
#define LATINIME_GESTURE_OMISSION_H

#include "defines.h"
#include "suggest/policyimpl/gesture/gesture_alignment.h"
#include "suggest/policyimpl/gesture/gesture_scoring_params.h"

namespace latinime {

/**
 * The escape hatch for a letter the stroke never passes near.
 *
 * `gesture_alignment.h` answers "where in this stroke does this letter sit"; when the answer is
 * nowhere, the child dies and the whole word goes with it. For a five-letter word that is usually
 * right -- a stroke that misses a letter entirely is poor evidence for the word. For a long one it
 * is the measured failure of this decoder: recall runs 0.895 at two or three characters and 0.476
 * at ten or more, because a twelve-letter word has eleven chances to contain the one letter the
 * finger cut the corner of, and losing any of them loses all twelve.
 *
 * This is the hatch. The word survives such a letter at a price, and `CT_OMISSION` is the upstream
 * machinery for exactly that: `Weighting::getForwardInputCount` returns 0 for it, so the frame index
 * does not advance -- which is the correct reading, since an omitted letter consumed no part of the
 * stroke.
 *
 * **What makes this different from typing's omission, and why the gate here is not the same
 * question.** Typing offers omission for any letter that does not match the character under the
 * cursor: "ths" becomes "this" because the lexicon has an `i` the typist did not type. Offered that
 * freely on a gesture, every word in the dictionary becomes reachable by omitting enough of it, and
 * AOSP says as much in `processDicNodeAsOmission` -- skipping with no further condition "tends to
 * flood the search DicNodes cache with omission DicNodes". So the gate here is narrower by
 * construction: a letter may be skipped only when the stroke offers it **no placement at all**, and
 * only [GestureScoringParams::MAX_OMISSIONS_PER_WORD] times per word. A letter the stroke does
 * support is never skipped, however badly it fits -- that case is a cost, not a hatch, and
 * `getMatchedCost` already prices it.
 *
 * **It does not read `allowsErrorCorrections`, and that is deliberate.**
 * `GestureTraversal::allowsErrorCorrections` returns false and should stay false: it also gates
 * transposition and insertion at `suggest.cpp:240` and `:246`, whose gesture costs are all
 * `MAX_VALUE_FOR_WEIGHTING`, so flipping it to reach omission would buy one hatch and pay for two
 * dead expansions on every node. Omission is reached instead through `isOmission`, which the caller
 * asks separately. Anyone turning the flag on should expect this hatch to be unaffected.
 */
class GestureOmission {
 public:
    /**
     * Whether the stroke supports this letter anywhere the alignment search would look.
     *
     * Defined as `alignLetterCandidates(...) > 0` and implemented as exactly that call rather than
     * as its own scan. The two must agree: if this said "unsupported" where the alignment would
     * have found a frame, the hatch would fire on letters that had a placement all along, and the
     * decoder would answer with words that skip letters the finger actually drew. Sharing the call
     * makes disagreement impossible, including after a later change to the lookahead horizon or to
     * the skipped-frame accounting. Asking for one candidate costs one `Alignment` of stack and the
     * same bounded loop over at most `ALIGNMENT_LOOKAHEAD_FRAMES` frames.
     *
     * `keyIndex` is a key index, never a code point -- see `alignLetter`, whose guard is what makes
     * a letter absent from this layout a miss rather than a cheap meaningless number.
     */
    template <typename ProbabilitySource>
    static bool strokeSupportsLetter(const ProbabilitySource &probabilityAt,
            const int sampledInputSize, const int fromFrame, const int keyIndex) {
        GestureAlignment::Alignment candidate[1];
        return GestureAlignment::alignLetterCandidates(probabilityAt, sampledInputSize, fromFrame,
                keyIndex, candidate, 1) > 0;
    }

    /**
     * Whether a node that has already skipped `editCorrectionCount` letters may skip another.
     *
     * The count comes from `DicNode::getEditCorrectionCount`, which `DicNodeStateScoring::addCost`
     * increments for any error type `ErrorTypeUtils::isEditCorrectionError` accepts --
     * `EDIT_CORRECTION`, which is what `GestureWeighting::getErrorType` returns for `CT_OMISSION`.
     * So the budget needs no counter of its own, and it cannot drift out of step with what was
     * actually charged.
     *
     * The budget is the whole defence against the flood. Without it a word reaches any other word
     * of the same prefix by skipping the rest, and the beam fills with words the stroke says
     * nothing about.
     */
    static bool isWithinBudget(const int editCorrectionCount) {
        return editCorrectionCount < GestureScoringParams::MAX_OMISSIONS_PER_WORD;
    }

 private:
    DISALLOW_IMPLICIT_CONSTRUCTORS(GestureOmission);
};
} // namespace latinime
#endif // LATINIME_GESTURE_OMISSION_H
