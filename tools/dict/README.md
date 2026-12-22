# Building the Czech next-word dictionary

Czech next-word predictions are empty on the phone because predictions come *only* from n-gram
entries, and nothing in the stack has any Czech ones: there is no bundled Czech dictionary, the
hand-added one carries no pairs, and user history needs the same two words typed together more than
once with a 25-second delay before it learns anything. This pipeline builds the pairs.

The design is `docs/superpowers/specs/2026-12-21-czech-next-word-dictionary-design.md`.

## The keyboard never downloads anything

`fetch.sh` runs on a development machine. The app has no `INTERNET` permission and must not get one;
every dictionary it reads was put there by hand or learned on the device.

## 1. Fetch the corpora

```
tools/dict/fetch.sh ~/tactus-czech-corpus
```

Pick a directory **outside the repository** — the script refuses to write inside the working tree.
The two downloads are about 1.3 GB each and are not ours to redistribute, so they are never
committed. Extracting the Wikipedia dump takes a while; the archive is deleted afterwards.

It writes `subtitles.txt`, `wikipedia.txt` and a `SOURCES.txt` recording each URL, the release and
the date. The build classifies a corpus file by what its name starts with, so keep those two names.

| source | what it is | licence |
|---|---|---|
| `subtitles.txt` | the Czech monolingual OpenSubtitles file from OPUS, release in `SOURCES.txt` | see opus.nlpl.eu; attribute **opensubtitles.org** |
| `wikipedia.txt` | Czech Wikipedia article text, one paragraph per line, markup stripped by `wiki-text.pl` | **CC BY-SA 4.0** |

Wikimedia stopped generating abstract dumps, and `wikiextractor` is Python, which this machine has
not got, so `tools/dict/wiki-text.pl` strips the markup instead. It works an article at a time, not a
line at a time -- refs, templates and tables all span lines, and a line-at-a-time filter leaks their
contents as if they were prose. It is still crude, and that is safe here: whatever it leaves behind
is thrown away by `Counting`, which keeps a token only when every character is a Czech or
basic-Latin letter, and makes a discarded token break the run of words rather than join its
neighbours. Leftover markup becomes dropped tokens, never dictionary words.

The attribution in the emitted dictionary's header names both corpora and CC BY-SA, and it is
written by `CombinedEmitter.DESCRIPTION` — keep it there.

## 2. Build

```
./gradlew :app:testInstrumentedUnitTest --tests '*BuildCzechDict*' -PbigHeap \
  -Dcorpus.dir=$HOME/tactus-czech-corpus -Dout.dir=$HOME/tactus-czech-dict
```

**`-PbigHeap` is not optional on a real corpus.** `gradle.properties` raises the heap of the *Gradle
daemon*, not of the test JVM, which defaults to 512 MB; the build holds a corpus half's words and
pairs in maps and will run out hours into the pass. The flag is opt-in so the ordinary suite is
untouched.

Without `-Dcorpus.dir` that test is skipped, so the ordinary suite stays green. It writes
`ngram_cs.combined` and `ngram_cs.dict` into `out.dir`, which should also be outside the repository.

| property | default | what it does |
|---|---|---|
| `-Dmix=` | `3:1` | subtitles to wikipedia. Each half is normalised by its **own** token count before it is weighted, so the ratio means what it says whatever the two corpora's sizes are |
| `-Dtop.k=` | `8` | successors kept per first word |
| `-Dmin.unigram.count=` | `2` | the floor a word must clear, in **parts per million** of the mixed corpus — a rate, not a raw count, so it keeps its meaning as the corpus grows |
| `-Dunigram.f=` | `1` | the probability every word gets. Low on purpose: see below |
| `-Dmin.file.count=` | `1` | prunes each corpus file's counts before they are merged, which is what keeps a real corpus inside the heap |

## What `f=` means, and why the words are given `f=1`

Measured on the phone in `NgramDictOnDeviceTest`, not assumed:

- A bigram's `f` is an **absolute 0..255 frequency**, on the same scale as a word's own `f`. It is
  not a rank. The encoder turns it into one of sixteen steps measured from the **target word's own**
  unigram: `step = max(0, floor((f - (1 + unigram_f + stepSize/2)) / stepSize))` where
  `stepSize = (255 - unigram_f) / 16.5`.
- So a bigram `f` at or below its target's unigram `f` stores step 0 and carries **no preference at
  all**. `CombinedEmitter` computes each successor's `f` backwards out of that arithmetic, from its
  share of the strongest successor's count.
- A prediction's score is `unigram_f + (step + 1) * stepSize`, so it is anchored on the target
  word's unigram. A low `unigram.f` buys the full sixteen steps of separation between our own
  successors — which is what matters while ours are the only Czech pairs — and keeps the words from
  outranking the main dictionary's when the keyboard is correcting what was typed.

## Diacritics

Olda types Czech without diacritics and relies on autocorrect to put them back, which works because
typing folds accents (`CharUtils::toBaseLowerCase`) while **prediction lookup does not**. The
committed word therefore carries its accents, so the keys in this dictionary are corpus-native
accented Czech.

An accent-stripped key must **never** be added. A word the keyboard believes in is a word it stops
correcting, so `zitra` in the wordlist would break the autocorrect that produces `zítra`. Subtitles
are full of accent-less Czech, so `Counting.dropAccentStrippedVariants` drops any token that is the
accent-stripped form of a more frequent accented one. Accent stripping is used only to *find* those,
never to write a key.

## 3. Install it on the phone

The dictionary's type is `ngram`, taken from the `dictionary=ngram:cs` in its header, and that is
what makes it install **beside** the existing Czech `main_user.dict` instead of replacing it — the
installer names the file after the type, and `DictionaryCollection` queries every dictionary it
holds.

Importing it from the keyboard's own settings is the tidy way, but the way it was actually done is
`InstallCzechDictTest`, which copies the file into `files/dicts/<locale>/ngram_user.dict` and then
asserts that the loader admitted it (`types the loader admitted: [main, ngram]`). That assertion is
the reason to prefer the test: `DictionaryFactory.getDictionary` **deletes** a file whose header it
cannot read, so a silent install failure takes the dictionary with it.

```
adb push ngram_cs.dict /sdcard/Android/data/cz.olda.keyboard.debug/files/ngram_cs.dict
tools/run-device-tests.sh helium314.keyboard.dict.InstallCzechDictTest
```

## 4. Measuring it

The held-out set is Olda's **exported Czech user history**, not a slice of the corpus. Tuning the
corpus mix against a held-out slice of the same corpus would only prove the corpus is like itself;
the history is the one Czech text in this project that was typed on this phone by the person the
dictionary is for.

The keyboard's **Debug** settings screen has an "Export dynamic dictionaries" button for this, but
`ExportUserHistoryTest` does the same thing without hunting for it, and is how the export on record
was taken:

```
tools/run-device-tests.sh helium314.keyboard.dict.ExportUserHistoryTest
```

It writes a combined text file per Czech history dictionary, into the app's external files
directory, and the runner pulls it off the phone. One wrinkle before reading one back:
`DictIO.writeCombinedDictionary` can emit empty words for a history dictionary, and
`readCombinedDictionary` builds a `FusionDictionary`, which cannot take them — filter those lines
out first.

```
./gradlew :app:testInstrumentedUnitTest --tests '*EvaluateTest*' -PbigHeap \
  -Dcorpus.dir=$HOME/tactus-czech-corpus -Dhistory=$HOME/tactus-czech-dict/history.combined
```

That builds all three mixes and prints a table of `non-empty`, `top-1` and `top-3`.

**What the export is and is not.** It is biased, and knowing how is the point of reading a score:

- It holds only pairs the keyboard was willing to learn — the same two words typed together more
  than once, outside the 25-second unlearn window — so it over-represents Olda's habits and
  under-represents ordinary Czech he happens to type once.
- It is recent: user history ages entries out, so it reflects the last weeks rather than the year.
- It carries diacritics as the committed words carried them, which is exactly the key space the
  built dictionary has to match.
- It is **never folded into a built dictionary**, only ever measured against. It stays outside the
  repository: it is a record of what one person typed on their own phone.

`non-empty` is the headline. Czech predictions are not wrong today, they are *absent*, so the first
thing worth moving is the share of first words that produce any suggestion at all. `top-1` and
`top-3` say whether what appears is worth looking at.
