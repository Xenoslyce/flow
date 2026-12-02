package io.github.aedev.flow.data.localmedia

/**
 * The order a folder of songs plays in: by file name, with numbers compared as numbers, so
 * "2 Song.flac" comes before "10 Song.flac" as a file manager lists them.
 */
object LocalTrackOrder {
    val byFileName: Comparator<LocalMediaItem> =
        Comparator { a, b -> compareNatural(a.fileName.ifEmpty { a.title }, b.fileName.ifEmpty { b.title }) }

    /**
     * Poweramp's folder order: folder by folder, tagged tracks first by disc and track number, then
     * the rest by file name. Within one folder it is simply the album's order.
     */
    val byTrack: Comparator<LocalMediaItem> =
        Comparator<LocalMediaItem> { a, b -> compareNatural(a.path, b.path) }
            .thenBy { it.track <= 0 }
            .thenBy { it.track }
            .then(byFileName)

    /** Compares [a] and [b] ignoring case, reading each run of digits as one number. */
    fun compareNatural(
        a: String,
        b: String,
    ): Int {
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            val ca = a[i]
            val cb = b[j]
            if (ca.isDigit() && cb.isDigit()) {
                val endA = digitsEnd(a, i)
                val endB = digitsEnd(b, j)
                val byNumber = compareDigits(a.substring(i, endA), b.substring(j, endB))
                if (byNumber != 0) return byNumber
                i = endA
                j = endB
            } else {
                val byChar = ca.lowercaseChar().compareTo(cb.lowercaseChar())
                if (byChar != 0) return byChar
                i++
                j++
            }
        }
        val byLength = (a.length - i).compareTo(b.length - j)
        return if (byLength != 0) byLength else a.compareTo(b)
    }

    private fun digitsEnd(
        text: String,
        start: Int,
    ): Int {
        var end = start
        while (end < text.length && text[end].isDigit()) end++
        return end
    }

    /** Runs of digits by value, however long; "07" and "7" tie here and are settled by the full text. */
    private fun compareDigits(
        a: String,
        b: String,
    ): Int {
        val trimmedA = a.trimStart('0')
        val trimmedB = b.trimStart('0')
        if (trimmedA.length != trimmedB.length) return trimmedA.length.compareTo(trimmedB.length)
        return trimmedA.compareTo(trimmedB)
    }
}
