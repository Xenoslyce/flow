# Upstream PR draft 2: keep the work a Home rank repeats

Status: draft for Bandit to read. Not opened. Divergence log entry 5.

The commit (`1fb407fa4`) applies cleanly to upstream `main` as of Dec 11 (`1ee128fc8`), checked
with a cherry-pick onto it. Upstream changed `FlowNeuroEngine.kt` three times since the fork's
base (feedback undo, members-only videos, collaboration channels); none of them writes the IDF
table. The new `revert()` replaces `currentUserBrain` only and leaves the engine's own IDF table
as it is, so the kept snapshot stays right there too.

Before it is opened: a branch `upstream-pr/home-rank-memo` cut from upstream `main` with this one
commit, built and unit-tested on the fork's CI, `NeuroRankCostBenchmarkTest` run on it and on
`main` on the same runner a few times each, and the Validation boxes below ticked only for what
those runs show.

---

**Title:** perf(neuro): keep the work a Home rank repeats

## Summary

Before: every `rank()` stemmed the same words again, tokenized the same titles again for
likeness, copied the whole IDF table (up to 20,000 entries), scanned the taste profile once per
candidate in the probation check, and built two sets for every Jaccard comparison.

After: those answers are kept while they can't change.

- `NeuroStemmer.key` keeps each word's key per language profile. A word's key under one profile
  never changes. Cleared at 8,192 words.
- `NeuroTokenizer.tokenizeForSimilarity` keeps each title's word set while the key language and
  the language profile stay the same. Cleared at 2,048 titles; a Home pool is a few hundred.
  Callers only read the returned set.
- `FlowNeuroEngine` keeps one IDF snapshot until a document is counted, the table is compacted,
  or the brain is loaded, reset or maintained. Those are the only places the table changes.
- The probation check reads one topic map built once per rank (`ScoringParams.globalTopicsByBase`)
  instead of scanning `globalVector.topics` per candidate.
- Jaccard likeness counts the intersection instead of building the intersection and union sets.

Ranks are unchanged: a dump of every rank over the eval fixtures is identical before and after.

Measured with the existing `NeuroRankCostBenchmarkTest` on the fork's CI (GitHub's
`ubuntu-24.04` runner, desktop JVM). The six files this touches are identical in the fork and in
upstream at the time, so the before side is upstream's ranking code.

| Run | Before (median) | After (median) | Ratio |
|---|---|---|---|
| 126, this commit alone, same runner | 24.8 ms | 10.9 ms | 2.28x |
| 128, same runner | 33.4 ms | 19.7 ms | 1.70x |
| 137, same runner | 24.3 ms | 16.2 ms | 1.50x |

Run 126 also gave p90 40.5 to 19.5 ms and the median with the lane floor 28.1 to 14.5 ms. Runs
128 and 137 compared whole fork builds whose other changes don't touch ranking, so the gain is
between 1.5x and 2.3x depending on the run. The runner itself moves that much on unchanged code.

Not measured: time on a phone. These are JVM wall times and compare code with code. Memory: the
memos hold at most 8,192 short strings per language profile and 2,048 small word sets.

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
- [ ] `./gradlew :app:testGithubDebugUnitTest` (the Neuro eval suite, `NeuroBenchmarkTest`,
  `NeuroLearningBenchmarkTest` and the tokenizer and stemmer tests all go through these paths)
- [ ] `NeuroRankCostBenchmarkTest` before and after, same runner.
- [ ] I ran any additional flavor-specific build or test tasks affected by this change.
  Not applicable.
- [ ] I manually tested the affected behavior on an Android device or emulator. Not applicable:
  ranks are the same.

**Test device and Android version:** none.

## Risk and compatibility

Every kept answer is keyed on everything its computation reads today: the word and profile for
the stemmer, the key language and profile for title sets (the key spec is fixed per tokenizer),
and every write to the IDF table drops the snapshot. If a later change makes a key depend on
something else, the memo has to key on that too. The memos are thread-safe maps, and the stemmer
still keeps its per-thread Snowball instances.

No schema, preference, network, playback or background change.

- [x] The change does not introduce secrets, private data, or unexpected telemetry.
- [x] New user-facing text uses Android string resources. (None added.)
- [x] Dependency and lockfile changes are intentional and limited to this PR. (None.)
- [x] Room schema changes include the required version bump and migration, or this PR does not
  change the Room schema.
- [x] Breaking changes and upgrade steps are clearly documented. (None.)

## The diff

81 lines added and 9 removed across `FlowNeuroEngine.kt`, `NeuroModels.kt`, `NeuroScoring.kt`,
`NeuroStemmer.kt`, `NeuroTokenizer.kt` and `NeuroVectorMath.kt` under
`app/src/main/java/io/github/aedev/flow/data/recommendation/`. See `git show 1fb407fa4` on the
fork. The two smallest parts:

```diff
     ): Double {
         if (tokens1.isEmpty() || tokens2.isEmpty()) return 0.0
-        val intersection = tokens1.intersect(tokens2).size
-        val union = tokens1.union(tokens2).size
+        // Counted rather than built: the diversity pass compares titles hundreds of times per rank.
+        val small = if (tokens1.size <= tokens2.size) tokens1 else tokens2
+        val large = if (small === tokens1) tokens2 else tokens1
+        val intersection = small.count { it in large }
+        val union = tokens1.size + tokens2.size - intersection
         return if (union > 0) intersection.toDouble() / union else 0.0
```

```diff
     private fun takeIdfSnapshot(): IdfSnapshot =
-        IdfSnapshot(
+        idfSnapshotCache ?: IdfSnapshot(
             wordFrequency = idfWordFrequency.toMap(),
             totalDocs = idfTotalDocuments,
-        )
+        ).also { idfSnapshotCache = it }
```
