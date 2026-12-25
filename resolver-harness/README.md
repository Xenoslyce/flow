# resolver-harness (test-only Android Flow harness)

Application id `dev.flowtest.resolver.native`, zero permissions and one non-exported activity in
the merged app manifest (Media3's manifest permissions are stripped with manifest-merger
`tools:node="remove"`). Depends on `:resolver-native` and bundles the synthetic
`resolver-fixtures` as assets. The separate instrumentation test APK carries only the
`REORDER_TASKS` permission and AndroidX Test bootstrap activities inherited from
`androidx.test:core` for `ActivityScenario`; these are test-only and absent from the app APK.

Instrumentation suites (not executed in the offline campaign; engine/device results unverified):
- `ParserSuiteTest#parserFixtures` — parser-only, no Activity/player/WebView/audio/service.
- `PairedNonUiSuiteTest#pairedFixtures` — forward/reverse stability, non-UI.
- `SilentVideoSuiteTest#firstFrameAndAdvance` / `#timeoutAndRelease` — isolated lab Media3 player,
  owned video-only fixture, audio track type disabled/no audio focus, surface first frame and
  bounded position advancement, release/timeout fail-closed.

Android `namespace` is `dev.flowtest.resolver.harness` because `native` is a reserved Java
keyword; application id remains the requested lab id `dev.flowtest.resolver.native`.
