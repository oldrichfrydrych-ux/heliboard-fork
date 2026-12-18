# F5 — alternatives after a gesture

Assignment, F5: *Dnes se nabízejí tři kandidáti (`SwipeSuggestions.CAPACITY`). Backspace hned po tahu
má místo mazání ukázat další kandidáty. Nesmí se pobít s vrácením snippetu backspacem ani s běžným
mazáním v `InputLogic`. Otevřené: přesné chování druhého backspace.*

## 1. What backspace after a gesture does today

It deletes the whole word, unlearns it and marks it rejected
(`InputLogic.java:1431–1444`):

```java
if (mWordComposer.isComposingWord()) {
    if (mWordComposer.isBatchMode()) {
        final String rejectedSuggestion = mWordComposer.getTypedWord();
        mWordComposer.reset();
        mWordComposer.setRejectedBatchModeSuggestion(rejectedSuggestion);
        unlearnWord(rejectedSuggestion, sv, UnlearnEvent.REJECTION);
```

**The trigger F5 needs already exists and needs no new state.** "Straight after a gesture" is
`isComposingWord() && isBatchMode()` — true from the moment a gesture lands until the word is
committed by a space, a punctuation mark or a tap elsewhere. After that, backspace is ordinary
deletion and must stay that way.

## 2. The panel already exists — and today it would refuse to open

`MoreSuggestions` and `MoreSuggestionsView` are upstream, opened by a swipe up on the strip
(`SuggestionStripView.kt:204`) or a long press (`:386`). So F5 needs no new surface: the alternatives
have a place to be shown, already laid out, already dismissible, already tested by upstream.

But `showMoreSuggestions()` begins:

```kotlin
if (suggestedWords.size <= startIndexOfMoreSuggestions) return false
```

and a gesture produces **exactly three** suggestions, because `SwipeSuggestions.resultsFrom` builds
`SuggestionResults(CAPACITY, …)` with `CAPACITY = 3` (`SwipeSuggestions.kt:49`). There is nothing past
the strip, so the panel would decline. **On today's code F5 cannot show anything at all.** That is the
real work in this item, and it is not where the assignment points.

## 3. Where the further candidates come from

F3 widened the decode to `DECODE_WIDTH = 8` and re-ranks all eight — then hands them to
`resultsFrom`, whose `TreeSet` of capacity 3 throws five away. Those five *are* the alternatives this
feature wants, and they are already computed, already re-ranked by the previous word, and currently
discarded one line later.

So the change is `resultsFrom`'s capacity, not another decode: build `SuggestionResults(DECODE_WIDTH)`
and let all eight through.

**This is why the branch is cut from `feat/swipe-context` (#47) and not from main.** On main the
decoder returns three and F5 would have to widen it itself — duplicating F3 in a second branch that
edits the same two files, which is a guaranteed conflict. One item per branch is the rule; one item
per branch *and* the same change in two of them is not what it is for.

## 4. What the strip looks like afterwards: exactly the same

The strip shows a fixed three, from `config_suggestions_count_in_strip` =&nbsp;3
(`SuggestionStripLayoutHelper.java:56`, `config-common.xml:71`), independent of how many suggestions
it is given. So raising the capacity to eight changes **nothing** visible: the same three words, in
the same order, in the same places. The five extras exist only behind
`startIndexOfMoreSuggestions`, which is precisely where the panel looks.

Nothing changes on screen until the user presses backspace and asks.

## 5. The open question: the second backspace

**Resolved: the second backspace deletes the word — today's behaviour, unchanged.**

So: first press shows the alternatives, second press deletes the gestured word, exactly as the first
press does today. The reasoning:

- A user who has looked at eight candidates and wants none of them wants the word *gone*. That has to
  stay reachable, and two presses is a short path.
- The destructive action keeps its meaning. Backspace deletes; this feature only inserts one
  non-destructive step in front of it, in the one situation where deleting a whole word on a single
  keystroke is a drastic reading of the key.
- Cycling pages of candidates on repeated presses was the alternative and is rejected: with eight
  candidates there is one page, so "next page" would either do nothing or wrap, and a backspace that
  silently does nothing is worse than one that deletes.
- Backspace **held down** (key repeat) must not stop at the panel. `event.isKeyRepeat()` already
  distinguishes it, and someone holding backspace is clearing text, not browsing.

The unlearn and the rejection marking stay on the deleting press, not the first one: a user who is
still looking at alternatives has not rejected anything.

## 6. The collisions the assignment names

**The snippet revert.** `TextExpanderController.onBackspace` is already the first thing
`handleBackspaceEvent` does (`InputLogic.java:1397`) and returns when it has handled the keystroke.
The gesture interceptor goes **after** it and **before** the batch-mode deletion. In practice the two
cannot both apply — an expansion commits text and leaves no composing batch word — but the order is
chosen rather than accidental, and a test pins it.

**Ordinary deletion in `InputLogic`.** Everything outside `isComposingWord() && isBatchMode()` is
untouched: deleting a committed word, deleting a selection, deleting inside a tapped word, key
repeat. The interceptor is one `if` at one point in one method.

**The auto-correct revert** (`revertCommit`) runs on a committed word, where nothing is composing, so
it never meets this.

## 7. What gets built

| file | | change |
|---|---|---|
| `swipe/SwipeSuggestions.kt` | fork | capacity `CAPACITY` → `DECODE_WIDTH` |
| `swipe/SwipeAlternatives.kt` | fork, new | when a backspace is an ask for alternatives, and the state for the second press |
| `latin/inputlogic/InputLogic.java` | **upstream** | one `if`, after the expander's |
| `latin/suggestions/SuggestionStripViewAccessor.java` | **upstream** | one method |
| `latin/LatinIME.java` | **upstream** | implement it, forwarding to the strip view |
| `latin/suggestions/SuggestionStripView.kt` | **upstream** | let the panel be opened from outside |

Four upstream files. `SuggestionStripViewAccessor` is the seam `InputLogic` already holds for talking
to the strip (`InputLogic.java:98`), so the hook follows a path that is there rather than inventing
one.

## 8. Tests, red first

- a backspace straight after a gesture does **not** delete the word, and asks for the panel
- the second backspace deletes it, unlearns it and marks it rejected — the behaviour that exists today
- a backspace that is a key repeat deletes, and never stops at the panel
- a backspace after a committed word deletes as it always did
- a backspace after a snippet expansion reverts the snippet; the gesture interceptor does not take it
- a gesture produces eight suggestions where it produced three
- the strip still shows the same three words in the same order
- a gesture with only two candidates: the panel is not offered, and backspace deletes as today

## 9. On the phone

Swipe a word, press backspace, choose from the panel. Then: swipe, backspace twice, confirm the word
is gone. Then hold backspace over a sentence and confirm it clears normally. The one to watch for is
the panel appearing where the user expected a deletion — a surprise is the failure mode here, not a
crash.

## 10. Open, and deliberately left to the phone

Whether a user reads a backspace as "show me alternatives" at all. The counters from F2 answer it:
`swipesUndone / swipes` should fall if the alternatives are being used instead of the word being
retyped, and the same instrument serves F3. Another argument for landing #45 first.
