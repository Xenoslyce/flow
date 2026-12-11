# Flow Ultra (queued)

Status: **queued, not started.** Any agent or person picking this fork up reads this file first.
Bandit gave these instructions on 2026-12-11; they are kept here so they survive context resets.

## Gate: what has to be true before Flow Ultra starts

Do not start any Flow Ultra work until every feature Bandit asked for on branch `omega` is
finished, tested (fork CI green) and committed. As of 2026-12-11 that means:

1. Raise quiet songs, A-B loop, Spotify/Apple Music/Deezer links, music that survives a video or
   an app close (done).
2. SoundCloud and Bandcamp as their own Web source on Flow's own small clients, no NewPipe
   library (built, in testing).
3. One track, many sources: one identity per song across YouTube, SoundCloud, Bandcamp and
   device files, so scrobbles, play counts and Shazam results stop duplicating. A Room schema
   change needs Bandit's yes first.
4. Radio, stations, the algorithm and mixes rebuilt as one cleaner system with full
   functionality, informed by how Spotify, Tidal, Deezer, Pandora and YouTube Music pick songs.
5. Podcasts cleaned up.
6. README updated for all of the above.

When the gate is met:

1. Tag that commit on `omega` as `flow-features-done` and push the tag.
2. Create branch `ultra` from the tag. All Flow Ultra work happens there, in small revertible
   commits, tested through fork CI like `omega`.
3. Merging anything into `bandit` or publishing a nightly still needs Bandit's explicit yes.

## Bandit's brief (verbatim)

> This will be the new Flow Ultra that truly differentiates this from upstream:
>
> Across the entire codebase: clean up, consolidate, and shrink the code, and make everything 50x
> faster and more efficient. Baseline meaningful benchmarks first (startup, tap-to-audio,
> scrolling, library scan, search, memory, battery, APK size, anything else that matters), make
> them runnable as one command, and re-measure identically. Wherever 50x is impossible, prove the
> floor: what you got, where the remaining cost goes, and why it can't go lower. No removing or
> degrading features, no editing or skipping tests, no unmeasured claims.
>
> Order of work:
> 1. Our own code: fix and optimize it immediately and aggressively.
> 2. Upstream code: where a change is measurably better, apply it in our fork and prepare a small,
>    self-contained PR for upstream with before/after numbers, following their contribution
>    rules. Show me each PR before opening it.
> 3. Assume upstream may reject or ignore it: every change we carry must be cheap to maintain by
>    a future AI or by hand. Isolate it behind clean seams, avoid cosmetic churn, renames, and
>    moves in upstream files, and keep a divergence log covering what changed, why, the measured
>    gain, the files touched, the PR status, and how to re-apply or drop it.
>
> Diverge deeply only when the measured gain clearly justifies the merge cost. We must keep
> pulling official features and updates: prove a merge of the latest upstream builds and passes,
> and rerun benchmarks after every merge to catch regressions. Don't stop at the first win. Small
> revertible commits. Finish with a before/after table and what you couldn't verify.
>
> UI: the existing Flow Next UI overhaul already in the code is the default look and the
> reference implementation of Material 3 Expressive (MD3E). Study it first, along with any notes
> or history on my preferences. I made those calls because the old UI felt childish to me: keep it
> mature and restrained. Expressive means purposeful motion, hierarchy, and shape, not cartoonish
> roundness, oversized elements, or decoration for its own sake. Don't redesign it; extend it
> consistently to every screen, new feature, and anything we touched.
>
> Add one theme switch, "Cassette": neo-industrial, functional Y2K cassette-futurism with
> neo-skeuomorphism (think the ANA 2 synth UI). Dark base, green accents, hard blocky rectangular
> geometry, tactile controls with real depth and pressed states. It is a skin over the Flow Next
> UI, not a second UI: same layouts, navigation, components, accessibility, and behavior.
> Differences live in theme tokens and a few shared component renderers, never in per-screen
> forks. Motion stays springy but tighter and more mechanical.
>
> Function first in both: readable contrast, comfortable touch targets, consistent loading,
> empty, error, pressed, and disabled states. Every feature is easy to find or documented and
> keeps its state across screens, music/video switches, and app restarts. Sensible defaults,
> changeable in settings.
>
> Keep theming in our own layer so upstream merges stay cheap, with no benchmark regressions in
> either theme. First show me the player, library, and settings in both themes as screenshots,
> then roll out and list any screen that still doesn't match.

## Checkpoints that wait on Bandit

- Each upstream PR is shown to Bandit before it is opened.
- Screenshots of the player, library and settings in both themes (Flow Next and Cassette) come
  before the theme rolls out to every screen.
- The divergence log lives at `docs/ultra/divergence-log.md` once work starts.
