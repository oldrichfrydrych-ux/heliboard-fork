# Swipe index build — what is still open

The plan (`docs/superpowers/plans/2026-11-30-swipe-index-build.md`) is built and its review is
closed. This records what did not get verified and what was deliberately left, because the working
ledger lives in git-ignored scratch and that is how the recorded gesture dataset's pointer was lost.

## Needs Olda, not code

**The foreground service has never been observed starting.** `cz.olda.keyboard.debug` is not in
`enabled_input_methods`, so `onWindowShown` cannot fire, and `android:exported="false"` correctly
blocks a shell start (which would have been exempt from the background-start restriction anyway, so
it was never a substitute). The APK is installed and the check is one `logcat` — the diagnostic
table is in `2026-11-30-swipe-service-spike.md`. Until it is run, goal 1 of the design is
**unverified**, not met.

**The recall figures cannot be reproduced.** `IndexBuilder.DEFAULT_CAP`'s table was measured before
the tie-break became explicit, and the tie-break changes which equally-probable words survive the
cap. Re-measuring needs the recorded gesture set; its directory pointer
(`.superpowers/swipe-data-dir.txt`) and the on-device fixtures are both gone, so
`DeviceFixtureWriterTest` and `SwipeIndexOnDeviceTest` are gated off. The latency figures are
unaffected — they depend on how many words are scored, not which — and the shipped cap of 100 000
was chosen on the latency budget, which still holds.

**The device checklist for gesture typing has still never been walked**: a Czech word with
diacritics, `c-e-s-k-y` → `česky`, an English word, a tap, a scribble, a gesture off the edge, a
layout switch mid-gesture. Also needs the IME enabled.

## Deferred on purpose

From the whole-branch review, judged minor and left:

- `loadCached` runs outside the single-flight guard and `publish` makes two unsynchronised writes,
  so a dictionary import landing in a millisecond window can leave `current` and `builtFor` from
  different builds — worst case a stale vocabulary believed current for the life of the process.
  One `synchronized` around `publish` closes it.
- A kill between `WordIndex.write`'s temp write and its rename orphans `swipe-index.bin.tmp`
  forever, and nothing deletes it.
- The walk thread has no `onDestroy` and no cancellation flag, so nothing can interrupt a
  275-second walk once it starts.
- `SwipeIndexServiceTest.aDictionaryThatCannotBeWalkedIsSkippedRatherThanFailingTheBuild` now
  contradicts the behaviour it names — the build *is* reported FAILED. It passes because it asserts
  only the index contents. Rename it.
- `POST_NOTIFICATIONS` is declared nowhere, so on API 33+ the foreground notification cannot reach
  the drawer. The design permits this, but it means the notification is not a user-visible surface
  on this phone, and the settings row is the only one.

Earlier, from the integration review (PR #7), still standing: the index executor is never shut down;
choosing `NATIVE` with no sideloaded library silently disables gesture decoding with nothing in the
UI to say so; `KeyboardKeyMap.cached` holds one `Keyboard` for the life of the process; a gesture in
a field with `IME_FLAG_NO_SUGGESTIONS` is decoded and committed, as upstream also does.
