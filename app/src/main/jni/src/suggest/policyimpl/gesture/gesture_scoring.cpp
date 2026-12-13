/*
 * Copyright (C) 2026 The Tactus keyboard contributors
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

#include "suggest/policyimpl/gesture/gesture_scoring.h"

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

} // namespace latinime
