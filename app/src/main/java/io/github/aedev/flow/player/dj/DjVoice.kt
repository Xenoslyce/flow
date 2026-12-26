package io.github.aedev.flow.player.dj

/**
 * Fork (Milestone 2): who the Flow DJ sounds like. [PHONE] is the phone's own text-to-speech voice; the others are
 * Phonon voices, made on the phone. Stored as [word], so an entry can be renamed freely.
 */
enum class DjVoice(
    val word: String,
    /** Its file in the Phonon folder, and the name the engine knows it by; null for the phone's voice. */
    val speaker: String?,
) {
    PHONE("phone", null),
    MICAH("micah", "Micah"),
    TREVOR("trevor", "Trevor"),
    ;

    val phonon: Boolean get() = speaker != null
    val file: String get() = "$word.safetensors"

    companion object {
        fun fromWord(word: String?): DjVoice = entries.firstOrNull { it.word == word } ?: PHONE
    }
}
