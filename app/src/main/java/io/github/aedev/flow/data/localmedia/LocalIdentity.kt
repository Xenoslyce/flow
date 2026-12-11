package io.github.aedev.flow.data.localmedia

import io.github.aedev.flow.data.music.model.isTopicChannel
import io.github.aedev.flow.utils.foldForSearch
import java.util.concurrent.ConcurrentHashMap

/**
 * Where a local song's artist name came from, most trusted first. The order is the order a
 * spelling wins in when two rows name one artist differently.
 */
enum class LocalArtistSource {
    /** The file's album artist tag. */
    ALBUM_ARTIST,

    /** The credit list Flow's own download record wrote into the file. */
    CREDITS,

    /** The file's artist tag. */
    TAG,

    /** YouTube's auto-generated "Artist - Topic" channel, which names the artist; only its suffix is dropped. */
    ARTIST_CHANNEL,

    /** The uploading channel, standing in for an artist: never verified, never written into a file. */
    CHANNEL,
}

/**
 * The class a raw artist string belongs to, from its text and where it was read. A name that ends
 * in " - Topic" came from an auto-generated artist channel wherever it was found; anything else
 * keeps the class of its source. Nothing is stripped from a name of any other class.
 */
fun classifyLocalArtist(
    name: String,
    source: LocalArtistSource,
): LocalArtistSource =
    if (source != LocalArtistSource.ALBUM_ARTIST &&
        isTopicChannel(name.trim())
    ) {
        LocalArtistSource.ARTIST_CHANNEL
    } else {
        source
    }

/** The name as shown: the raw text, with the suffix dropped only from an auto-generated artist channel. */
fun localCreditName(name: String): String {
    val text = name.trim()
    return if (isTopicChannel(text)) text.dropLast(TOPIC_SUFFIX_LENGTH).trim().ifEmpty { text } else text
}

/**
 * The key two spellings of one name share: case, accents and punctuation ignored, "&" read as
 * "and", spaces collapsed. Word order is kept, so "Tyler, The Creator" and "Tyler the Creator"
 * meet while "Creator Tyler" does not. Display text never comes from a key.
 */
fun localNameKey(name: String): String {
    val folded = name.foldForSearch()
    val words =
        if (folded.all { it.code < 0x80 }) {
            asciiNameWords(folded)
        } else {
            folded
                .replace("&", " and ")
                .replace(NonWord, " ")
                .trim()
                .replace(Spaces, " ")
        }
    return words.ifEmpty { folded.trim() }
}

/**
 * The regex path above for ASCII text, without the regexes: letters and digits in runs, "&" as the
 * word "and", one space between words. In ASCII only letters and digits are \p{L} or \p{N}, on
 * Android's ICU and the JVM alike, so this gives the same key.
 */
private fun asciiNameWords(folded: String): String {
    val out = StringBuilder(folded.length + 4)
    var gap = false
    for (c in folded) {
        when {
            c in 'a'..'z' || c in '0'..'9' || c in 'A'..'Z' -> {
                if (gap && out.isNotEmpty()) out.append(' ')
                gap = false
                out.append(c)
            }

            c == '&' -> {
                if (out.isNotEmpty()) out.append(' ')
                out.append("and")
                gap = true
            }

            else -> {
                gap = true
            }
        }
    }
    return out.toString()
}

/** An artist's identity: its name's key, with an auto-generated channel's suffix dropped first. */
fun localArtistKey(name: String): String = localNameKey(localCreditName(name))

/** A folder path compared without case or a trailing separator. */
fun localFolderIdentity(path: String): String = path.trim().trimEnd('/', '\\').foldForSearch()

/**
 * One library's keys, each worked out once per distinct spelling: a library names a few hundred
 * artists, albums and folders across thousands of songs. Safe across threads, since a song's keys
 * may first be read on any of them; it gives exactly what the plain functions give.
 */
internal class LocalKeys {
    private val artists = ConcurrentHashMap<String, String>()
    private val names = ConcurrentHashMap<String, String>()
    private val folders = ConcurrentHashMap<String, String>()
    private val identities = ConcurrentHashMap<String, String>()
    private val albums = ConcurrentHashMap<String, String>()

    fun artist(name: String): String = artists.getOrPut(name) { localArtistKey(name) }

    fun name(name: String): String = names.getOrPut(name) { localNameKey(name) }

    fun folder(path: String): String = folders.getOrPut(path) { localFolderIdentity(path) }

    fun identity(value: String): String = identities.getOrPut(value) { localIdentityKey(value) }

    /** One shared copy of each album identity, so an album's songs hold one string and compare by reference. */
    fun album(key: String): String = albums.putIfAbsent(key, key) ?: key
}

/**
 * An album's identity, from its tags and its folder:
 * - an album artist and an album: the two names, so the same album in two folders is one album
 * - an album with no album artist: the album and its folder, so featured artists never split it
 *   and two albums sharing a title in different folders stay two
 * - no album: the folder alone, shown as Unknown album
 *
 * The folder only tells albums apart. It is never shown as an album or an artist.
 */
fun localAlbumIdentity(
    albumArtist: String,
    album: String,
    folderPath: String,
): String = localAlbumIdentity(albumArtist, album, folderPath, null)

/** [localAlbumIdentity], with each name's key taken from [keys] when given. */
internal fun localAlbumIdentity(
    albumArtist: String,
    album: String,
    folderPath: String,
    keys: LocalKeys?,
): String {
    val folder = keys?.folder(folderPath) ?: localFolderIdentity(folderPath)
    val key =
        when {
            album.isBlank() -> "folder\u0000$folder"

            albumArtist.isNotBlank() -> "artist\u0000${keys?.artist(
                albumArtist,
            ) ?: localArtistKey(albumArtist)}\u0000${keys?.name(album) ?: localNameKey(album)}"

            else -> "album\u0000${keys?.name(album) ?: localNameKey(album)}\u0000$folder"
        }
    return keys?.album(key) ?: key
}

/** One spelling of an artist seen in the library, with where it came from and on how many rows. */
data class LocalNameCandidate(
    val name: String,
    val source: LocalArtistSource,
    val rows: Int,
)

/** Why a spelling was chosen for every row of its artist. */
enum class LocalNameReason {
    /** The only spelling the library holds. */
    ONLY,

    /** The viewer accepted it on the name conflicts page. */
    PINNED,

    /** It came from a more trusted source than the others. */
    SOURCE,

    /** Same source: it keeps punctuation and capitals the others dropped. */
    SPELLING,

    /** Same source and spelling detail: more rows carry it. */
    ROWS,
}

/** The spelling every row of one artist shows, the spellings it was chosen from and why. */
data class LocalNameChoice(
    val key: String,
    val name: String,
    val source: LocalArtistSource,
    val reason: LocalNameReason,
    val candidates: List<LocalNameCandidate>,
) {
    /**
     * Rows spell the artist more than one way: listed on the artist names page. One spelling read
     * from two sources is not a conflict, since accepting it would change nothing.
     */
    val isConflict: Boolean get() = candidates.mapTo(HashSet()) { it.name }.size > 1
}

/**
 * The spelling shown for an artist: [pinned] when the viewer accepted one, else the most trusted
 * source, then the spelling that keeps more of what pipelines drop (commas, apostrophes, capitals),
 * then the spelling more rows carry, then the first alphabetically, so the choice never flickers.
 */
fun chooseLocalName(
    key: String,
    candidates: List<LocalNameCandidate>,
    pinned: String? = null,
): LocalNameChoice {
    val merged =
        candidates
            .groupBy { it.name to it.source }
            .map { (nameAndSource, same) -> LocalNameCandidate(nameAndSource.first, nameAndSource.second, same.sumOf { it.rows }) }
            .sortedWith(CandidateOrder)
    val best = merged.first()
    if (pinned != null) return LocalNameChoice(key, pinned, best.source, LocalNameReason.PINNED, merged)
    val reason =
        when {
            merged.size == 1 -> LocalNameReason.ONLY
            merged[1].source != best.source -> LocalNameReason.SOURCE
            spellingDetail(merged[1].name) != spellingDetail(best.name) -> LocalNameReason.SPELLING
            merged[1].rows != best.rows -> LocalNameReason.ROWS
            else -> LocalNameReason.SPELLING
        }
    return LocalNameChoice(key, best.name, best.source, reason, merged)
}

private val CandidateOrder: Comparator<LocalNameCandidate> =
    compareBy<LocalNameCandidate> { it.source.ordinal }
        .thenByDescending { spellingDetail(it.name) }
        .thenByDescending { it.rows }
        .thenBy { it.name }

/** Punctuation and capitals a pipeline loses but never adds: more of them is the fuller spelling. */
private fun spellingDetail(name: String): Int =
    name.count { !it.isLetterOrDigit() && !it.isWhitespace() } * 2 + name.count(Char::isUpperCase)

/**
 * The order local songs and names sort in: case, accents, a leading English article and leading
 * punctuation ignored, so "#RICHAXXHAITIAN" files under R and "The Weeknd" under W. A value that is
 * only punctuation keeps it, so it still sorts somewhere stable.
 */
fun localSortKey(value: String): String {
    val folded = value.foldForSearch().trim()
    // Each regex runs only when its first character could match: an ASCII letter or digit is \p{L}
    // or \p{N} on every platform, and the article has to start with "a" or "the".
    val withoutPunctuation = if (startsWithAsciiWord(folded)) folded else folded.replace(LeadingPunctuation, "").ifEmpty { folded }
    if (!withoutPunctuation.startsWith('a') && !withoutPunctuation.startsWith("the")) return withoutPunctuation
    return withoutPunctuation.replace(LeadingArticle, "").trim().ifEmpty { withoutPunctuation }
}

private fun startsWithAsciiWord(text: String): Boolean =
    text.firstOrNull()?.let { it in 'a'..'z' || it in '0'..'9' || it in 'A'..'Z' } == true

/**
 * A title read from a file name without its audio extension. Only a known audio extension is
 * removed, so "Mr. Brightside" keeps its dot; a title from a tag is never passed here.
 */
fun withoutAudioExtension(fileName: String): String {
    val text = fileName.trim()
    val extension = text.substringAfterLast('.', "").lowercase()
    return if (extension in AudioExtensions) text.dropLast(extension.length + 1).trim() else text
}

/**
 * Whether [value] is a machine identifier the library must never show as a title: a YouTube video
 * id, `stream-<digits>` or `copy_<hex>`. An eleven-letter word is not an id: a real id carries a
 * digit or two capitals inside it, and "Butterflies", "Masterpiece" or "Hello-World" carry neither.
 */
fun isRawLocalIdentifier(value: String): Boolean {
    val text = value.trim()
    // Each regex runs only when the text holds what it can't match without: the hyphen and a digit,
    // the underscore, or exactly eleven characters. No character case-folds to a hyphen or an
    // underscore, so the gates hold on Android's case-folding ICU as on the JVM.
    if ('-' in text && text.any(Char::isDigit) && text.matches(StreamId)) return true
    if ('_' in text && text.matches(CopyId)) return true
    if (text.length != VIDEO_ID_LENGTH || !text.matches(VideoIdShape)) return false
    if (text.any(Char::isDigit)) return true
    val innerCapitals = text.drop(1).count(Char::isUpperCase)
    return innerCapitals >= 2 && text.count(Char::isLowerCase) >= 2
}

private const val TOPIC_SUFFIX_LENGTH = 8 // " - Topic"
private const val VIDEO_ID_LENGTH = 11
private val NonWord = Regex("""[^\p{L}\p{N}]+""")
private val Spaces = Regex("""\s+""")
private val LeadingPunctuation = Regex("""^[^\p{L}\p{N}]+""")
private val LeadingArticle = Regex("""^(the|a|an)\s+""")
private val VideoIdShape = Regex("""[A-Za-z0-9_-]{11}""")
private val StreamId = Regex("""stream-\d+""", RegexOption.IGNORE_CASE)
private val CopyId = Regex("""copy_[0-9a-fA-F][0-9a-fA-F-]*""", RegexOption.IGNORE_CASE)
private val AudioExtensions =
    setOf(
        "mp3",
        "m4a",
        "mp4",
        "aac",
        "flac",
        "ogg",
        "oga",
        "opus",
        "wav",
        "wave",
        "webm",
        "weba",
        "aif",
        "aiff",
        "wma",
        "alac",
        "ape",
        "mka",
    )

/** The artists a file credits, in order, and the class of where they were read. */
data class LocalCredits(
    val names: List<String>,
    val source: LocalArtistSource?,
)

/**
 * A file's credits, from the most structured place that has them:
 * - the credit list Flow's download record wrote, exactly as listed
 * - the artist tag's own values when the container keeps several (ID3v2.4, repeated Vorbis ARTIST),
 *   where the platform's reader runs them together into one string
 * - the uploading channel, when Flow's record named no artist and the tag is only that channel
 * - the single artist tag, never split: "Tyler, The Creator" and "Simon and Garfunkel" are one name
 */
fun localCredits(
    recordArtists: List<String>,
    recordChannel: String?,
    tagValues: List<String>,
    tagArtist: String?,
): LocalCredits {
    val record = recordArtists.cleanNames()
    if (record.isNotEmpty()) return LocalCredits(record, LocalArtistSource.CREDITS)
    val values = tagValues.cleanNames()
    val single = tagArtist?.trim()?.takeIf(String::isNotEmpty)
    val channel = recordChannel?.trim()?.takeIf(String::isNotEmpty)
    if (channel != null) {
        val channelSpellings = setOf(localArtistKey(channel))
        val tagIsChannel = (values + listOfNotNull(single)).all { localArtistKey(it) in channelSpellings }
        if (tagIsChannel) return LocalCredits(listOf(channel), classifyLocalArtist(channel, LocalArtistSource.CHANNEL))
    }
    if (values.size > 1) return LocalCredits(values, LocalArtistSource.TAG)
    val name = single ?: values.firstOrNull() ?: return LocalCredits(emptyList(), null)
    return LocalCredits(listOf(name), LocalArtistSource.TAG)
}

private fun List<String>.cleanNames(): List<String> =
    map(String::trim)
        .filter(String::isNotEmpty)
        .distinctBy(::localArtistKey)
