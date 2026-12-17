# Owner device checks — ULTRA-021 (live pause) and ULTRA-062 (discovery lock-free)

These two checks need a real phone (Twitch/Kick apps/streams and perceived Home responsiveness).
Both are read-only observations: no data wipe, no settings change, no firmware change.

## 1. Connect the phone

1. Enable Developer options → USB debugging on the phone.
2. Plug in USB, accept the RSA prompt.
3. From the repo root run:

   ```bash
   adb devices -l
   scripts/ultra/device_checks_21_62.sh
   ```

   The helper prints the connected device, starts a filtered log capture (`HomeViewModel`,
   `FlowNeuroEngine`, `AndroidRuntime`) in `/tmp/flow-device-checks-<time>/logcat.txt`, and waits
   while you do the two checks below. Press Enter in that terminal when done.

Use the installed nightly (or a debug build of the latest `ultra` candidate).

## 2. ULTRA-021 — live pause and stale stream resolution

Do this on **Twitch** and **Kick** (repeat for each provider):

1. Open a live stream and let it play. **Pause manually.**
2. Rotate portrait ↔ landscape, then press Home and return to Flow.
   - Expected: stream stays **paused**; no automatic playback or restart.
3. Tap play. Rotate and background/return while playing.
   - Expected: playback continues normally, one audio track, previous quality/resolution intact.
4. Start opening live stream **A**, and while it is still resolving/loading choose live stream **B**.
   - Release A normally (back), then retry this once cancelling A (e.g. back twice / close Flow).
   - Expected: B plays; A never starts audio or reports a stale error later; retry and quality still work.

Record: provider (Twitch/Kick), device model, time, Pass/Fail per step, and any visible error.
If anything fails, press Enter in the capture terminal and share the timestamp + `logcat.txt`.

## 3. ULTRA-062 — discovery generation latency / responsiveness

Flow generates discovery queries without holding the learning/ranking lock; this check is about
perceived blocking, not a new UI feature.

1. Open Home and pull-to-refresh (or reopen Home after a feed refresh). Repeat 3 times.
2. While discovery/search results are loading, tap tabs, scroll, and open a video card.
   - Expected: the app stays responsive; no freeze, ANR, or feed stall while discovery runs.
3. In the terminal, run:

   ```bash
   adb logcat -d -s HomeViewModel:V FlowNeuroEngine:V | grep -E "Wave 1 fetch completed|Flow candidates|Flow mix" | tail -20
   ```

   Note the `Wave 1 fetch completed in <N>ms` values for each refresh (3 samples before/after the
   build you are comparing, if you have both installed).

Record: device, 3 elapsed-ms samples, perceived jank/freezes (none/minor/blocked), and whether Home
interaction remained usable while discovery was running.

## 4. What to send back

Send the three pass/fail lines plus the generated `/tmp/flow-device-checks-<time>/logcat.txt` (or
paste the `HomeViewModel` / `FlowNeuroEngine` lines). No account credentials are logged by this filter.
