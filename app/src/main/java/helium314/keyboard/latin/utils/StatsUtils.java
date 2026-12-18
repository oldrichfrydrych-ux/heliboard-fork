/*
 * Copyright (C) 2014 The Android Open Source Project
 * modified
 * SPDX-License-Identifier: Apache-2.0 AND GPL-3.0-only
 */

package helium314.keyboard.latin.utils;

import android.view.inputmethod.InputMethodSubtype;

import helium314.keyboard.latin.App;
import helium314.keyboard.latin.DictionaryFacilitator;
import helium314.keyboard.latin.RichInputMethodManager;
import helium314.keyboard.latin.settings.Settings;
import helium314.keyboard.latin.settings.SettingsValues;

import helium314.keyboard.latin.suggestions.SuggestedWordInfo;
import helium314.keyboard.latin.suggestions.SuggestedWords;
import helium314.keyboard.stats.TypingStats;

@SuppressWarnings("unused")
public final class StatsUtils {

    private StatsUtils() {
        // Intentional empty constructor.
    }

    public static void onCreate(final SettingsValues settingsValues,
            RichInputMethodManager richImm) {
    }

    public static void onPickSuggestionManually(final SuggestedWords suggestedWords,
            final SuggestedWordInfo suggestionInfo,
            final DictionaryFacilitator dictionaryFacilitator) {
    }

    public static void onBackspaceWordDelete(int wordLength) {
        // The length is not recorded, only that a whole word went: see TypingStats.
        TypingStats.INSTANCE.onBackspaceWordDelete();
    }

    public static void onBackspacePressed(int lengthToDelete) {
    }

    public static void onBackspaceSelectedText(int selectedTextLength) {
    }

    public static void onDeleteMultiCharInput(int multiCharLength) {
    }

    public static void onRevertAutoCorrect() {
        TypingStats.INSTANCE.onAutocorrectReverted();
    }

    public static void onRevertDoubleSpacePeriod() {
    }

    public static void onRevertSwapPunctuation() {
    }

    public static void onFinishInputView() {
        // App.Companion.getApp(), the same way JniUtils reaches it: the Kotlin companion function
        // is not @JvmStatic.
        final App app = App.Companion.getApp();
        if (app != null) TypingStats.INSTANCE.onInputFinished(app);
    }

    public static void onCreateInputView() {
    }

    public static void onStartInputView(int inputType, int displayOrientation, boolean restarting) {
        // loadSettings() runs earlier in this same onStartInputView, so these values describe
        // this field -- mIncognitoModeEnabled included, which already ORs in its own mNoLearning.
        final SettingsValues values = Settings.getValues();
        TypingStats.INSTANCE.onInputStarted(inputType, values == null || values.mIncognitoModeEnabled);
    }

    public static void onAutoCorrection(final String typedWord, final String autoCorrectionWord,
            final boolean isBatchInput, final DictionaryFacilitator dictionaryFacilitator,
            final String prevWordsContext) {
    }

    public static void onWordCommitUserTyped(final String commitWord, final boolean isBatchMode) {
        // commitWord is deliberately unused, here and in the two below. The counters take the
        // boolean and nothing else; nothing this feature stores can hold a word.
        TypingStats.INSTANCE.onWordCommitted(isBatchMode);
    }

    public static void onWordCommitAutoCorrect(final String commitWord, final boolean isBatchMode) {
        TypingStats.INSTANCE.onWordCommitted(isBatchMode);
    }

    public static void onWordCommitSuggestionPickedManually(
            final String commitWord, final boolean isBatchMode) {
        TypingStats.INSTANCE.onWordCommitted(isBatchMode);
    }

    public static void onDoubleSpacePeriod() {
    }

    public static void onLoadSettings(SettingsValues settingsValues) {
    }

    public static void onInvalidWordIdentification(final String invalidWord) {
    }

    public static void onSubtypeChanged(final InputMethodSubtype oldSubtype,
            final InputMethodSubtype newSubtype) {
    }

    public static void onSettingsActivity(final String entryPoint) {
    }

    public static void onInputConnectionLaggy(final int operation, final long duration) {
    }

    public static void onDecoderLaggy(final int operation, final long duration) {
    }
}
