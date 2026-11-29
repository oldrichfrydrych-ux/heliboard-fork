# Swipe decoder — the real index on the phone

**2026-11-29. OnePlus CPH2493, Android 16, arm64-v8a.** The first measurement with a real
150 000-word index built from a real dictionary on a real phone, and the first recall figure that
uses a **real language prior** rather than a faked one. Every number before this used either a
uniform prior or a recording's own word frequencies, because a `.dict` cannot be opened on the JVM.

Replayed: 850 recorded Czech gestures (150 more discarded as warm-up), the same fixture every
earlier measurement used. Index: `main_cs.dict`, 15 MB, the dictionary Olda had sideloaded.

## What it found

**Memory is a non-issue.** 150 000 words serialise to **2 276 KB** — the spec allows 30 MB. It reads
back in **226 ms**, which is what a warm start costs and what the persisted cache buys.

**Building it takes 275 seconds.** Four and a half minutes of background CPU, for one dictionary, on
a current mid-range phone. The spec warned that "the cap bounds memory, not build time" and it was
right: the walk visits every word in the trie whatever the cap, so **lowering the cap does not help
this at all**. This is now the feature's biggest problem — see below.

**Recall, with the real prior:** top-1 **0.600**, top-3 **0.782**. Against the spec's ≥ 90 % / ≥ 97 %,
still far short. But the prior earns its place: top-1 rose from 0.469 with a uniform prior to 0.600,
while top-3 fell from 0.833 to 0.782 because the index is seven times larger and brings that many
more distractors.

**Latency matched the projection.** Predicted ~18 ms median and ~80 ms p95 at 150 000 words from a
measurement at 21 034; measured 16.8 ms and 70 ms on the first run. The linear model held to about
10 %, which is the first time a projection in this work has been confirmed rather than contradicted.

## The cap, decided by measurement

Both recall and latency rise with the cap, so this is the whole trade-off in one table. Swept by
truncating the built index — `IndexBuilder.merge` leaves it sorted by prior, so the first N words
are exactly what a smaller cap would have kept, and no rebuild is needed:

| cap | top-1 | top-3 | scored med/p95 | decode median | p95 | worst |
|---|---|---|---|---|---|---|
| 25 000 | 0.348 | 0.429 | 72 / 325 | 2.5 ms | 9.6 ms | 24 ms |
| 50 000 | 0.454 | 0.567 | 149 / 663 | 4.7 ms | 18.6 ms | 37 ms |
| 75 000 | 0.512 | 0.654 | 219 / 1 030 | 7.0 ms | 28.1 ms | 58 ms |
| **100 000** | **0.557** | **0.719** | 286 / 1 389 | **9.3 ms** | **39.5 ms** | 78 ms |
| 150 000 | 0.600 | 0.782 | 427 / 2 046 | 13.8 ms | 56.3 ms | 116 ms |

**`DEFAULT_CAP` is now 100 000.** It is the largest that fits the spec's 50 ms budget at the p95,
with headroom. The planned 150 000 misses it at 56 ms and stutters at 116 ms in the worst case,
which is the spec's own anti-goal: a pause while a finger is still moving.

That costs 4.3 points of top-1 and 6.4 of top-3, and it is a real cost. It was paid because a budget
is a requirement rather than a preference — and because every row of that table is far enough from
the spec's targets that the cap is not what decides whether this feature is good, only whether it is
smooth. Two earlier trades of recall for speed were refused; this one buys meeting the budget, which
the others did not.

## The build time is the next piece of work

275 seconds, on a background thread, in a process Android kills often. If the build is killed
partway it starts again from nothing, so on an unlucky device it may never finish — and until it
does, swiping offers nothing. The persisted index means this is paid once per dictionary change
rather than once per start, but "once" is still four and a half minutes after installing the
keyboard or importing a dictionary.

Lowering the cap does not help. What might:

- **Resume a partial walk.** The walk is already incremental — `getNextWordProperty(token)` returns
  the next token — so the token and the heap so far could be persisted every few thousand words and
  the build continued after a kill. This is the honest fix and it is not small.
- **Run it where Android will not kill it**, as a foreground service or a `WorkManager` job, so the
  4.5 minutes completes once rather than restarting.
- **Accept it, and say so in the UI.** "Gesture typing will be ready in a few minutes" is a worse
  product than it sounds, but it is better than silence, which is what the keyboard does today.

Nothing here is decided. It belongs in its own piece of work, and it is now ahead of accuracy in the
queue, because an engine nobody can reach is not improved by being more accurate.

## What has not been checked

**None of this was typed on a keyboard.** The measurements replay recorded gestures through the
engine; they do not exercise the strip, the trail, the floating preview, capitalisation, or what
actually gets inserted. The device checklist — a Czech word with diacritics, `c-e-s-k-y` → `česky`,
an English word, a tap, a scribble, a gesture off the edge, a layout switch mid-gesture — needs a
human finger and the keyboard enabled as an input method, which is Olda's to do and not something
to be done with `adb`.

Four routing properties are verified by that checklist and nowhere else, because each needs a
Robolectric `InputLogic` to unit-test: that the native library keeps priority, that the built-in
engine is used when it is absent, that a gesture during a layout switch is harmless, and that a
no-suggestions field is never decoded.
