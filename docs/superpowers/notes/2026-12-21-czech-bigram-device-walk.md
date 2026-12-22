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

## One thing this did NOT verify, and it is a real finding

`DictionaryFacilitator.getNgramProbability` returns `NOT_A_PROBABILITY` (-1) for all four pairs,
including `je -> to`, which has no diacritics and whose successors the same test reads off the same
file in the same run.

That helper is **not** the suggestion strip's path -- the strip goes through each dictionary's
`getSuggestions`, which is what the table above exercises. But it is not unused either:
`suggestions/Suggest.kt:327` rescores swipe-typing candidates with it (F3). So **swipe typing gets
nothing from this dictionary while the strip gets everything.**

Why is not yet known. The chain checks out by reading: `DictionaryFacilitatorImpl.kt:587` asks
`dictionaryGroups[0].getDict(TYPE_MAIN)`, that is the `DictionaryCollection`,
`DictionaryCollection.getNgramProbability` takes the maximum over its members, and the diagnostic
above proves `ngram` is one of them. `NgramDictOnDeviceTest` got 109 out of the same call on a toy
dictionary built the same way, so the call does work in principle. The difference between that case
and this one has not been found, and guessing at it was stopped in favour of writing it down.

Not chased here because it is a separate feature from the dictionary, it predates this branch, and
the dictionary's own job is done and proven. It wants its own task.
