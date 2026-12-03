package io.github.aedev.flow.data.audio.eq

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/** Fork: the kinds of output an equalizer preset can follow. */
@Serializable
enum class OutputKind {
    SPEAKER,
    WIRED,
    BLUETOOTH,
    USB,
    LINE,
    HDMI,
}

/**
 * An output as it is known each time it connects: the phone speaker and a wired jack are one each,
 * while every Bluetooth or USB device is its own, by name.
 */
data class OutputDevice(
    val key: String,
    val kind: OutputKind,
    val name: String,
) {
    companion object {
        /** Null for a kind that has no name of its own and none to tell it apart, such as a Bluetooth device with no name. */
        fun of(
            kind: OutputKind,
            productName: String?,
        ): OutputDevice? {
            val name = productName?.trim().orEmpty()
            val key = kind.name.lowercase()
            return when (kind) {
                OutputKind.BLUETOOTH, OutputKind.USB -> if (name.isEmpty()) null else OutputDevice("$key:$name", kind, name)
                else -> OutputDevice(key, kind, name)
            }
        }
    }
}

/** What to do when [name] starts playing: play preset [presetId], or turn the equalizer off when it is null. */
@Serializable
data class OutputEqAssignment(
    val name: String,
    val kind: OutputKind,
    val presetId: String?,
)

object OutputEqAssignmentsJson {
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = MapSerializer(String.serializer(), OutputEqAssignment.serializer())

    fun encode(assignments: Map<String, OutputEqAssignment>): String = json.encodeToString(serializer, assignments)

    /** Empty when nothing is stored or it cannot be read. */
    fun decode(raw: String?): Map<String, OutputEqAssignment> =
        raw?.let { runCatching { json.decodeFromString(serializer, it) }.getOrNull() }.orEmpty()
}

/**
 * The state once [assignment]'s output starts playing. Nothing changes without an assignment, or when
 * its preset is gone. A preset already playing on the same mode keeps its unsaved edits.
 */
fun EqState.forOutput(assignment: OutputEqAssignment?): EqState {
    if (assignment == null) return this
    val id = assignment.presetId ?: return copy(enabled = false)
    val presetMode =
        when {
            BuiltInEqPresets.isBuiltIn(id) -> EqMode.PARAMETRIC
            else -> userPreset(id)?.mode ?: return this
        }
    if (enabled && mode == presetMode && active.presetId == id) return this
    return copy(enabled = true, mode = presetMode).selectPreset(id)
}
