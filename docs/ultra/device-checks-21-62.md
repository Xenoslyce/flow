# Owner device checks — ULTRA-021 (live pause) and ULTRA-062 (discovery lock-free)

These checks need a real phone (Twitch/Kick streams and perceived Home responsiveness). The
helper is read-only: it never clears logcat buffers, never dumps historical logs, never changes
app data or settings, and never touches firmware. It captures only the verified Flow process for a
bounded time/size and stops on ambiguity or a PID change.

## 1. Connect the phone and identify the exact target

1. Enable Developer options → USB debugging on the phone.
2. Plug in USB and accept the RSA prompt.
3. List devices read-only:

   ```bash
   adb devices -l
   ```

   Pick the exact serial of the phone you are testing (not `emulator-*`).

4. Run the helper with that serial and the installed Flow package id (use
   `io.github.aedev.flow`, `.debug`, `.nightly`, or `.nightly.pr`):

   ```bash
   scripts/ultra/device_checks_21_62.sh \
     --serial <SERIAL> \
     --package io.github.aedev.flow.nightly
   ```

   Open Flow first so it has a single running process. If `--package` is omitted, the helper only
   proceeds when exactly one known Flow package is installed; multiple installed flavors fail
   closed. The script verifies the serial is attached in state `device`, the exact package is
   installed, and exactly one numeric PID exists for that package. It prints the private output
   directory (mode `0700`, files `0600`) and streams logs with:
   `logcat --pid=<verified pid> -b main -v threadtime -T 1`.

   **No log clearing.** Unlike the previous helper, it never runs `logcat -c` and never runs
   `logcat -d`. Capture is bounded (default 15 minutes / 4 MiB; override with
   `--duration` up to 1800 seconds and `--max-bytes` up to 16 MiB) and stops automatically if the
   Flow PID changes/disappears, if the capture process exits, or if adb is ambiguous/fails. A forced
   stop exits non-zero and marks the session incomplete in `session.txt`; do not combine partial
   sessions—restart and redo the check. `-T 1` starts at the newest existing main-buffer line rather
   than clearing, so at most one pre-existing Flow line may appear.

   Do not run a second logcat capture at the same time. Press Enter in the helper terminal when both
   checks are finished; it stops the capture cleanly.

## 2. ULTRA-021 — live pause and stale stream resolution

Do this on **Twitch** and **Kick** (repeat for each provider) while the helper is running:

1. Open a live stream and let it play. **Pause manually.**
2. Rotate portrait ↔ landscape, then press Home and return to Flow.
   - Expected: stream stays **paused**; no automatic playback or restart.
3. Tap play. Rotate and background/return while playing.
   - Expected: playback continues normally, one audio track, previous quality/resolution intact.
4. Start opening live stream **A**, and while it is still resolving/loading choose live stream **B**.
   - Release A normally (back), then retry this once cancelling A (back twice / close Flow).
   - Expected: B plays; A never starts audio or reports a stale error later; retry and quality still work.

**What the log gives you:** none of these pause/rotation assertions are currently logged by the
live-stream screen/ViewModel, so this logcat capture is **supplementary diagnostics only** (it can
help correlate a visible failure with process logs/crashes). It does **not automatically prove**
pause intent, rotation state, audio ownership, or stale-resolution handling. Your manual
pass/fail result per provider and step is the primary evidence. If you want visual proof, record
the phone screen with your normal recorder while doing the steps; do not rely on a log line that
does not exist.

Record for each provider: device model, time, Pass/Fail per step, and any visible error. Note the
matching time window if a step fails before pressing Enter so logs can be correlated.

## 3. ULTRA-062 — discovery generation latency / responsiveness

Flow generates discovery queries without holding the learning/ranking lock; this check is about
perceived blocking, not a new UI feature.

1. Open Home and pull-to-refresh (or reopen Home after a feed refresh). Repeat 3 times.
2. While discovery/search results are loading, tap tabs, scroll, and open a video card.
   - Expected: the app stays responsive; no freeze, ANR, or feed stall while discovery runs.
3. Record your observation for each refresh (none / minor / blocked) and, if useful, an
   end-to-end stopwatch time from refresh tap to feed fill.

**What the old log line did and did not measure:** `HomeViewModel`'s
`Wave 1 fetch completed in <N>ms` starts *after* `generateDiscoveryQueries(resetDepth = true)` returns
and includes network search/related fetches. It does **not** time discovery-query generation or
lock wait, and `neuro.rank`/`home.wave1` are Trace sections, not plain logcat lines. Therefore do
not report that line as "discovery latency" or as proof that the lock-free fix met a latency
target. The primary evidence for #62 here is the subjective interaction check (no freeze/ANR/stall
while discovery runs). A real latency claim needs Perfetto/Trace output or dedicated instrumentation
on a separate reviewed build.

## 4. What to send back

Send:
- the three pass/fail lines from section 2 (per provider) and section 3 observations;
- the private output directory path printed by the helper, containing `device.txt`,
  `session.txt`, and `logcat.txt` (bounded to the verified Flow PID).

The capture is limited to the verified Flow PID on the main buffer and bounded by time/bytes, but
Flow logs may still contain video titles, ids, or other app metadata—review before sharing. The
helper never captures other apps' `AndroidRuntime` logs globally and never clears device logs.

## 5. Failure behavior (fail closed)

| Condition | Behavior |
|---|---|
| Missing/invalid `--serial`, serial not attached/unique/authorized `device` | Exit non-zero before capture |
| Multiple installed Flow flavors without `--package`, or requested package absent | Exit non-zero before capture |
| Flow not running or `pidof` returns zero/multiple/non-numeric PIDs | Exit non-zero before capture |
| Flow PID changes/disappears during capture, or `pidof` query fails | Stops capture, logs `pid_changed` (detail `unavailable` or `empty_or_multiple`) in `session.txt`, exit non-zero |
| Capture reaches duration or byte limit | Stops capture, marks `duration_limit_reached`/`size_limit_reached` (truncated to byte bound), exit non-zero |
| `adb logcat` exits on its own | Marks `capture_exited`, exit non-zero |
| Enter pressed | Stops capture, marks `operator_finished`, exit 0 |
| Output path already exists or is a symlink | Refuses to overwrite; choose a new path |
| Signal (INT/TERM/HUP) | Kills capture child, reaps it, records signal/error completion, exits non-zero |
