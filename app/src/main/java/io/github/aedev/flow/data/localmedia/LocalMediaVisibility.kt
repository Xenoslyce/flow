package io.github.aedev.flow.data.localmedia

private const val MILLIS_PER_SECOND = 1_000L

// Folders chat apps, recorders and the system keep audio in. WhatsApp and Telegram voice notes are
// often tagged IS_MUSIC, so the MediaStore flags alone let them into a music library.
private val APP_AUDIO_PATH_FRAGMENTS =
    listOf(
        "whatsapp",
        "telegram",
        "signal/",
        "viber",
        "threema",
        "voice note",
        "voicenote",
        "voice recorder",
        "voicerecorder",
        "voicemail",
        "recordings/",
        "recording/",
        "sound recorder",
        "soundrecorder",
        "call recording",
        "callrecord",
        "call_rec",
        "notifications/",
        "ringtones/",
        "alarms/",
    )

/** Why a file is left out of the library, or null when it is shown. */
enum class HiddenReason { FOLDER, APP_AUDIO, TOO_SHORT }

fun LocalMediaItem.hiddenReason(settings: LocalMediaSettings): HiddenReason? {
    if (folderId.isNotEmpty() && folderId in settings.hiddenFolderIds) return HiddenReason.FOLDER
    if (isVideo) return null
    if (settings.hideAppAudio) {
        val folder = path.lowercase()
        // Fork: a fragment ending in "/" is a whole folder name, so "XL Recordings/" or "Smoke Signal/" stays in.
        val segments = folder.split('/')
        val appAudio =
            APP_AUDIO_PATH_FRAGMENTS.any { fragment ->
                if (fragment.endsWith('/')) fragment.dropLast(1) in segments else folder.contains(fragment)
            }
        if (appAudio) return HiddenReason.APP_AUDIO
    }
    val minMs = settings.minAudioSeconds * MILLIS_PER_SECOND
    // Fork (Bandit's call, Dec 23): a short track tagged into an album (an interlude, a skit) is a song, not a clip.
    val albumTrack = album.isNotBlank() && trackNumber > 0
    if (minMs > 0 && durationMs in 1 until minMs && !albumTrack) return HiddenReason.TOO_SHORT
    return null
}
