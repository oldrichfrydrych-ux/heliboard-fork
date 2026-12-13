/*
 * Copyright (C) 2026 The Tactus keyboard contributors
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

#include "suggest/policyimpl/gesture/gesture_scoring.h"

#include "suggest/core/dicnode/dic_node.h"

#ifdef __ANDROID__
#include <android/log.h>
#endif

namespace latinime {

const GestureScoring GestureScoring::sInstance;

void GestureScoring::getMostProbableString(const DicTraverseSession *const,
        const float, SuggestionResults *const) const {
    // Writes nothing into the results -- that is the spike's whole deliverable.
    //
    // The log line is the point. SuggestionsOutputUtils calls this unconditionally after the
    // terminals loop, so it runs exactly once per gesture decode and never per node, which makes it
    // the cheapest honest proof that a gesture reached this fork's C++. Everything else that could
    // have told us is unavailable in the installed build: AKLOGI compiles to nothing without
    // FLAG_DBG, R8 renames the Kotlin log tags, and an empty suggestion strip looks exactly the
    // same whether the policy ran or was never called at all.
    //
    // No decoded text here, now or later. logcat is readable by anyone with adb, and what someone
    // typed is theirs.
#ifdef __ANDROID__
    // Once per process, not once per decode. This runs on every gesture in the build that goes on
    // the phone, and a line per stroke forever is both noise and a record of WHEN someone swiped,
    // which is not a thing a keyboard should leave lying in logcat. One line still proves the
    // policy was reached, which is all it was ever for.
    static bool alreadySaid = false;
    if (!alreadySaid) {
        alreadySaid = true;
        __android_log_print(ANDROID_LOG_INFO, "TactusGesture",
                "gesture policy ran: scoring reached getMostProbableString, writing nothing");
    }
#endif
}

float GestureScoring::getDoubleLetterDemotionDistanceCost(
        const DicNode *const terminalDicNode) const {
    // Two jobs, and only one of them is the one in the name. Upstream calls this once per terminal
    // with the node in hand and adds whatever comes back straight onto the compound distance before
    // scoring, which makes it the only place in the policy's surface where a per-terminal distance
    // adjustment can be made at all -- calculateFinalScore takes floats, an int and bools, and
    // never sees a node.
    //
    // Job one: hand gestureFinalScore the number the beam actually ranked by. The beam prunes on
    // mNormalizedCompoundDistance and the strip is given the raw sum, so without this the strip
    // reorders the beam in favour of shorter words. normalisationCorrection says why at length.
    // Reading the node's own two fields rather than recomputing the division keeps this exact and
    // means it cannot drift if DicNodeStateScoring changes its formula. The weight is 1.0f here
    // because langModelVsSpatialModelWeight returns 1.0f, so this really is the same raw sum
    // SuggestionsOutputUtils is about to pass.
    const float raw = terminalDicNode->getCompoundDistance(1.0f);
    const float correction =
            normalisationCorrection(raw, terminalDicNode->getNormalizedCompoundDistance());

    // Job two, the one in the name, is still zero, and the gap is deliberate rather than overlooked.
    //
    // The mechanism it reads is complete and dormant. ProximityInfoState::getDoubleLetterLevel
    // turns the beeline speed percentile -- already computed for every sampled frame by
    // refreshBeelineSpeedRates -- into NOT_A_DOUBLE_LETTER, A_DOUBLE_LETTER or
    // A_STRONG_DOUBLE_LETTER, and nothing in this fork called it until GestureWeighting started
    // passing it through inputStateG. That is the half worth having now: the level reaches the node
    // via updateInputIndexG, so a terminal here knows whether the finger slowed where the word has
    // a repeated letter. It is how "hello" would beat "helo".
    //
    // What is missing is the number. A positive value demotes, and the sign is the whole design:
    // demote the doubled word when the finger did NOT linger, or promote it when it did. Both
    // readings are plausible and they rank differently, and the rule here is that no value which
    // changes ranking gets invented. TypingScoring returns zero too, so there is not even an
    // upstream number to borrow. Enabling it is one constant and one switch on
    // terminalDicNode->getDoubleLetterLevel(), added to the correction below.
    return correction;
}

} // namespace latinime
