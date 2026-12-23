package io.github.aedev.flow.data.live

/** A live platform Flow can open a channel link from. [key] is how a route names it. */
enum class LivePlatform(
    val key: String,
) {
    TWITCH("twitch"),
    KICK("kick"),
    ;

    companion object {
        fun of(key: String?): LivePlatform? = entries.firstOrNull { it.key == key }
    }
}

/** One channel on one platform. [login] is the lowercase name its address and its chat use. */
data class LiveChannel(
    val platform: LivePlatform,
    val login: String,
)

/**
 * Turns a shared or pasted Twitch or Kick channel link into the channel it names. Anything else,
 * including a clip, a past broadcast or a site page such as the directory, is null, so the caller
 * goes on treating the text as it did before. Shared text often wraps the link in a sentence
 * ("Watch xqc live on Twitch! https://..."), so the first link in the text is the one read.
 */
object LiveLinks {
    private val QUERY = Regex("""^\?[^\s#]*""")
    private val CLIP_QUERY = Regex("""[?&](clip|video)=""", RegexOption.IGNORE_CASE)

    private val LINK =
        Regex(
            // The look-behind keeps "clips.twitch.tv" and "notkick.com" from matching their tail.
            """(?<![\w.-])(?:https?://)?(?:www\.|m\.)?(twitch\.tv|kick\.com)/([^\s?#]*)""",
            RegexOption.IGNORE_CASE,
        )

    // Twitch logins are 1-25 letters, digits and underscores (old accounts can be shorter than 4).
    private val TWITCH_LOGIN = Regex("[a-z0-9_]{1,25}")

    // Kick slugs add hyphens, which stand in for spaces and underscores in display names.
    private val KICK_SLUG = Regex("[a-z0-9_][a-z0-9_-]{0,24}")

    /** Site pages that sit where a channel name would and are not channels. */
    private val TWITCH_PAGES =
        setOf(
            "directory",
            "videos",
            "settings",
            "downloads",
            "p",
            "search",
            "subscriptions",
            "inventory",
            "drops",
            "wallet",
            "turbo",
            "jobs",
            "login",
            "signup",
            "friends",
            "messages",
            "payments",
            "prime",
            "store",
            "team",
            "popout",
            "moderator",
            "broadcast",
            "following",
            "bits",
        )
    private val KICK_PAGES =
        setOf(
            "categories",
            "category",
            "browse",
            "following",
            "search",
            "video",
            "videos",
            "clips",
            "signup",
            "login",
            "dashboard",
            "settings",
            "subscriptions",
            "about",
            "contact",
            "popout",
            "privacy-policy",
            "terms-of-service",
            "community-guidelines",
            "dmca-policy",
            "kick-creator-program",
        )

    fun parse(text: String): LiveChannel? {
        val trimmed = text.trim()
        val match = LINK.find(trimmed) ?: return null
        // Fork: kick.com/name?clip=... is a clip shared from the channel page, not the live stream.
        if (CLIP_QUERY.containsMatchIn(QUERY.find(trimmed.substring(match.range.last + 1))?.value.orEmpty())) return null
        val platform = if (match.groupValues[1].equals("twitch.tv", ignoreCase = true)) LivePlatform.TWITCH else LivePlatform.KICK
        val segments = match.groupValues[2].split('/').filter { it.isNotEmpty() }
        // A channel page is one segment. "/name/videos" or "/name/clip/..." is not a live stream.
        if (segments.size != 1) return null
        val name = segments.single().lowercase()
        return when (platform) {
            LivePlatform.TWITCH -> name.takeIf { TWITCH_LOGIN.matches(it) && it !in TWITCH_PAGES }
            LivePlatform.KICK -> name.takeIf { KICK_SLUG.matches(it) && it !in KICK_PAGES }
        }?.let { LiveChannel(platform, it) }
    }

    /** The in-app route that plays [channel]: `live/twitch/xqc`. */
    fun route(channel: LiveChannel): String = "live/${channel.platform.key}/${channel.login}"

    /** The channel's own page, for "open on the site" and for sharing. */
    fun webUrl(channel: LiveChannel): String =
        when (channel.platform) {
            LivePlatform.TWITCH -> "https://www.twitch.tv/${channel.login}"
            LivePlatform.KICK -> "https://kick.com/${channel.login}"
        }
}
