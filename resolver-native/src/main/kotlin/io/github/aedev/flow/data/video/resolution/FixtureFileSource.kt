package io.github.aedev.flow.data.video.resolution

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

class FixtureFileSource(
    private val root: Path,
) : FixtureSource {
    override fun readText(relativePath: String): String {
        require(!relativePath.startsWith("/") && !relativePath.split('/').contains("..")) { "unsafe fixture path" }
        return Files.readString(root.resolve(relativePath), StandardCharsets.UTF_8)
    }
}
