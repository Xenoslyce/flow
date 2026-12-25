package io.github.aedev.flow.data.video.resolution

data class OwnedAsset(
    val relativeFile: String,
    val mime: String,
    val capabilities: Set<Capability>,
    val durationMs: Long,
)

class OwnedMediaRegistry(
    private val assets: Map<String, OwnedAsset>,
) {
    fun asset(uri: String): OwnedAsset? = assets[uri]

    fun approved(uri: String): Boolean = assets.containsKey(uri)

    fun uris(): Set<String> = assets.keys

    companion object {
        @JvmStatic
        fun ownedFixtures(): OwnedMediaRegistry =
            OwnedMediaRegistry(
                mapOf(
                    "https://fixture.invalid/media/master.m3u8" to
                        OwnedAsset(
                            "media/master.m3u8",
                            "application/x-mpegURL",
                            setOf(Capability.PLAY, Capability.SEEK),
                            3_000,
                        ),
                    "https://fixture.invalid/media/manifest.mpd" to
                        OwnedAsset(
                            "media/manifest.mpd",
                            "application/dash+xml",
                            setOf(Capability.PLAY, Capability.SEEK),
                            3_000,
                        ),
                    "https://fixture.invalid/media/clip.mp4" to
                        OwnedAsset(
                            "media/clip.mp4",
                            "video/mp4",
                            setOf(Capability.PLAY, Capability.SEEK),
                            3_000,
                        ),
                ),
            )
    }
}
