# Neural swipe decoding — what exists, what it costs, and what it would take here

**Phase 0 of the SwiftKey-parity task.** Desk research and source reading only: nothing was built,
nothing was measured here, and every accuracy figure below is somebody else's claim about their own
test set. Two things in it are new rather than collected, and they point in opposite directions:

- **Section 5** — the hard part of "a native beam search over HeliBoard's `.dict` trie" is already
  written and sitting in this repository. What AOSP removed was only the policy triple.
- **Section 2.6** — FUTO's own numbers say a brand-new language, served by swapping nothing but the
  lexicon and the key coordinates, lands at **83 % top-1 / 91 % top-3**. That is an enormous
  improvement on where we are. It also **misses this project's 90 % / 97 % gate**, and no amount of
  integration work closes that gap. Czech data is still needed; it just stops being needed *first*.

Section 3 says the price of using FUTO's weights is a line in the settings screen. That is Olda's
call, not mine, and it is decision 2 in section 8.

## 1. Where this starts

| | |
|---|---|
| Engine 1 | sideloaded `libjni_latinimegoogle.so`, proprietary, Olda supplies it |
| Engine 2 | this fork's SHARK²-style Kotlin decoder, `app/src/main/java/helium314/keyboard/swipe/` |
| Engine 2 on a real `main_cs.dict`, cap 100 000 | top-1 **0.557** / top-3 **0.719** (`2026-11-29-swipe-on-device-baseline.md`) |
| Engine 2 on replay indexes, after the weight sweep | top-1 0.821 / top-3 0.920 cs — **leaking**, see `2026-12-08-swipe-weight-sweep.md` |
| Index build | **275 s**, once per dictionary change, not resumable |
| Vocabulary cap | 100 000 words, chosen to fit the 50 ms p95 budget |
| Spec gate | top-1 ≥ 90 %, top-3 ≥ 97 %, decode p95 < 50 ms, < 30 MB extra, app < 60 MB |
| App today | `optimized` APK 22.5 MB |
| `git fetch upstream` | **nothing new.** `main..upstream/main` is empty; no upstream gesture work to merge |

The two engine-2 numbers that matter are the first and the third: on a real dictionary it is at
0.557 top-1, and the much better replay figures come through an index whose prior channel contains
the answer key. **0.557 is the number to beat.**

One uncomfortable calibration for it, from section 2: FUTO's paper carries a tuned **SHARK²
baseline at 80.05 % top-1 / 90.47 % top-3** on in-domain English with a 162 185-word lexicon. Same
family of algorithm as engine 2, four times the vocabulary, 24 points better. Some of that is their
data and their tuning, but it is strong evidence that **a large part of engine 2's gap is
implementation rather than approach** — worth knowing before concluding that only a neural net can
help.

## 2. FUTO Swipe

Sources: <https://swipe.futo.tech/> (SW), <https://huggingface.co/futo-org/futo-swipe> (HFM),
<https://huggingface.co/datasets/futo-org/swipe.futo.org> (HFD), and the full text of
*FUTO Swipe Technical Report* / *Layout-Agnostic Neural Swipe Decoding*, arXiv:2606.25247 (Miller
and Kostarevas, FUTO, 23–24 Jun 2026, CC BY 4.0), 25 pages, appendices A–J, read in full.
`github.com/futo-org/futo-keyboard-swipe-model` is a 404; the inference library lives on
`gitlab.futo.org`, which refused every fetch with HTTP 403 (section 3).

It self-describes as a technical report, not a conference paper: no limitations section, no
reproducibility statement, no artifact section.

### 2.1 Three models, and only the first one is language-independent

| model | params | fp32 / fp16 | scope |
|---|---|---|---|
| encoder `honorable_sturgeon` | 635 K | 2.6 / **2.5 MB** | layout-agnostic, no language assumption |
| decoder `magic_macaw` | 304 K | 1.2 / 0.65 MB | **English QWERTY only**, optional |
| context LM `chosen_planarian` | ~1.5 M | 6.25 MB | **English only**, optional, undocumented |

SW: 1 364 271 active parameters, 2 494 767 total. The whole system is smaller than one of our
dictionaries. The shipped `.pte` is mixed precision — fp16 backbone, fp32 spatial head.

### 2.2 Input format

The encoder takes three tensors and nothing else:

- `features` — the trajectory. Raw `(x, y, t)` is resampled to 60 Hz (the dataset's modal rate) and
  then to **64 evenly spaced points**. The paper's §2.1 says 8 channels per point, from a fixed
  7-tap order-2 Savitzky–Golay filter: position, velocity, acceleration, speed, curvature (clamped
  to ±2). **The export interface in Appendix B says `features [1, 2, 64]` — raw `(x, y)` only**, and
  HFM's published example agrees with the export. The two are not reconciled anywhere; the likeliest
  reading is that the filter bank is computed inside the exported graph. **Read the `.pte`'s own
  input signature before writing a single line of feature code.**
- `layout_keys [1, 64, 2]` — the **key centres**, normalised to `[0,1]²`, zero-padded to
  `Kmax = 64`, fixed at export time and "sized to accommodate Indic-scale alphabets (e.g.
  Devanagari) with headroom".
- `layout_mask [1, 64]` — which slots are real keys.

**That is the whole of how the layout reaches the model.** Not an image, not key-id embeddings:
coordinates, at inference time, one encoder file for every layout.

### 2.3 Output: CTC over keys, through a cosine field

Backbone: a 1-D TCN of five ConvNeXt-style blocks (dilated depthwise conv → BatchNorm → 1×1
expansion with GLU → GRN → 1×1 projection → SE gate → residual), dilations {1,2,3,5,8}, trunk width
128, expansion 4, then a stride-2 kernel-2 adapter that halves 64 frames to **32**.

Per frame, two zero-initialised linear heads emit:

- `coefficients` `c_t` — **64 numbers**, an 8×8 cosine (DCT) basis over the keyboard rectangle;
- `lambda` `λ_t ∈ [0,1]` — an "intention" gate (`Linear(hidden, 1)` + sigmoid, bias zero so
  `λ_t = 0.5` everywhere at step zero).

Per-key logits are `z_t = c_t · Φᵀ`, with `Φ[k,(u,v)] = cos(π·u·u_k)·cos(π·v·v_k)` for `u,v ∈ 0..7`
and `(u_k, v_k)` the key's normalised centre. `Φ` is computed once per layout. Emissions factorise
(Eq. 6) as

```
log p(t, k)     = log softmax_k(z_t) + log λ_t      for k = 1..K   (characters)
log p(t, blank) = log(1 − λ_t)
```

and CTC runs on that. Output is `log_emissions [1, 32, K+1]`.

**This is the idea worth copying whoever's weights we use.** The model never predicts "which key".
It predicts a smooth spatial field over the keyboard rectangle, and the keys sample it. A layout with
different key positions, a different key count, or different letters is a different `Φ` — not a
different model.

### 2.4 Training, in enough detail to repeat

- **Loss:** `1.0·L_CTC + 0.05·L_emit`, where (Eq. 7)
  `L_emit = α·max(0, ℓ_tgt − Σ_t λ_t)²`, `α = 0.05`. One-sided and quadratic: it fires only when
  the model *under*-emits, and over-emission is left to CTC. The paper **never ablates it** — no α
  sweep, no on/off comparison anywhere in 25 pages.
- **Optimiser:** AdamW, LR 1e-3 cosine to 2e-5, 5 % warmup, betas (0.9, 0.999), weight decay 1e-4,
  grad clip 1.0, dropout 0.1, no EMA, batch 1024, **120 epochs**.
- **Augmentation (Appendix C)**, per batch on GPU, in this order, applied to the trajectory and the
  key tensor **together**: y-scale `U(0.75, 1.0)` about y=0.5 (skipped for layouts with more than
  three rows); x-scale `U(0.85, 1.0)` about x=0.5; shear, two factors `U(−0.05, 0.05)`; flips
  Bernoulli(0.5) per axis; rotation `U[0, 2π)` about the trajectory centroid, rejected per sample if
  it would leave the unit square; bounded translation; time reversal with probability 0.1, which
  reverses the target word too. At training time the key tensor also carries half-radii, scaled with
  their axis; inference carries centroids only.

**That co-augmentation is the entire zero-shot story.** Encoder-only top-1 at a 60-epoch ablation
budget, English-only training (Table 5):

| augmentation | English (52 629) | Russian (9 970) | ClearFlow (11 028) |
|---|---|---|---|
| none | **93.91** | 40.54 | **3.22** |
| + rotation | 93.66 | 60.99 | 83.03 |
| + flips, translation | 93.66 | 70.22 | 93.49 |
| + y-scale, time-reverse | 93.23 | 75.12 | 96.08 |
| + x-scale, shear (full) | 93.25 | 77.15 | 96.45 |

A held-out layout goes from 3.22 % to 96.45 %, and in-domain English *pays* 0.66 points for it.
Rotation alone does most of the work. If we ever train our own encoder, this table is the recipe.

### 2.5 Beam search

Trie-constrained beam over the lexicon. Rescoring (Eq. 3):

```
s(w | y) = −γ · CTC(w | y) / L_w  +  λ_f · log f_w  +  β · L_w   [ + α · s_LM ]
```

`f_w` is the **AOSP wordlist frequency convention** — `round(255·(log10 f − log_min)/log_range)`, a
0–255 integer proportional to log raw frequency, which is exactly what a `.dict` stores. Pruning is
length-aware: `s_prune = s_ctc / max(d,1)^γp + βp·d` over beam depth `d`.

The parameters are fitted twice, by two different procedures, and the paper keeps them apart without
ever saying so:

- **inference-time** (deployed): Optuna TPE — pruning `(γp, βp)` first against beam recall@K
  (50 trials), then scoring `(γ, λ_f, β)` against a blended top-1/top-3/mAP@5/macro-F1@5 objective
  (3 000 trials);
- **decoder-training-time**: the same three fitted by a separate SGD alongside the decoder, started
  at `(0.30, 0.025, 1.80)` with **γ frozen at 0.30** "to keep it from oscillating against the linear
  length term", and λ_f clamped ≥ 0.

So the apparent contradiction between γ = 0.30 and the tuned γ = 0.105 is two different objects, not
an error — but the paper offers no reconciliation and reports no inference result at γ = 0.30, and γ
swings 0.105 → 0.500 → 0.700 across tuning scopes, which says it is a weakly determined parameter
that interacts strongly with the others.

**Term ablation (Table 12), and a warning for us.** Encoder-only, pruning fixed, each row tuning only
its active terms on English val:

| active terms | EN val | RU val | ClearFlow val |
|---|---|---|---|
| raw CTC | 83.27 | 83.15 | 88.69 |
| λ_f only | 89.09 | **80.60** | 92.47 |
| γ, λ_f | 91.36 | 83.30 | 94.99 |
| λ_f, β | **92.98** | 82.73 | **96.83** |
| γ, λ_f, β | 92.95 | **83.44** | 96.82 |

On English the frequency prior carries most of the gain. **On Russian, λ_f alone is *worse* than raw
CTC**, and pre-normalising frequencies by z-score or rank "does not close this gap". The frequency
term does not transfer between languages. That is the same direction our own weight sweep reached by
a completely different route — that the prior's weight should come *down* — and it means the three
scoring scalars must be refitted per language even when the encoder is not.

**Beam width (Table 14)** saturates early: EN top-1 88.74 at width 10, 92.48 at 50, 92.94 at 100,
93.20 at 400. Width 50 costs half a point against 100. No per-width timing is given anywhere.

### 2.6 The numbers that decide this project

**Tables 2 and 4 — all from one encoder trained on English QWERTY only.** Russian and ClearFlow are
held out from training *and*, in the "Tune = EN" rows, from both tuning stages. Russian is Yandex Cup
2023 NeuroSwipe val data on two Cyrillic JCUKEN layouts (31 and 32 keys), served with the
220 500-entry Russian AOSP wordlist; English uses 162 185 entries.

| layout | n | method | tune | top-1 | top-3 | top-10 |
|---|---|---|---|---|---|---|
| QWERTY (in-domain) | 52 629 | SHARK² | EN | 80.05 | 90.47 | 94.54 |
| QWERTY (in-domain) | 52 629 | **theirs** | EN | **92.94** | **97.46** | 98.60 |
| JCUKEN Russian, **zero training swipes** | 9 970 | SHARK² | EN | 59.31 | 74.11 | 82.70 |
| JCUKEN Russian, **zero training swipes** | 9 970 | **theirs** | EN | **83.11** | **91.26** | 95.42 |
| JCUKEN Russian | 9 970 | theirs | EN+RU | 85.90 | 93.01 | 96.03 |
| JCUKEN Russian | 9 970 | theirs | RU only | **86.59** | — | — |
| ClearFlow, held out | 11 028 | theirs | EN | 96.84 | 98.98 | 99.48 |
| KASROZ, held out | 2 804 | theirs | EN | 97.68 | 99.47 | — |

Encoder + the English decoder adds **+0.55 points top-1 on val, +0.76 on test** (92.94 → 93.49,
92.54 → 93.30). The context LM has **no number at all**: "The LM is trained as a separate component
and is not evaluated in this paper."

Read against our gate:

- **Zero-shot to a new language and a new alphabet costs about 10 points of top-1** (92.94 → 83.11),
  and about a third of that comes back by refitting five scalars on a small labelled pool in the
  target language — no retraining, and Appendix G says the pool can be "an order of magnitude smaller
  than the training set". Caveat the paper does not resolve: Russian is also a different corpus with
  a 2.2× larger lexicon, so the 10 points are not a clean language-only delta.
- **So a zero-shot Czech engine should be expected around 83–87 % top-1 and 91–93 % top-3** — against
  engine 2's 0.557 / 0.719 on a real dictionary, an enormous gain, and still **short of 90 / 97**.
- Their *in-domain* English is 92.94 / 97.46. **Our gate is set at roughly state-of-the-art in-domain
  accuracy.** Nothing that skips Czech training data reaches it. The gate is not wrong, but it should
  be read as "Czech will need its own data eventually", not "the integration will get us there".

### 2.7 Latency and size, measured by them

**Google Pixel 4 (Snapdragon 855), single-threaded ExecuTorch with XNNPACK, 500 runs after 50
warm-up, p50** — they report p50 because "p99 is dominated by OS scheduling noise":

| | encoder forward | encoder-only end-to-end | + decoder end-to-end |
|---|---|---|---|
| Cortex-A76 (performance) | 1.54 ms | **2.13 ms** | 2.78 ms |
| Cortex-A55 (efficiency) | 7.56 ms | **10.1 ms** | 14.0 ms |

End-to-end means resample + encoder + optional decoder + **trie beam search at width 100**. Against
our 50 ms p95 budget, on a phone newer than a Pixel 4, that is roughly 5–20× of headroom — which
reframes the cap-versus-latency trade-off `2026-11-29-swipe-on-device-baseline.md` had to make.
**No RAM figure is given anywhere**, only on-disk size, so the 30 MB memory budget is unverified by
their numbers.

### 2.8 Dataset, and what is not published

`futo-org/swipe.futo.org`, **MIT**: 1 043 789 filtered swipes, 108 759 unique targets, 12 278 donor
sessions, 106 546 stimulus sentences (mostly Wikipedia), median duration 799 ms, median 55 raw
samples. Split by donor session: 939 550 / 54 269 / 49 970. English QWERTY only. Per record:
`id, session, timestamp, word, canvas_width, canvas_height, orientation, data[{t,x,y}], sentence,
word_idx, potentially_invalid_sentence, distance`. Four later runs add ~175 k swipes, including
`swipe-5` (59 247) spanning eleven layouts and eight languages — but "the remaining ten layouts there
are smaller (under 3 000 swipes each) and are not used for evaluation in this paper", so **there are
no published results for nine of the eleven**. A `swipe-negatives` set (144 k) feeds the decoder's
ranking loss only.

Appendix A deserves its own line, because it tests something Phase 4 of the brief proposes:
**synthetic gestures did not help.** Adding ~170 k synthetic IndicSwipe swipes to the recipe moved
English val 93.25 → 93.39 and moved both held-out columns slightly *down* (RU 77.15 → 76.68,
CF 96.45 → 96.32). Their diagnosis is that the synthetic data is too easy — the encoder reaches
96.5 % greedy-CTC top-1 on held-out synthetic Tamil with no lexicon at all. They are careful to call
this evidence against synthetic data, not against multi-layout training. **The brief's plan to train
a Czech generator on real English gestures is still worth trying, but it starts from a measured
negative, and must be judged on held-out *real* Czech gestures or discarded.**

**Training code, recipes and configs: not released, and nowhere claimed to be.** The paper's only
release claims are the dataset, the negatives set and the trained models. Appendices B, C, D and J
are the written recipe and they are substantial — architecture shape trace, every augmentation range,
the exact `L_emit`, the full hyperparameter table. Revised judgement after reading them: a
reimplementation of the encoder training pipeline in PyTorch is **feasible**, and the remaining
guesses are small — the depthwise kernel size, the exact in-block ordering, the character list and
padding convention. Expect "near", not "identical". Appendix I also promises a quarter-disc head
variant and a third observation that **are simply not in the document**, so the paper is not complete
even about itself.

## 3. Licences — and one decision that is Olda's

### FUTO Model Weights License 1.0 (the weights)

Read in full at `huggingface.co/futo-org/futo-swipe/raw/main/LICENSE.md`. Licensor: FUTO Holdings,
Inc.; Texas law. (SW calls it the "FUTO Model License"; HFM and the file say "FUTO Model Weights
License 1.0". The file wins. **The paper states no licence for the weights at all.**)

| question | answer |
|---|---|
| Commercial use | **yes**, "including in commercial products and services" |
| Redistribute the weights inside an APK | **yes** — "use, copy, distribute, make available" |
| Fine-tune / continue training | **yes**; the result is a "Derivative Model" |
| Share-alike / copyleft on our code | **no**. Code and datasets are "governed by their own separate licenses" |
| Field-of-use, anti-competition, no-reverse-engineering | none stated |
| Patents | no grant; asserting a patent claim against the weights terminates the licence |
| Termination | automatic on violation; reinstated if cured within 30 days of notice |
| **Attribution** | **required, and required in the UI** |

The attribution clause is the one that touches the product: a **visible notice to end users stating
that the product is powered by FUTO Swipe technology**, placed somewhere "such as within the
product's settings, about screen, or equivalent disclosure area". Omitting it is named a "material
breach". We get a narrow trademark licence to write "FUTO Swipe" for that purpose and nothing else. A
distributed derivative must carry a model-card/README notice that it derives from FUTO Swipe, must
say if the weights were modified, and must pass the licence text along.

**This needs Olda's yes before Phase 2 uses the weights.** Honest framing: the app is not published
and has one user, so "end users" is one person — but the clause is a condition on the licence, not a
condition on distribution, and the cheapest compliance is one line in About, which costs nothing and
settles it. The alternative is to train our own encoder from the MIT corpus using section 2.4, which
is licence-free and weeks of work.

### The inference library — unresolved

SW says "the inference library is under GPL" and names `gitlab.futo.org/keyboard/swipe-library`, "a
library written in C++" that "handles the entire input processing, inference, and trie-constrained
beam search process". **Every fetch of that host returned HTTP 403**, so the licence file was never
read: GPL-2 vs GPL-3 vs "or later" is unknown, and GPL-2-only would be incompatible with this app's
GPL-3-only.

It may not matter. Section 7 recommends writing our own beam search in a native policy over our own
trie, in which case we link no FUTO code and only the weights licence binds. If the library is ever
wanted, resolve the licence first — and note it is the only place FUTO's beam-search *implementation*
exists, since the paper gives the formula but not the code.

### The rest

| thing | licence | note |
|---|---|---|
| `futo-org/swipe.futo.org` dataset | **MIT** | 1 M English swipes; usable for anything, training from scratch included |
| ExecuTorch | **BSD** (Meta and contributors) | compatible; see section 6 |
| `heliboard-gesture-data` | **CC BY-SA 4.0** | attribution to "The HeliBoard Gesture Data Project contributors" |
| `drift_type` | **Apache-2.0** | compatible |
| `sink-or-swipe` (their eval harness) | **AGPL-3.0** | fine to *run* offline; do not vendor it |
| this app | GPL-3.0-only | unchanged |

CC BY-SA 4.0 is share-alike **on the data**, not on our code. Whether a model trained on it is a
derivative of the data is not settled by anyone; the conservative reading is that a Czech model
trained partly on those batches should, *if ever published*, carry the attribution and the same
licence. Nothing here is published, so this is a note for later rather than a blocker.

## 4. The HeliBoard ecosystem

### `drift_type` — not a shortcut, and still worth watching

<https://codeberg.org/eclexic/drift_type>. A **Rust** gesture-typing library, Apache-2.0,
©2026 eclexic, aiming at HeliBoard, Stevia and Florisboard — all three integrations unchecked
milestones. Version `0.0.0`, 85 commits, last commit 2026-09-04, README says "**very** pre-alpha",
and work slows now the NLnet grant has ended (1 November 2026).

Its approach is **not neural**: an in-memory bucketed dictionary, a word-frequency language model,
multi-channel gesture recognition, feature extraction. The word "neural" does not appear. Its own
benchmark: 47.49 % (12 Aug, 757 602 gestures) → **73.79 %** (29 Aug, 1 095 608 gestures) against an
unnamed **88.44 % baseline**, almost certainly Google's library. Run time 407 s.

So the open competitor is at ~74 % against Google's ~88 % on its own benchmark, non-neural, pre-alpha,
no Android build. Not a shortcut. It is a useful second opinion on the difficulty, and
`sink-or-swipe` (AGPL-3.0, Rust) is a ready-made offline evaluation harness over the same data if a
cross-check is ever wanted.

### `heliboard-gesture-data` — Czech exists, and it is tiny

<https://codeberg.org/eclexic/heliboard-gesture-data>, CC BY-SA 4.0, 676 MiB, three batches,
**44 language codes** across them, files `<code>-<n>.gestures.json.zst`, up to 10 000 gestures per
file, zstd `-16`. Czech is in all three batches — and it is three files:

| language | batch_1 | batch_2 | batch_3 | total |
|---|---|---|---|---|
| **cs** | 757 868 B | 126 138 B | 553 398 B | **3 files, 1 437 404 B** |
| en-US | 16 files, 103 120 748 B | 36 files, 237 544 785 B | 22 files, 126 421 788 B | 74 files, 467 087 321 B |
| en-GB | 3 files, 18 432 985 B | 5 files, 26 317 052 B | 5 files, 21 478 208 B | 13 files, 66 228 245 B |

(Only these three codes were listed; the other 41 were not, so this is not a ranking of the corpus.)
Full en-US files run ~6.7 MB per 10 000 gestures, so ~670 B per compressed gesture; at that rate
Czech is on the order of **~2 000 gestures**, with 30 000 the hard upper bound from file count.
Either way: **far too little to train on, and exactly the right size to hold out as an independent
Czech test set** — other people's thumbs, which ours are not.

Collection and bias, from their README: the released data is "active" — the user swipes and the
target is the suggestion they picked. The passive "background" data is **not yet included**, and
their README confirms the bias the brief anticipated, for that passive set: "if the existing library
can't resolve the gesture, background collection cannot gather it". For the active set they name a
selection bias "of unknown strength" that "has greater effect the longer a word is", because a user
whose gesture is rejected often re-gestures. Also: contributors "skew heavily tech capable", "the
plurality of data is generated by only a few dedicated people", no words with frequency < 3, and in
HeliBoard 3.x none with frequency > 215. Some gestures use 2+ simultaneous pointers. No sentence
context, no gesture ids.

Per-record fields are documented nowhere in the repo — the only script is a zstd wrapper — so the
format has to be read off a file.

## 5. The finding: most of the native beam search is already in this tree

This is the part that changes the plan, and it is checkable in ten minutes.

`Dictionary`'s constructor builds **two** `Suggest` objects, and the gesture one comes from a factory
nobody ever sets:

```cpp
mGestureSuggest(new Suggest(GestureSuggestPolicyFactory::getGestureSuggestPolicy())),
mTypingSuggest(new Suggest(TypingSuggestPolicyFactory::getTypingSuggestPolicy())),
```

`getGestureSuggestPolicy()` returns `0`, so `Suggest`'s `TRAVERSAL`, `SCORING` and `WEIGHTING` are
`nullptr`, and `Dictionary::getSuggestions` routes to it whenever `suggestOptions->isGesture()`. That
is the SIGSEGV `GestureAvailability.nativeCanDecodeGestures()` exists to prevent, written out in C++.
Nothing in this repository ever calls `setGestureSuggestPolicyFactoryMethod` — Google's blob does,
from outside.

**What AOSP removed is only the policy triple. The gesture spatial pipeline was not removed.**
`suggest/core/layout/proximity_info_state.cpp` and its 1 015-line `_utils` sibling still carry the
whole geometric path, gated on an `isGeometric` flag:

- `pushTouchPoint` / `trimLastTwoTouchPoints` — resampling the raw stroke into sampled points
- `refreshSpeedRates`, `getSpeedRate`, `getDirection`, `getBeelineSpeedPercentile` — motion features,
  double-letter detection included
- **`updateAlignPointProbabilities`** — 205 lines, not a stub: fills
  `mCharProbabilities[sampledIndex][keyIndex]`, i.e. **a per-frame probability distribution over
  keys**
- `updateSampledSearchKeySets`, `getProximityTypeG`, `getMostProbableString`
- `MAX_POINTER_COUNT_G = 2` — two-finger gestures already provided for

The trie side is complete too: `DicNode` carries a gesture-specific `DicNode_InputStateG`
(`mPointerId`, `mInputIndex`, `mPrevCodePoint`, `mTerminalDiffCost`, `mRawLength`,
`mDoubleLetterLevel`), `updateInputIndexG` advances it, and `Suggest::initializeSearch` already
**continues** a search from the cached frontier as input grows (`isContinuousSuggestionPossible`,
`continueSearch`) — exactly the "decode during the gesture, not after it" requirement.
`Traversal::needsToTraverseAllUserInput` exists for the gesture case.

The injection seam is one virtual function. `TypingWeighting::getMatchedCost` is:

```cpp
const int pointIndex = dicNode->getInputIndex(0);
const float normalizedSquaredLength =
    traverseSession->getProximityInfoState(0)->getPointToKeyLength(pointIndex, codePoint);
```

A gesture weighting has the same signature and the same shape — **node state is already
(frame index, trie node)** — and the only open question is where the per-frame per-key cost comes
from:

| source | what it is |
|---|---|
| `mCharProbabilities[frame][key]` | AOSP's own geometric model, already computed, free |
| `−log p_CTC(key \| frame)` from an encoder | the neural replacement; same shape, same lookup |

So "CTC log-probabilities in the node cost, node state = frame index + CTC state" — what the brief
asked about — is not a rewrite. It is **a new `policyimpl/gesture/` triple, plus a way to hand a
`32 × (K+1)` matrix to the session.** Two real design problems come with it, and a Phase 3 design has
to decide both:

1. **Frame counts disagree.** The encoder emits a fixed 32 frames; AOSP's `mSampledInputSize` is
   variable and derived from the stroke. Either resample the emissions onto AOSP's sampled points, or
   drive the traversal off the encoder's 32 frames and bypass AOSP's sampling entirely.
2. **There is no channel for the matrix.** Nothing in the `Suggest` → `Traversal`/`Weighting` path
   takes extra data. It must arrive either through a new JNI call that stashes it on the session, or
   through a side object the policy can reach. The first is cleaner and touches one upstream file.

Three consequences, in order of importance:

1. **There is a cheap intermediate nobody costed: a classic AOSP-style gesture policy with no neural
   net at all.** Write the Traversal/Scoring/Weighting triple against the char probabilities that are
   already computed, register the factory, and gesture typing runs over the real `.dict` trie. That
   alone deletes the 275-second index build, deletes the 100 000-word cap, and brings in **every**
   Czech inflected form, bigram context, the personal dictionary and HeliBoard's multilingual
   weighting. Accuracy unknown — but FUTO's tuned SHARK² baseline reaches 80 % top-1 on English, and
   AOSP's own policy was good enough to ship in 2013. It is also the scaffolding the neural version
   plugs into, so it is not a detour.
2. The upstream footprint is small, which `CLAUDE.md` demands: a directory that already exists for the
   purpose, plus one `setGestureSuggestPolicyFactoryMethod` call.
3. It must stay gated. Registering a policy makes `nativeCanDecodeGestures()` the wrong question — it
   asks "is Google's blob here", and the answer becomes "no, but something can decode now".

Caveat, plainly: none of this has been compiled, and "the code is present" is not "the code is
correct". AOSP's gesture policy was *removed*, not disabled, so the surviving geometric code has not
been exercised in years and its interfaces may have drifted. The first Phase 3 step is a spike that
registers a policy returning nothing and confirms a gesture reaches it without crashing.

## 6. Inference, if we do use a neural encoder

| option | APK cost | latency | maintenance | licence |
|---|---|---|---|---|
| **A. ExecuTorch runtime** | `executorch-android` AAR **7.58 MB** (1.5.1; 1.4.0 is 7.32 MB) for arm64-v8a + x86_64, so ~4 MB with `abiFilters` on arm64 alone, plus fbjni and soloader, plus 2.5 MB fp16 weights | the path FUTO's own `.pte` files are built, quantised and **measured** for — 2.13 ms end-to-end on a Pixel 4 | a new, fast-moving Meta dependency; the int8 file is pinned to ExecuTorch 1.5 + XNNPACK | BSD |
| **B. Hand-written C++ inference** | ~2.5 MB weights, no runtime | ours to make fast; 635 K params over 32 frames is arithmetically trivial | ~1 k lines of C++ to write *and validate against the reference*, plus quantisation by hand | none |
| **C. ONNX Runtime / TFLite** | 3–8 MB depending on build | mature on Android | needs `.pte` → ONNX, which may not be lossless, and is extra work | MIT / Apache-2.0 |
| **D. No neural net** | 0 | section 5's policy over existing char probabilities | C++ in this repo, no model files, no model licence | none |

Size is not the constraint: 22.5 MB today, 60 MB allowed, so even option A lands near 28 MB. The
constraints are the dependency itself (a `CLAUDE.md` stop-and-ask) and, for B, owning a numerics bug
surface for the life of the project.

**This decision does not have to be made now.** Phase 2 is offline Python on a PC, where plain
PyTorch or desktop ExecuTorch costs the app nothing. Decide A vs B vs C at the start of Phase 3 with
the Phase 2 numbers in hand — and prefer A for the first integration even if B is the eventual
answer, because shipping B first means debugging the model and the inference at once.

## 7. Recommendation

The strategy in the brief survives Phase 0 intact. Two changes: one of order, one of expectation.

**Expectation first, because it is the one that matters.** The brief's Phase 4 reads as if Czech needs
its own decoder trained from scratch. FUTO's Russian result says that is the wrong shape: Russian, a
different alphabet with **zero training swipes**, reaches 83.11 % top-1 / 91.26 % top-3 by swapping
the lexicon trie and the key coordinates, and 86.59 % by refitting five scalars on a small Czech val
pool. Diacritics are already handled by decoding on base keys and letting the dictionary supply the
accented form, so Czech QWERTZ is a different `Φ` and not a different model. **But 83–87 % is not
90 %.** The gate is set at roughly in-domain state of the art — FUTO's own English is 92.94 % — so
Czech training data is still required to clear it. What changes is the order: the data is needed
*last*, to close the final 5–7 points, not *first* to make anything work at all. And the frequency
term, which does not transfer between languages, must be refitted even when the encoder is not.

**The change of order: run the zero-shot experiment before building the SwiftKey benchmark app.**
Phase 1 as written is weeks of work — an AccessibilityService, gesture injection, calibration against
key centres, a spike to prove SwiftKey and Gboard even accept injected strokes. The zero-shot spike is
days: we already have 1 872 recorded Czech gestures and 10 000 English ones with clean labels, and a
`.dict` to export a lexicon from. If Czech comes back near 0.85 we know the shape of the whole
project; if it comes back at 0.45 we know the strategy is wrong before a month goes into a measuring
instrument. The benchmark app is still needed — it is the only way to get a SwiftKey number and the
only way to measure Olda's own thumb — but it is the instrument, and the instrument can be built while
the result is already in hand.

Stated as the brief asks: this is a sequencing opinion, not a measurement that contradicts the
strategy. **Nothing here contradicts the strategy.** If Olda wants the SwiftKey baseline first because
a number without a comparison is not worth having, that is a defensible call and it is the same work
in the other order.

**What to build, in order:**

1. **Zero-shot spike, offline, Python on the PC.** FUTO encoder + CTC beam over a lexicon exported
   from `main_cs.dict` and `main_en.dict`, run on the existing replay batches. Report top-1/top-3 for
   cs and en with confidence intervals, against engine 2's 0.557 on the same data. No training, no
   Android, and the three scoring scalars fitted on the *tuning* split only.
2. **Phase 1 proper**: the clean evaluation protocol, Olda's recorded test set, and the benchmark app
   with its injection spike. Unchanged from the brief.
3. **Phase 3's scaffolding, early**: the native `GestureSuggestPolicy` spike (section 5), first
   returning nothing, then running on AOSP's own char probabilities. Independently useful — it kills
   the 275 s build and the word cap even if the neural work never lands — and it is what the encoder
   plugs into.
4. Then the brief's phases as written, with Phase 4 re-scoped to "close the last 5–7 points with Czech
   data" rather than "train a Czech decoder".

**What not to do:** do not build our own compact trie from `.dict` (path B in the brief). The native
trie is already there, already has the bigrams, the personal dictionary and the multilingual
weighting, and duplicating it reintroduces exactly the build-time and cap problems section 1 lists.
Keep path B only as a JVM-testable fallback if the native spike in step 3 fails.

**And treat Phase 4's synthetic-gesture plan as on probation.** Appendix A is a measured negative at
FUTO's scale: ~170 k synthetic swipes moved in-domain English +0.14 and both held-out columns slightly
down. It is still worth trying on Czech, where the real data is ~2 000 gestures rather than 1 M, but
it has to be judged on held-out *real* Czech gestures and discarded if it does not help.

## 8. Decisions that are Olda's

Three were answered on 2026-12-12, before this note was finished; they are recorded in section 10,
and **two of them conflict**. The rest stand open.

1. ~~**Layout.**~~ Answered: **Czech QWERTZ, three letter rows, no persistent number row.**
2. ~~**The FUTO attribution notice.**~~ Answered: **no** — train our own encoder instead.
3. ~~**Order of work.**~~ Answered: **zero-shot spike first.** This is the conflict; see section 10.
4. **New dependency.** ExecuTorch in the app, eventually — approve in principle now, or hold it to the
   start of Phase 3? Nothing in steps 1–3 needs it.
5. **Where to train.** PC, Colab or Kaggle — and separately, whether his own recorded gestures may
   leave the machine. The MIT corpus and the CC BY-SA Czech batches are public and can go anywhere;
   `device-cs/gestures.json` is his. This stops being a "if we train" question now that decision 2 is
   no, and becomes the question the whole project waits on.
6. **The FUTO inference library's licence**, if their beam search is ever wanted: `gitlab.futo.org`
   403s every automated fetch, so someone with a browser has to read the LICENSE file. Not needed for
   the plan above.

## 9. What this note is not

Desk research. Not one number in it was produced here. The FUTO figures are FUTO's, on FUTO's test
sets, mostly English; the drift_type figures are eclexic's, on theirs. The Czech byte counts are
Codeberg API `size` fields; the ~2 000-gesture estimate is arithmetic on a compression ratio, not a
count. The native code was read, not compiled.

Where the paper disagrees with itself the disagreement is recorded rather than resolved: the input
tensor (8 Savitzky–Golay channels in §2.1 against raw `[1,2,64]` in Appendix B and in HFM's example),
the test-set size (49 970 in §3.6 against 48 538 in the eval tables, the difference being a 0.4 %
trajectory-quality filter), and γ (frozen at 0.30 in training against 0.105 tuned for inference).
Three things the paper promises and does not deliver: an ablation of its own emission-count
regulariser, any evaluation of the context LM, and Appendix I's quarter-disc head variant.

## 10. Decisions taken on 2026-12-12, and the conflict between two of them

### Layout: Czech QWERTZ, three letter rows, no persistent number row — **and it is bilingual**

One layout serves Czech and English at once, with no language switch, which is also what the task
brief demands of the decoder ("bez přepínání jazyka"). Three consequences, and they are design
inputs rather than open questions:

- **One `Φ`, for everything.** The key-centre table is fixed per orientation and never changes with
  the language. Nothing in the encoder path needs to know which language is being typed — which is
  the easy half.
- **The lexicon is the union of two dictionaries, decoded in one beam.** Not two decodes compared
  afterwards: a mixed sentence like *pošli mi feedback k tomu reportu* crosses languages inside one
  sentence, so Czech and English words compete at every beam step. HeliBoard already owns this
  problem and already has machinery for it — `LocaleWeighting.kt` (merged in PR #11) and the
  rank-normalised priors engine 2 uses.
- **And this is where section 2.5's warning bites hardest.** FUTO measured that the frequency term
  **does not transfer between languages** — on Russian, λ_f alone scored *below* raw CTC, and
  normalising frequencies by z-score or rank did not fix it. A bilingual lexicon means two
  frequency distributions in one beam, fitted on one set of scalars. **This is the single riskiest
  part of the whole plan**, it is the part SwiftKey is reportedly best at, and it is why mixed cs/en
  sentences have to be their own measured category from the very first run rather than an average
  over two monolingual numbers.

### Order: the zero-shot spike first. Weights: no — train our own.

**These two cannot both hold.** The spike was "days, not weeks" *because* it runs FUTO's released
encoder and measures what a trained layout-agnostic encoder does on Czech. With no borrowed weights
there is nothing to run: the encoder has to exist first, and training one on the 1 M-swipe MIT
corpus is the single largest piece of work in the project.

The architecture is free either way — the paper is CC BY 4.0, and the FUTO Model Weights License
covers weights only — so "train our own" is legally clean and unusually well specified (Appendices
B, C, D and J give the shape trace, every augmentation range, the exact `L_emit`, and the full
hyperparameter table). It is the schedule that changes, not the feasibility.

Three ways out, and the choice is Olda's:

1. **Borrow the weights offline only, as a reference baseline that never ships.** The attribution
   clause conditions on a "visible notice to end users" in "the product"; an offline measurement on
   a PC has no product and no end users, so nothing is displayed to anyone. The obligation would
   bite the moment it shipped — and it would not ship. This keeps the spike at days, and gives our
   own training run a known-good target to be validated against, which is worth a great deal when
   the paper warns a reimplementation will land "near, not identical". Reading a licence this way is
   a judgement, not a certainty, and it is Olda's judgement to make rather than mine.
2. **Train first, measure second.** Our own encoder on the MIT corpus, then the Czech zero-shot
   test. Weeks instead of days; FUTO say they "never needed more than 1 workstation GPU", so it is
   not out of reach on a PC. The risk is spending those weeks before knowing whether the approach
   reaches Czech at all — which is precisely what the spike existed to de-risk.
3. **Reorder again: the native policy first.** The AOSP-style gesture policy of section 5 needs no
   model, no weights and no licence from anybody. It pays for itself whatever happens to the neural
   branch — the 275-second index build and the 100 000-word cap both go away, and all Czech forms,
   bigrams, the personal dictionary and the bilingual weighting come in. It is also the scaffolding
   the encoder plugs into later, and it can run in parallel with a training effort.

**Resolved the same day: option 3.** Olda chose the native policy first — it needs no model, no
weights and no licence from anyone, and it pays for itself whatever happens to the neural branch.
The design is at `docs/superpowers/specs/2026-12-12-native-gesture-policy-design.md`, where approach
A (rebuild AOSP's `Traversal`/`Scoring`/`Weighting` triple) was chosen over exposing the trie to the
Kotlin decoder through JNI (B) or writing our own native beam in new files (C). The conflict above
therefore stands unresolved rather than decided: **the zero-shot Czech measurement has not been
made, and cannot be until either the weights are borrowed or an encoder is trained.** Section 2.6's
83–87 % remains a borrowed expectation, not a measurement of this project.

Nothing has been built.
