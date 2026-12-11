# Upstream PR draft 1: fold plain ASCII text without the Unicode normalizer

Status: draft for Bandit to read. Not opened. Divergence log entry 1.

Before it is opened: a branch `upstream-pr/fold-ascii` cut from upstream `main` with this one
commit, built and unit-tested on the fork's CI, and the Validation boxes below ticked only for
what that run shows.

---

**Title:** perf(search): fold plain ASCII text without the Unicode normalizer

## Summary

Before: `String.foldForSearch()` sent every string through `Normalizer.normalize(NFD)` and the
diacritics regex, plain ASCII included, though ASCII has nothing to decompose or strip.

After: ASCII text comes back lowercased, or as it is when it has no capitals. Any other text takes
the old path unchanged, so every result is the same string as before.

It is the hottest call when the local library is built and when songs are matched: seven files
fold titles and names through it.

Measured on the JVM with a 10,000-song generated library (the fork's
`UltraLocalLibraryBenchmarkTest`), this change alone, desktop, median of its runs:

| Measure | Before | After |
|---|---|---|
| Fold the whole library for search | 44 ms | 26 ms |
| Build the library | 201 ms | 164 ms |
| Fold one short ASCII title | 0.56 µs | 0.11 µs |

Not measured: time on a phone. These are desktop JVM wall times and compare code with code. (The
fork's CI shows 45.1 to 27.7 ms for the fold, but that run also carries other fork changes, so the
table above uses the isolated local run.)

## Related issue

None.

## Change type

- [ ] Bug fix
- [ ] Feature
- [x] Refactor or maintenance
- [ ] Build, packaging, or CI
- [ ] Documentation

## Validation

- [ ] `./gradlew :app:assembleGithubDebug`
- [ ] `./gradlew :app:testGithubDebugUnitTest` (`FilterBySearchTest` covers accents, case and
  plain ASCII)
- [ ] I ran any additional flavor-specific build or test tasks affected by this change.
  Not applicable.
- [ ] I manually tested the affected behavior on an Android device or emulator. Not applicable:
  nothing visible changes.

**Test device and Android version:** none.

## Risk and compatibility

A pure function returns the same strings as before. No schema, preference, network, playback or
background change.

- [x] The change does not introduce secrets, private data, or unexpected telemetry.
- [x] New user-facing text uses Android string resources. (None added.)
- [x] Dependency and lockfile changes are intentional and limited to this PR. (None.)
- [x] Room schema changes include the required version bump and migration, or this PR does not
  change the Room schema.
- [x] Breaking changes and upgrade steps are clearly documented. (None.)

## The diff

```diff
-fun String.foldForSearch(): String =
-    Normalizer
+fun String.foldForSearch(): String {
+    // ASCII has no accents to strip, so only the case changes; skips the normalizer and the regex.
+    if (all { it.code < 0x80 }) return if (any { it in 'A'..'Z' }) lowercase() else this
+    return Normalizer
         .normalize(this, Normalizer.Form.NFD)
         .replace(DiacriticsRegex, "")
         .lowercase()
+}
```
