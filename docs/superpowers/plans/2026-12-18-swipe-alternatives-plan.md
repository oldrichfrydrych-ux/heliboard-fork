# F5 — plan

Design: `docs/superpowers/specs/2026-12-18-swipe-alternatives-design.md`, approved 2026-12-18,
branch from `feat/swipe-context` (#47) as the design asked.

## 1. `swipe/SwipeAlternatives.kt` — new, the decision

All the judgement lives here, where it can be tested; the hook in `InputLogic` stays one `if`.

```kotlin
fun wouldOffer(word: String): Boolean   // not offered for this word yet
fun offered(word: String)               // remember, so the next press deletes
fun reset()                             // a new input field, or the word was committed
```

Deliberately two calls rather than one. The strip is the only thing that knows whether there is
anything past it to show, and `showMoreSuggestions()` answers that by returning false — so the word is
marked as offered **after** the strip has agreed to open, never before. Marking first would spend the
user's one non-destructive press on a panel that never appeared.

## 2. `swipe/SwipeSuggestions.kt` — fork, one line

`SuggestionResults(CAPACITY)` → `SuggestionResults(DECODE_WIDTH)`. The five candidates F3 already
computes and currently throws away become the alternatives. The strip still shows three, from
`config_suggestions_count_in_strip`, so nothing on screen changes.

## 3. The upstream hook

`InputLogic.handleBackspaceEvent`, after the expander's `if` and before the batch-mode deletion:

```java
if (!deleteWord && !event.isKeyRepeat()
        && mWordComposer.isComposingWord() && mWordComposer.isBatchMode()
        && SwipeAlternatives.INSTANCE.wouldOffer(mWordComposer.getTypedWord())
        && mSuggestionStripViewAccessor.showMoreSuggestions()) {
    SwipeAlternatives.INSTANCE.offered(mWordComposer.getTypedWord());
    return;
}
```

Nothing else in that method moves. The word is not reset, not unlearned and not marked rejected — the
gesture is still standing, which is the whole point.

- `SuggestionStripViewAccessor.java` — `boolean showMoreSuggestions();`
- `LatinIME.java` — implements it, forwarding to the strip view, false when there is no strip
- `SuggestionStripView.kt` — the existing private `showMoreSuggestions()` becomes callable from
  outside; its body is unchanged, including the guard that makes it decline

`reset()` goes where the other per-word state is cleared, so a committed word cannot leave the second
press primed.

## 4. Tests, red first

`SwipeAlternativesTest`:
- the first backspace on a gestured word offers
- the second on the same word does not — this is the answer to the assignment's open question
- a different gestured word offers again
- `reset()` re-arms it
- nothing is marked as offered when the strip declines (`offered` is only called on agreement)

`SwipeSuggestionsTest`:
- a gesture with eight candidates produces eight suggestions, where it produced three
- the first three are the same words in the same order as before

The `InputLogic` conditions themselves (`isKeyRepeat`, `deleteWord`, composing, batch) are the `if`'s
own terms and are not unit-tested; they are checked on the phone, which section 9 of the design
lists.

## 5. Then

Suite, `assembleOptimized`, PR, Czech report, and a phone check that needs Olda's word.
