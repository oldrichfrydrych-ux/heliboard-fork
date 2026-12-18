/*
 * Copyright (C) 2014 The Android Open Source Project
 * modified
 * SPDX-License-Identifier: Apache-2.0 AND GPL-3.0-only
 */

package helium314.keyboard.latin.suggestions;

/**
 * An object that gives basic control of a suggestion strip and some info on it.
 */
public interface SuggestionStripViewAccessor {
    void setNeutralSuggestionStrip();
    void setSuggestions(final SuggestedWords suggestedWords);
    void showSuggestionStrip();

    /**
     * Opens the panel holding the suggestions the strip has no room for, and says whether it opened.
     *
     * False when there is nothing past the strip to show. A backspace straight after a gesture asks
     * for it and falls through to deleting the word when the answer is no, so the caller has to be
     * told rather than left to assume (F5).
     */
    boolean showMoreSuggestions();
}
