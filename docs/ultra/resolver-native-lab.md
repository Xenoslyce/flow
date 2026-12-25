# Resolver native lab notes (isolated opt-in experimental modules)

Status: development-phase shared resolver library and fixture harness; **isolated, opt-in
experimental modules only, not wired into the live player and not merged/published.** Engine
results are unverified until independent review and real device execution.

## Base and scope

- Donor base: `be53be43d6dab8cb80d412c1f95ec94c31e1371b` (`relay/resolver-native-lab`);
  ported onto the Flow Ultra integration base `623802b229618aa297642c208bf0c32e8bc901d3`.
- New modules: `:resolver-native` (pure Kotlin/JVM shared resolver library),
  `:resolver-cli` (JVM CLI over the exact library), `:resolver-harness` (test-only Android app
  `dev.flowtest.resolver.native`, no permissions) and `resolver-fixtures/` (owned synthetic
  fixtures copied from the lab R01 set).
- No edits to `app/` or live player/Media3 ownership; no production dependency on the resolver
  yet. No new third-party dependency family: existing Kotlin 2.4.10, coroutines/serialization
  1.11.0, Media3 1.11.0 and AndroidX test artifacts from the project versions.
- Fixture HTML uses a bounded scanner for approved fixture markup only; no generic static HTML
  parser dependency was added. Production HTML/provider parsing remains a separate reviewed
  decision.

## Contracts (package `io.github.aedev.flow.data.video.resolution`)

`Ticket`, `MediaResolution`, `ResolutionResult` (`Ready`/`Choose`/`Interaction`/`Stop`),
`Capability`, `Evidence`, `Reason`, `RequestBudget`, `SourceOption`, `ProviderAction`,
`ProviderAdapter`, `ProviderProposal`, `OwnedMediaRegistry`, `GrantStore` and
`ResolutionOwner`. `ResolutionOwner` is the single synchronized admission boundary: ticket
identity, exact episode/edition/audio/subtitle, authorization, unsupported DRM, exclusive UTC
event end, monotonic grant expiry, owned media/mime/capabilities and one acceptance receipt.
Handles are opaque memory-only, bound to profile/request/playback/provider, revocable by provider
or request and redacted in `toString()`.

`FixtureRuntime`/`FixtureStudy`/`FixtureSource` execute the bundled synthetic cases and compare
to independent truth; CLI and Android instrumentation call the same shared implementation.
Provider adapters are fixture-scoped; live provider fetchers/auth remain owner-reviewed work.

## Opt-in isolation

The lab stays out of ordinary Gradle projects, builds and formatting unless
`-PflowResolverLab=true` is passed. The property defaults to off: without it,
`settings.gradle.kts` includes only `:app` and `:benchmark`, and root Spotless covers only
`app/` and `benchmark/` Kotlin sources. With it, all three lab modules are included and the
resolver-native and resolver-cli Kotlin sources join Spotless.

## Build / verification

Prepend `-PflowResolverLab=true` to every lab command:

- `./gradlew -PflowResolverLab=true :resolver-native:test` — core barrier/fixture tests.
- `./gradlew -PflowResolverLab=true :resolver-cli:test` and
  `./gradlew -PflowResolverLab=true :resolver-cli:installDist` — 60/60 synthetic truth,
  forward/reverse order.
- `./gradlew -PflowResolverLab=true :resolver-harness:assembleDebug` and
  `./gradlew -PflowResolverLab=true :resolver-harness:assembleDebugAndroidTest` — test-only APK
  builds; no emulator/device execution in this phase. Offline lab builds pin Media3/Guava/test
  transitives to versions already present in the local Gradle cache via
  `resolutionStrategy.force`; these overrides only affect the test-only harness module. App APK
  merged manifest declares zero permissions and one non-exported activity; the test APK's
  `REORDER_TASKS` and AndroidX Test bootstrap activities come from `androidx.test:core`.
- `./gradlew -PflowResolverLab=true spotlessCheck` — formatting and lint including the lab Kotlin
  sources; without the property the normal app/benchmark checks run unchanged.
- Reference app is maintained separately under the private lab workspace (third-party material is
  not committed here).

## Video integration notes

1. Review and adopt `:resolver-native` as a separate reversible change before touching the player
   owner (`EnhancedPlayerManager.setStreams` / MediaLoader) or adding provider adapters.
2. Resolve grants before Media3 `prepare`; never wait in `ResolvingDataSource` for interactive
   login. Keep provider fetchers bounded, allowlisted, with metadata/redirect/timeout budgets and
   no generic JS VM or browser-session capture.
3. Recheck request/profile/generation/permission/edition immediately before commit; preserve one
   receipt and opaque handles; schedule end is UTC-exclusive while grant expiry is monotonic.
4. Persist only stable identity/preference/edition evidence; never URLs, headers, cookies/tokens,
   expiring grants or raw page data in history/logs/backups/analytics.
5. Capture/evaluator is test-only; no collector in production. Device/emulator runs require
   independent review + operator approval.
