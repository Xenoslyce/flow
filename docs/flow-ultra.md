# Flow Ultra

Status: **under way on branch `ultra` since 2026-12-11.** Any agent or person picking this fork up
reads the Flow Ultra section of `AGENTS.md`, then this file. Bandit gave these instructions on 2026-12-11; they are kept here so they survive
context resets.

The gate was met at `e385b1dc3` on `omega` (fork CI run 105 green). It is tagged
`flow-features-done` locally; this environment can't push tags, so the tag exists on GitHub only
once someone creates it from their own clone (`git tag flow-features-done e385b1dc3` then
`git push origin flow-features-done`). Branch `ultra` starts from that commit.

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

## Bandit's additions (verbatim, 2026-12-11 06:50Z)

> Keep the current application ID and signing key so Flow Ultra installs over my existing Flow+
> with all data intact. Verify an in-place upgrade before handing it to me.
>
> Backups: one-tap and scheduled full backup and restore of everything: settings, library data,
> playlists, likes, history, play counts, recommendation data, EQ profiles, theme, and service
> sign-ins (Last.fm, Libre.fm, ListenBrainz, and any others the app actually has). The app never
> logs into YouTube directly, so don't add a YouTube sign-in. Encrypt the whole file with a
> passphrase using standard, well-reviewed crypto (authenticated encryption plus a strong key
> derivation function), never homemade. It must restore on a different phone. Store tokens or
> session keys, not passwords, wherever the service allows. Keep on-device secrets protected by
> Android Keystore, never log or commit them. Version the format, restore older backups, fail
> safely without wiping existing data, and test a full round trip on a clean install.
>
> Identity and docs (do this last, once the numbers and features are real):
>
> AGENTS.md: audit it and any other agent or contributor instruction files against the actual
> code. You have permission to rewrite, override, or restructure the fork's guidance where it's
> stale or conflicts with these goals. Record the Flow Ultra goals permanently there: performance
> with proven floors, no feature regressions, upstream mergeability with a divergence log,
> upstreaming measurable wins, MD3E (Flow Next) by default with Cassette as a switch, and a
> mature, non-childish feel. Keep upstream's still-useful conventions, especially for PRs sent
> back to them.
>
> README: overhaul it for Flow Ultra. Say what it is, how it differs from upstream, features and
> where to find them, screenshots, measured benchmarks with method, install and build steps, how
> we sync upstream, and known limits. State clearly that this is a personal, unofficial fork, and
> credit Flow and every borrowed component. No unverified claims, no hype, no personal info.
>
> Branding: name it Flow Ultra and make an original app icon, including adaptive and themed
> (monochrome) versions. It should be recognizably distinct from upstream, mature, readable at
> small sizes, and at home in both themes. No third-party logos. Check the license and any name
> or asset restrictions before reusing upstream art. Show me 3 or 4 icon directions before
> applying one.
>
> Also, once the mobile version is in a good state, the big task of cloning this to our Flow
> Desktop for Flow Ultra Desktop will be later.

Order inside Flow Ultra: performance and theme work first, backups alongside, then identity and
docs (AGENTS.md, README, name and icon) last, once the numbers and features are real. Flow Ultra
Desktop (porting to the private flow-desktop repo) starts only after mobile is in good shape, and
only when Bandit says so.

## Bandit's addition (verbatim, 2026-12-11 07:20Z)

> Also check upstream Flow engine tuning/etc and think if you can meaningfully improve it/tune/add
> onto it for Flow Ultra

What that means here: review upstream Flow's recommendation and music engines (their weights,
decay, exploration and ranking settings) against the measured benchmarks and the research in
`docs/radio.md`, and change only what a benchmark or a listening-history replay shows is better.
Each change is recorded with its before and after numbers.

## Checkpoints that wait on Bandit

- Each upstream PR is shown to Bandit before it is opened.
- Screenshots of the player, library and settings in both themes (Flow Next and Cassette) come
  before the theme rolls out to every screen. Cassette is dropped for now, see below.
- The divergence log lives at `docs/ultra/divergence-log.md` once work starts.
- 3 or 4 icon directions are shown before one is applied.
- An in-place upgrade over the current install (same application ID and signing key, data kept)
  is verified before a Flow Ultra build is handed over.
- Any Room schema change (backups may need one) is asked about first.

## Decisions since the brief

- 2026-12-11: Cassette is dropped for now. Bandit saw drawn mockups of the player, library and
  settings next to Flow Next and said to drop it. Flow Next is the only look. Until Bandit brings
  it back, read "MD3E with Cassette as a switch" in the AGENTS.md goals and "at home in both
  themes" in the icon brief as Flow Next only. The mockup sources stay outside the repo.
- 2026-12-12: the in-place upgrade checkpoint is met. Fork CI run 180 installed Flow Ultra build
  179 over build 176 (the one on Bandit's phone) on an emulator as an update and kept every
  made-up row, the setting and every file (`docs/ultra/upgrade-check.md`). Each Flow Ultra build
  handed over from here is checked the same way against the build on the phone.
- 2026-12-12: the build is named Flow Ultra (launcher, About and home header, from the nightly
  flavor's strings). Three rounds of drawn icon directions were shown; the owner then chose to get
  the icon drawn by someone else, so none of the drawn directions is applied. When the art
  arrives it goes in as the nightly launcher icon (adaptive foreground and background, and a
  themed monochrome layer), with a matching icon in the cuscon icon pack's style (no tile, black
  outline) as a supplement the owner asked for.
- 2026-12-12: the Flow Ultra goals, the owner's standing rules, fork CI and the rules for upstream
  pull requests are recorded in `AGENTS.md` (Flow Ultra section). The old handoff notes
  (`.github/HANDOFF.md`, `HANDOFF-local-music.txt`) moved to `docs/ultra/history/` as records.
- 2026-12-12: Flow Next is the default look, as the brief says (the owner confirmed it the same
  day). A fresh install, or a phone where nobody touched the switch, gets it; a switch someone set
  by hand, or a backup that carries one, keeps its value (`docs/decisions/0009`). The before and
  after capture that decision asks for comes with the README screenshots.
