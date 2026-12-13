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
    __android_log_print(ANDROID_LOG_INFO, "TactusGesture",
            "gesture policy ran: scoring reached getMostProbableString, writing nothing");
#endif
}

float GestureScoring::getDoubleLetterDemotionDistanceCost(
        const DicNode *const terminalDicNode) const {
    // Zero in v1, and the gap is deliberate rather than overlooked.
    //
    // The mechanism this reads is complete and dormant. ProximityInfoState::getDoubleLetterLevel
    // turns the beeline speed percentile -- already computed for every sampled frame by
    // refreshBeelineSpeedRates -- into NOT_A_DOUBLE_LETTER, A_DOUBLE_LETTER or
    // A_STRONG_DOUBLE_LETTER, and nothing in this fork called it until GestureWeighting started
    // passing it through inputStateG. That is the half worth having now: the level reaches the node
    // via updateInputIndexG, so a terminal here knows whether the finger slowed where the word has
    // a repeated letter. It is how "hello" would beat "helo".
    //
    // What is missing is the number. SuggestionsOutputUtils adds whatever this returns straight on
    // to the compound distance before scoring, so a positive value demotes, and the sign is the
    // whole design: demote the doubled word when the finger did NOT linger, or promote it when it
    // did. Both readings are plausible and they rank differently, and the rule here is that no
    // value which changes ranking gets invented. TypingScoring returns zero too, so there is not
    // even an upstream number to borrow.
    //
    // So the plumbing is in, the dial reads zero, and Task 7 is what sets it. Enabling it is one
    // constant and one switch on terminalDicNode->getDoubleLetterLevel().
    (void) terminalDicNode;
    return 0.0f;
}

} // namespace latinime
