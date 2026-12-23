# The Czech next-word dictionary on the phone

Measured 2026-12-22 on the OnePlus CPH2493 (Android 16), from
`app/src/androidTest/.../dict/InstallCzechDictTest.kt`. The built file is
`~/tactus-czech-dict/ngram_cs.dict`, 901,300 bytes: 55,740 words and 144,508 pairs, counted from
24 M lines of OpenSubtitles and all of Czech Wikipedia.

## It installs beside the main dictionary, not instead of it

```
installed: /data/user/0/cz.olda.keyboard.debug/files/dicts/cs/ngram_user.dict, 901300 bytes
dictionaries after:        [main_user.dict, ngram_user.dict]
types the loader admitted: [main, ngram]
```

That last line is the one that matters. `DictionaryFactory.getDictionary` reads the type from the
header's `mIdString`, and `getMainDictsForLocale` adds one dictionary per *type*, so a header of
`dictionary=ngram:cs` loads alongside `main` rather than displacing Olda's hand-added Czech word
list. A file the loader declines is a file nothing ever reads -- and worse, `getDictionary` calls
`killDictionary` on a file it cannot parse, which deletes it. Both checks are assertions in the test.

## Czech words now have successors

Read straight off the installed file, strongest first:

| after | the strip offers |
|---|---|
| `nevím` | co, jak, jestli, proč, o |
| `dobrý` | den, večer, nápad, člověk, důvod |
| `mám` | to, tě, dělat, rád, pro |
| `je` | to, v, na, tu, mi |

Before this, all four were empty. That was the whole complaint.

## The swipe-typing finding, and why there wasn't one

**Resolved on 2026-12-22: there is no swipe-typing defect.** What follows is kept because the way it
went wrong is worth more than the conclusion.

On the first run `DictionaryFacilitator.getNgramProbability` returned `NOT_A_PROBABILITY` (-1) for
all four pairs, including `je -> to`, which has no diacritics and whose successors the same test
reads off the same file in the same run.

That helper is **not** the suggestion strip's path -- the strip goes through each dictionary's
`getSuggestions`, which is what the table above exercises. But it is not unused either:
`suggestions/Suggest.kt:327` rescores swipe-typing candidates with it (F3), so if the -1 were real,
swipe typing would get nothing from this dictionary while the strip got everything.

**The review found the difference, and it was a defect in the test that produced the number.**
`InstallCzechDictTest` never called `Settings.init` or `Settings.getInstance().loadSettings`.
`NgramDictOnDeviceTest` calls both and says in its own KDoc why: without them `resetDictionaries`
throws inside its coroutine and no main dictionary is ever built. And
`DictionaryFacilitatorImpl.kt:587` is
`runCatching { dictionaryGroups[0].getDict(TYPE_MAIN)?.getNgramProbability(...) }.getOrNull() ?: NOT_A_PROBABILITY`
— a null dictionary or any throw yields -1, indistinguishable from a genuine miss. That is why the
sibling test got 109 from the same call and this one got -1 four times.

With the two calls added, the same four probes answer **247**:

```
nevím -> co: 247    dobrý -> den: 247    mám -> to: 247    je -> to: 247
```

So `getNgramProbability` reaches this dictionary, and `Suggest.kt:327` — swipe-typing context
rescoring — gets it too. The finding was never real; the measurement was.

The lesson is the cheaper one: a -1 from an API that reports "absent" and "failed" with the same
value is not evidence of absence until the call is known to have run. The reviewer found that by
reading the sibling test's KDoc, which had said so all along.

## Words Czech shares with English

Measured in the same run, for the worry that English bigrams anchored on real frequencies would
outrank ours at `unigram f=1`:

| after | Czech offers | top successor |
|---|---|---|
| `to` | je, není, bylo | 247 |
| `a` | co, já, to | 247 |
| `on` | je, se, to | 247 |
| `ten` | chlap, kdo, kluk | 247 |
| `me` | — | none |

`me` is empty and should be: it is not a Czech word (`mě` and `mně` are), so the accent handling did
the right thing rather than inventing an entry.

This reads one locale's dictionaries, so it shows what Czech offers for a shared word, **not** how
that ranks against English in a bilingual subtype. The worry was that Czech would be silent for these
words, and it is not. Ranking is still unmeasured, and the spec keeps locale weighting out of scope
until a device result says otherwise.
