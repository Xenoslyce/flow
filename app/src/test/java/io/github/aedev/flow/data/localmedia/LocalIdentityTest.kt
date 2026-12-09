package io.github.aedev.flow.data.localmedia

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class LocalIdentityTest {
    @Test
    fun `an album artist and album make one album across folders`() {
        val first = localAlbumIdentity("Mach Hommy", "#RICHAXXHAITIAN", "Music/Mach Hommy/")
        val second = localAlbumIdentity("mach hommy", "#richaxxhaitian", "Downloads/")

        assertThat(first).isEqualTo(second)
    }

    @Test
    fun `an album with no album artist is the album in its folder`() {
        val here = localAlbumIdentity("", "Greatest Hits", "Music/A/")
        val sameFolder = localAlbumIdentity("", "greatest hits", "music/a")
        val otherFolder = localAlbumIdentity("", "Greatest Hits", "Music/B/")

        assertThat(here).isEqualTo(sameFolder)
        assertThat(here).isNotEqualTo(otherFolder)
    }

    @Test
    fun `no album groups by folder alone and never by artist`() {
        val one = localAlbumIdentity("", "", "Music/Loose/")
        val withArtist = localAlbumIdentity("Someone", "", "Music/Loose")
        val elsewhere = localAlbumIdentity("", "", "Music/Other/")

        assertThat(one).isEqualTo(withArtist)
        assertThat(one).isNotEqualTo(elsewhere)
    }

    @Test
    fun `album identities of the three kinds never collide`() {
        val keys =
            setOf(
                localAlbumIdentity("A", "B", "C"),
                localAlbumIdentity("", "B", "C"),
                localAlbumIdentity("", "", "C"),
            )

        assertThat(keys).hasSize(3)
    }

    @Test
    fun `two spellings of one artist share a key`() {
        assertThat(localArtistKey("Tyler, The Creator")).isEqualTo(localArtistKey("Tyler the Creator"))
        assertThat(localArtistKey("Beyoncé")).isEqualTo(localArtistKey("BEYONCE"))
    }

    @Test
    fun `a comma name keeps its word order`() {
        assertThat(localNameKey("Tyler, The Creator")).isEqualTo("tyler the creator")
        assertThat(localNameKey("Tyler, The Creator")).isNotEqualTo(localNameKey("The Creator Tyler"))
    }

    @Test
    fun `an ampersand reads as and`() {
        assertThat(localArtistKey("Simon & Garfunkel")).isEqualTo(localArtistKey("Simon and Garfunkel"))
    }

    @Test
    fun `a name of only punctuation keeps a key`() {
        assertThat(localNameKey("!!!")).isEqualTo("!!!")
    }

    @Test
    fun `a topic channel is classified by its suffix and shown without it`() {
        assertThat(classifyLocalArtist("Mach Hommy - Topic", LocalArtistSource.TAG)).isEqualTo(LocalArtistSource.ARTIST_CHANNEL)
        assertThat(classifyLocalArtist("Mach Hommy - Topic", LocalArtistSource.CHANNEL)).isEqualTo(LocalArtistSource.ARTIST_CHANNEL)
        assertThat(localCreditName("Mach Hommy - Topic")).isEqualTo("Mach Hommy")
        assertThat(localArtistKey("Mach Hommy - Topic")).isEqualTo(localArtistKey("Mach Hommy"))
    }

    @Test
    fun `a fan channel stays an unverified channel and keeps its whole name`() {
        assertThat(classifyLocalArtist("Lyrics Vault", LocalArtistSource.CHANNEL)).isEqualTo(LocalArtistSource.CHANNEL)
        assertThat(localCreditName("Lyrics Vault")).isEqualTo("Lyrics Vault")
    }

    @Test
    fun `an album artist tag is never reclassified`() {
        assertThat(classifyLocalArtist("Someone - Topic", LocalArtistSource.ALBUM_ARTIST)).isEqualTo(LocalArtistSource.ALBUM_ARTIST)
    }

    @Test
    fun `Flow record credits win and keep their order`() {
        val credits = localCredits(listOf("Mach Hommy", "Westside Gunn"), "Some Channel", listOf("Other"), "Other")

        assertThat(credits.names).containsExactly("Mach Hommy", "Westside Gunn").inOrder()
        assertThat(credits.source).isEqualTo(LocalArtistSource.CREDITS)
    }

    @Test
    fun `a multi valued artist tag becomes a credit list`() {
        val credits = localCredits(emptyList(), null, listOf("Mach Hommy", "Tha God Fahim"), "Mach Hommy, Tha God Fahim")

        assertThat(credits.names).containsExactly("Mach Hommy", "Tha God Fahim").inOrder()
        assertThat(credits.source).isEqualTo(LocalArtistSource.TAG)
    }

    @Test
    fun `a single artist tag is never split`() {
        val comma = localCredits(emptyList(), null, emptyList(), "Tyler, The Creator")
        val andName = localCredits(emptyList(), null, emptyList(), "Simon and Garfunkel")

        assertThat(comma.names).containsExactly("Tyler, The Creator")
        assertThat(andName.names).containsExactly("Simon and Garfunkel")
    }

    @Test
    fun `the channel stands in only when the tag is that channel`() {
        val topic = localCredits(emptyList(), "Mach Hommy - Topic", emptyList(), "Mach Hommy - Topic")
        val fan = localCredits(emptyList(), "Lyrics Vault", emptyList(), "Lyrics Vault")
        val named = localCredits(emptyList(), "Lyrics Vault", emptyList(), "Mach Hommy")

        assertThat(topic.source).isEqualTo(LocalArtistSource.ARTIST_CHANNEL)
        assertThat(fan.source).isEqualTo(LocalArtistSource.CHANNEL)
        assertThat(named.names).containsExactly("Mach Hommy")
        assertThat(named.source).isEqualTo(LocalArtistSource.TAG)
    }

    @Test
    fun `nothing credited gives no credits`() {
        val credits = localCredits(emptyList(), null, listOf(" "), "")

        assertThat(credits.names).isEmpty()
        assertThat(credits.source).isNull()
    }

    @Test
    fun `the spelling that keeps punctuation wins within one source`() {
        val choice =
            chooseLocalName(
                key = "tyler the creator",
                candidates =
                    listOf(
                        LocalNameCandidate("Tyler the Creator", LocalArtistSource.TAG, rows = 5),
                        LocalNameCandidate("Tyler, The Creator", LocalArtistSource.TAG, rows = 3),
                    ),
            )

        assertThat(choice.name).isEqualTo("Tyler, The Creator")
        assertThat(choice.reason).isEqualTo(LocalNameReason.SPELLING)
        assertThat(choice.isConflict).isTrue()
    }

    @Test
    fun `a more trusted source wins over a fuller spelling`() {
        val choice =
            chooseLocalName(
                key = "tyler the creator",
                candidates =
                    listOf(
                        LocalNameCandidate("Tyler, The Creator", LocalArtistSource.TAG, rows = 9),
                        LocalNameCandidate("Tyler The Creator", LocalArtistSource.ALBUM_ARTIST, rows = 1),
                    ),
            )

        assertThat(choice.name).isEqualTo("Tyler The Creator")
        assertThat(choice.reason).isEqualTo(LocalNameReason.SOURCE)
    }

    @Test
    fun `more rows break a tie in spelling detail`() {
        val choice =
            chooseLocalName(
                key = "abc",
                candidates =
                    listOf(
                        LocalNameCandidate("AbC", LocalArtistSource.TAG, rows = 1),
                        LocalNameCandidate("ABc", LocalArtistSource.TAG, rows = 4),
                    ),
            )

        assertThat(choice.name).isEqualTo("ABc")
        assertThat(choice.reason).isEqualTo(LocalNameReason.ROWS)
    }

    @Test
    fun `a pinned spelling wins and one spelling from two sources is no conflict`() {
        val candidates =
            listOf(
                LocalNameCandidate("Mach Hommy", LocalArtistSource.TAG, rows = 2),
                LocalNameCandidate("Mach Hommy", LocalArtistSource.ARTIST_CHANNEL, rows = 1),
            )

        val pinned = chooseLocalName("mach hommy", candidates, pinned = "MACH HOMMY")
        val plain = chooseLocalName("mach hommy", candidates)

        assertThat(pinned.name).isEqualTo("MACH HOMMY")
        assertThat(pinned.reason).isEqualTo(LocalNameReason.PINNED)
        assertThat(plain.isConflict).isFalse()
    }

    @Test
    fun `rows of one spelling and source are merged`() {
        val choice =
            chooseLocalName(
                key = "a",
                candidates = List(3) { LocalNameCandidate("A", LocalArtistSource.TAG, rows = 1) },
            )

        assertThat(choice.candidates).containsExactly(LocalNameCandidate("A", LocalArtistSource.TAG, rows = 3))
        assertThat(choice.reason).isEqualTo(LocalNameReason.ONLY)
    }

    @Test
    fun `sorting ignores leading punctuation articles case and accents`() {
        assertThat(localSortKey("#RICHAXXHAITIAN")).isEqualTo("richaxxhaitian")
        assertThat(localSortKey("The Weeknd")).isEqualTo("weeknd")
        assertThat(localSortKey("A Tribe Called Quest")).isEqualTo("tribe called quest")
        assertThat(localSortKey("Ábaco")).isEqualTo("abaco")
        assertThat(localSortKey("...And Justice for All")).isEqualTo("and justice for all")
        assertThat(localSortKey("!!!")).isEqualTo("!!!")
    }

    @Test
    fun `non latin names keep their letters and lose only leading punctuation`() {
        assertThat(localSortKey("Сплин")).isEqualTo("сплин")
        assertThat(localSortKey("「東京事変」")).isEqualTo("東京事変」")
        assertThat(localSortKey("#Ελληνικά")).isEqualTo("ελληνικα")
    }

    @Test
    fun `only a known audio extension is stripped`() {
        assertThat(withoutAudioExtension("Mr. Brightside")).isEqualTo("Mr. Brightside")
        assertThat(withoutAudioExtension("Mr. Brightside.flac")).isEqualTo("Mr. Brightside")
        assertThat(withoutAudioExtension("Song.MP3")).isEqualTo("Song")
        assertThat(withoutAudioExtension("Vol. 2")).isEqualTo("Vol. 2")
        assertThat(withoutAudioExtension("notes.txt")).isEqualTo("notes.txt")
    }

    @Test
    fun `machine ids are recognised and eleven letter words are not`() {
        assertThat(isRawLocalIdentifier("dQw4w9WgXcQ")).isTrue()
        assertThat(isRawLocalIdentifier("abcDEFghiJK")).isTrue()
        assertThat(isRawLocalIdentifier("stream-12345")).isTrue()
        assertThat(isRawLocalIdentifier("copy_deadbeef")).isTrue()
        assertThat(isRawLocalIdentifier("Butterflies")).isFalse()
        assertThat(isRawLocalIdentifier("Masterpiece")).isFalse()
        assertThat(isRawLocalIdentifier("Hello-World")).isFalse()
        assertThat(isRawLocalIdentifier("Normal Song")).isFalse()
    }
}
