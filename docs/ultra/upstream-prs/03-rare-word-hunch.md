# Upstream PR draft 3: one video is a hunch, not an interest in each word of its title

Status: draft for Bandit to read. Not opened. Divergence log entry 12.

The fork's commits (`2f60afe1c`, `9f6f48528` and the `NeuroScoring.kt` part of `f107a800f`) don't
apply to upstream as they are: upstream's `topicScore` takes no topic map, which the fork added
with draft 2's change. The port below drops that argument in two calls. It applies to upstream
`main` as of Dec 11 (`1ee128fc8`), checked in a throwaway worktree, and ktlint passes on it.
Upstream changed `FlowNeuroEngine.kt` three times since the fork's base (feedback undo,
members-only videos, collaboration channels); none of them touches this code.

Before it is opened: a branch `upstream-pr/rare-word-hunch` cut from upstream `main` with the
ported commit, built and unit-tested on the fork's CI, the rare word scenario run on it and on
`main`, and the Validation boxes below ticked only for what those runs show. Two calls for Bandit:
whether the scenario test goes in with it (as `RareWordBenchmarkTest`, without the Ultra name),
and whether to send it after draft 2, so the fork's commits go as they are with no port.

---

**Title:** fix(neuro): one video is a hunch, not an interest in each word of its title

## Summary

Before: past cold start, one word of one video's title could become a confirmed interest. The
engine weighs a word by how rare it is in the viewer's own watch history, so a word seen once
outweighs the subject they watch every day. In #2735, one Minecraft video titled "DOMINATING THIS
TOURNAMENT" made "tournament" an interest. A full watch passed as confirmed evidence, so the word
escaped topic probation, went out as a discovery search, and made chess, football and esports
tournaments count as related to the viewer in Home's diversity pass.

After: a topic is a one-video hunch when the viewer is past cold start (30 interactions), its
score is under 0.10 (twice `TOPIC_ACQUISITION_FLOOR`, what one video plants), its evidence is a
single video, and the viewer said nothing explicit about it. A hunch:

- stays on probation (`hasConfirmedTopicEvidence` is false for it),
- is no reason for a discovery search (`hasDiscoveryEvidence`),
- doesn't make a candidate related in the diversity pass (rank's viewer vector leaves it out).

Topics the viewer picked keep counting, and so does every topic of a viewer still in cold start,
where every topic starts from one video. A second video, a like or a score past 0.10 ends the
hunch. Nothing new is stored, so the brain's format doesn't change.

Measured with a scenario test that drives the real `FlowNeuroEngine` the way
`NeuroLearningBenchmarkTest` does: 60 Minecraft videos, 30 cooking, the one tournament video, then
12 ranks of a pool of 100 unseen videos: 20 each of Minecraft, cooking, off-subject tournaments,
chess and other subjects, each subject from seven channels never watched. Position-weighted shares
of the top 20, on the fork's CI
(GitHub's `ubuntu-24.04` runner, desktop JVM), the commit before against the commit after:

| Measure | Before | After |
|---|---|---|
| Off-subject tournaments after the history | 0.216 | 0.000 |
| Minecraft after the history | 0.512 | 0.722 |
| Taps on an off-subject tournament in 5 days, one a day if one is in the top 10 | 5 | 0 |
| Off-subject tournaments after those days | 0.236 | 0.000 |
| Chess after six chess videos watched through | 0.138 | 0.138 |

The last row is the control: a viewer who means a new subject gets it as fast as before. Two runs
gave the same numbers. The existing eval suite's learning, rejection and music floors didn't move.
Its serving measures moved both ways by under 0.01, as much as they move between two runs of
unchanged code.

Cost: the change's own work, timed alone once warmed up, is at most 0.14 ms a rank on the JVM
(one pass over the viewer's topics, 28.5 µs for 200, and up to 2,400 hunch checks at 45 ns).
`NeuroRankCostBenchmarkTest`, which warms up for five ranks, came out slower with the change in
every run on the fork's CI: 0.44x to 0.88x, and 0.66x with the two builds measured in the other
order, so the cost is real there. After 200 warm-up ranks the two builds are within the runner's
noise (0.78x and 0.96x, where two identical engines gave 1.42x). So the extra cost sits in the
first ranks of a fresh JVM. Not measured: time on a phone.

## Related issue

Fixes #2735.

## Change type

- [x] Bug fix
- [ ] Feature
- [ ] Refactor or maintenance
- [ ] Build, packaging, or CI
- [ ] Documentation

## Validation

- [ ] `./gradlew :app:assembleGithubDebug`
- [ ] `./gradlew :app:testGithubDebugUnitTest` (the Neuro eval suite, `NeuroBenchmarkTest` and
  `NeuroLearningBenchmarkTest` rank and plan discovery through the changed code)
- [ ] The rare word scenario before and after, same runner.
- [ ] `NeuroRankCostBenchmarkTest` before and after, same runner, a few times each.
- [ ] I ran any additional flavor-specific build or test tasks affected by this change.
  Not applicable.
- [ ] I manually tested the affected behavior on an Android device or emulator.

**Test device and Android version:** none.

## Risk and compatibility

A viewer who takes to a subject from one video, and watches nothing else of it, now gets it as a
hunch until a second video or a like: videos on it get the probation damping any unconfirmed
topic gets, it isn't searched for, and it doesn't count as related. The control row shows that
once more videos follow, the subject comes in at the same speed as before.

No schema, preference, network, playback or background change.

- [x] The change does not introduce secrets, private data, or unexpected telemetry.
- [x] New user-facing text uses Android string resources. (None added.)
- [x] Dependency and lockfile changes are intentional and limited to this PR. (None.)
- [x] Room schema changes include the required version bump and migration, or this PR does not
  change the Room schema.
- [x] Breaking changes and upgrade steps are clearly documented. (None.)

## The diff

42 lines added and 3 removed, ported to upstream `main`:

```diff
diff --git a/app/src/main/java/io/github/aedev/flow/data/recommendation/FlowNeuroEngine.kt b/app/src/main/java/io/github/aedev/flow/data/recommendation/FlowNeuroEngine.kt
--- a/app/src/main/java/io/github/aedev/flow/data/recommendation/FlowNeuroEngine.kt
+++ b/app/src/main/java/io/github/aedev/flow/data/recommendation/FlowNeuroEngine.kt
@@ -2322,7 +2322,7 @@ class FlowNeuroEngine internal constructor(
 
             // Apply diversity reranking
             val extraExploration = if (brain.consecutiveSkips >= NeuroScoring.BOREDOM_SKIPS) 1 else 0
-            val viewer = NeuroVectorMath.PreparedVector(brain.interests)
+            val viewer = NeuroVectorMath.PreparedVector(NeuroScoring.relatedInterests(brain, lemmatizedPreferred))
             // Every diversity phase asks, so each candidate is judged once.
             val unrelated = HashMap<String, Boolean>()
             val isUnrelated = { candidate: ScoredVideo ->
diff --git a/app/src/main/java/io/github/aedev/flow/data/recommendation/NeuroDiscovery.kt b/app/src/main/java/io/github/aedev/flow/data/recommendation/NeuroDiscovery.kt
--- a/app/src/main/java/io/github/aedev/flow/data/recommendation/NeuroDiscovery.kt
+++ b/app/src/main/java/io/github/aedev/flow/data/recommendation/NeuroDiscovery.kt
@@ -302,6 +302,8 @@ internal class NeuroDiscovery(
         val evidence =
             brain.topicEvidence[base] ?: brain.topicEvidence[topic]
                 ?: return false
+        // One video, however well watched, is no reason to search for each word of its title (#2735).
+        if (NeuroScoring.isOneVideoHunch(topic, brain, NeuroScoring.topicScore(brain, topic))) return false
 
         return evidence.explicitSignals > 0 ||
             evidence.watchSignals >= 2 ||
diff --git a/app/src/main/java/io/github/aedev/flow/data/recommendation/NeuroScoring.kt b/app/src/main/java/io/github/aedev/flow/data/recommendation/NeuroScoring.kt
--- a/app/src/main/java/io/github/aedev/flow/data/recommendation/NeuroScoring.kt
+++ b/app/src/main/java/io/github/aedev/flow/data/recommendation/NeuroScoring.kt
@@ -180,6 +180,10 @@ internal object NeuroScoring {
     const val TOPIC_ACQUISITION_FLOOR = 0.05
     const val TOPIC_ACQUISITION_TOP_K = 3
 
+    // Twice what one video plants: a topic learned more strongly than this has more than one video behind it (#2735).
+    // Declared after the floor because a const can't read one declared below it.
+    const val HUNCH_MAX_SCORE = 2 * TOPIC_ACQUISITION_FLOOR
+
     // ── Tag co-occurrence edges (from opened videos' real tags) ──
     const val TAG_AFFINITY_TOKENS = 6
     const val TAG_AFFINITY_INCREMENT = 0.05
@@ -1159,7 +1163,7 @@ internal object NeuroScoring {
 
     // ── Topic probation (damp brand-new, unconfirmed topics on mature brains) ──
 
-    private fun topicScore(
+    internal fun topicScore(
         brain: UserBrain,
         topic: String,
     ): Double {
@@ -1169,13 +1173,46 @@ internal object NeuroScoring {
             ?.value ?: 0.0
     }
 
+    /**
+     * A weak topic whose only evidence is one video watched, with nothing said about it. Watching a video
+     * through, even twice, confirms that video and not each word of its title: one Minecraft video called
+     * "DOMINATING THIS TOURNAMENT" made "tournament" an interest, so chess, football and esports
+     * tournaments counted as related and went out as searches (#2735). Every topic of a new viewer starts
+     * from one video, so they keep the old reading.
+     */
+    fun isOneVideoHunch(
+        topic: String,
+        brain: UserBrain,
+        score: Double,
+    ): Boolean {
+        if (brain.totalInteractions < COLD_START_THRESHOLD || score >= HUNCH_MAX_SCORE) return false
+        val evidence = brain.topicEvidence[stripDomainTag(topic)] ?: brain.topicEvidence[topic] ?: return false
+        return evidence.explicitSignals == 0 && evidence.videoIds.size == 1
+    }
+
+    /** The [UserBrain.interests] that make a candidate related: picked topics, and every topic but a one-video hunch. */
+    fun relatedInterests(
+        brain: UserBrain,
+        lemmatizedPreferred: Set<String>,
+    ): ContentVector {
+        val interests = brain.interests
+        if (brain.totalInteractions < COLD_START_THRESHOLD) return interests
+        val kept =
+            interests.topics.filter { (topic, score) ->
+                stripDomainTag(topic) in lemmatizedPreferred || !isOneVideoHunch(topic, brain, score)
+            }
+        return if (kept.size == interests.topics.size) interests else interests.copy(topics = kept)
+    }
+
     private fun hasConfirmedTopicEvidence(
         topic: String,
         brain: UserBrain,
         lemmatizedPreferred: Set<String>,
+        score: Double,
     ): Boolean {
         val base = stripDomainTag(topic)
         if (lemmatizedPreferred.any { it.equals(base, ignoreCase = true) }) return true
+        if (isOneVideoHunch(topic, brain, score)) return false
 
         val evidence = brain.topicEvidence[base] ?: brain.topicEvidence[topic]
         return evidence != null &&
@@ -1207,7 +1244,7 @@ internal object NeuroScoring {
         val probationaryCount =
             topTopics.count { topic ->
                 val score = topicScore(brain, topic)
-                score in 0.015..0.20 && !hasConfirmedTopicEvidence(topic, brain, lemmatizedPreferred)
+                score in 0.015..0.20 && !hasConfirmedTopicEvidence(topic, brain, lemmatizedPreferred, score)
             }
 
         if (probationaryCount == 0) return 1.0
```
