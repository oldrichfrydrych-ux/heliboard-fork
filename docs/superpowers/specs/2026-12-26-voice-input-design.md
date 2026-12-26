# Dictation without the internet (T9): design and trial

**Status: approved on 2026-12-26**, with both decisions below; that also answers R4. The settings row and
the late key (point 4) are built and checked in the emulator. The trial with the voice app is still to come.

## Intent

Speak Czech, English or both, and be back in Tactus. The recognising is done by a separate app that
the owner chooses and installs (R4). Tactus gets no microphone and no `INTERNET` permission.

## What reading the code added

1. **The microphone key already works with any voice keyboard.** It switches to the first enabled input
   method that the system lists for voice (`RichInputMethodManager.switchToShortcutIme`).
2. **"First" is not a choice.** With two voice keyboards enabled, nothing shows which one the key opens.
   A phone with Google's speech services usually has Google's voice typing enabled, so installing a
   second app may change nothing until Google's is turned off.
3. **The key vanishes without a word** when no voice keyboard is enabled. It is also hidden in password
   and e-mail fields and where the app asks for no microphone, which is right and stays.
4. **A newly enabled voice keyboard may show up one opening late.** The list is refreshed in the
   background while the settings that hide the key are being read. Confirmed in the emulator:
   the key appeared, and disappeared, one opening late.
5. **Tactus cannot bring itself back.** Once another keyboard is active, only that one can switch
   back. Whether the return works depends on the voice app.

## Which app to try

The assignment names `aadct/android_transcribe_app`. Its state on 2026-12-26, read from the project
pages, suggests starting with the project it was forked from:

| | `aadct` fork, 0.2.6 | `notune` original, 1.0.3 |
|---|---|---|
| Czech | only after importing a model by hand; the model it promotes is Russian and English | listed among the 25 languages of the included model |
| Download | 10 MB, no model | 433 MB with the model |
| Way back | by itself after the text is inserted | one tap: the keyboard key inserts the text, then switches (since 1.0.2) |
| Internet permission | not requested in its manifest | removed in its manifest |
| Upkeep | forked from the version before the rewrite | 385 stars, released on 2026-12-26 |

**Recommended: the original, `offline-voice-input-1.0.3.apk`.** Two cautions. Version 1.0.0 was a complete
rewrite, four days old. And its model, Parakeet Ultra, is not the one measured for this project
earlier (Parakeet v3), so how well it does Czech is unknown.

## The trial, by hand

1. Install the app, open it once, allow the microphone, turn on its voice keyboard.
2. In the system's keyboard list, turn Google's voice typing off, so that only one is left.
3. In a notes app open Tactus, close it and open it again (point 4), then tap the microphone.
4. Say one sentence in Czech, one in English and one mixed. End each with the voice app's **keyboard
   key**, not its stop button.
5. After each, note three things: is the text in the right field, is Tactus back, how many words are wrong.

It passes when the text landed and Tactus came back all three times.

## What Tactus changes

One row at the end of the toolbar part of *Keys and toolbar*, always there and found by searching for
"voice", "microphone" or "dictation":

```
  Voice input                              Voice input
  The microphone key opens                 No voice keyboard is turned on, so
  Offline Voice Input                      the microphone key is hidden

  Voice input
  The microphone key opens Google voice typing.
  Also turned on: Offline Voice Input
```

A tap opens a short explanation: speech is turned into text by another app, that app must be
turned on as a keyboard, only the first one is used, and the key is hidden in password and e-mail fields. Its
one button opens the system's keyboard list. Tactus names no app and links nowhere.

Point 4 is fixed: whether the *field* allows the key is decided when the field opens, whether a voice
keyboard *exists* is asked when the key is drawn, and the strip draws it again when the background
read brings a different answer. Nothing waits for that read.

## Files

New: `voice/VoiceInput.kt` (the enabled voice keyboards, in the order the key uses) and
`voice/settings/VoiceInputPreference.kt` (row and explanation).

| upstream file | change |
|---|---|
| `settings/screens/ToolbarScreen.kt` | one item in the list, one `Setting` |
| `settings/sections/SectionSettings.kt` (ours) | registers the row for search |
| `latin/RichInputMethodManager.kt` | reports that a voice keyboard appeared or went away |
| `latin/InputAttributes.java` | no longer asks whether a voice keyboard exists |
| `latin/suggestions/SuggestionStripView.kt` | asks instead, and listens for the change |

Strings go to the default file, the four English variants and Czech.

## Tests

- The row's text for none, one and several voice keyboards, and for one whose name cannot be read.
- The name shown is the one the key opens: both read the same list in the same order.
- The row is on the screen, is found by search, and its button opens the system's keyboard list.
- The merged manifest has neither `RECORD_AUDIO` nor `INTERNET`.

## Not included

- Speech recognition inside Tactus.
- Choosing between several voice keyboards in Tactus: turning the unwanted one off in the system does
  the same.
- Showing the key greyed out. A key that does nothing takes a place in the toolbar.

## Decisions for Olda

1. **Which app to try (R4)?** Recommended: the original `notune` 1.0.3.
2. **Is naming the app in the settings enough,** without a choice between several? Recommended: yes.
