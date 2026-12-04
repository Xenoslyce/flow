package io.github.aedev.flow.data.podcasts

/** A podcast feed episode's audio file, played from its own address rather than looked up on YouTube. */
object PodcastAudio {
    private val YOUTUBE_HOST = Regex("""^https?://(?:[\w-]+\.)*(?:youtube\.com|youtu\.be)(?:[/:?#]|$)""", RegexOption.IGNORE_CASE)

    fun isFeedAudio(url: String): Boolean {
        val trimmed = url.trim()
        val isWeb = trimmed.startsWith("https://", ignoreCase = true) || trimmed.startsWith("http://", ignoreCase = true)
        return isWeb && !YOUTUBE_HOST.containsMatchIn(trimmed)
    }
}
