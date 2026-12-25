# resolver-native (shared lab resolver library)

Pure Kotlin/JVM shared resolver contracts and fixture adapters for the resolver lab. Package:
`io.github.aedev.flow.data.video.resolution`. No Android imports, no network, no secrets; handles
are opaque and redacted. Used by `:resolver-cli` and `:resolver-harness` tests.

Run JVM tests: `./gradlew :resolver-native:test --offline --max-workers=1`.
