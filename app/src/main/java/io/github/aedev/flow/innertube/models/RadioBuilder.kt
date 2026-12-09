package io.github.aedev.flow.innertube.models

/** YouTube Music's radio builder page, with every label exactly as the server sent it. */
data class RadioBuilder(
    val title: String,
    val tuneLabel: String?,
    val tuningTitle: String?,
    val doneLabel: String?,
    val seeds: List<RadioSeed>,
    val sections: List<RadioTuningSection>,
)

/** One pick on the first page, already a one-seed radio token (`RDATa…E`, `RDATv…`). */
data class RadioSeed(
    val title: String,
    val thumbnail: String?,
    val token: String,
    val kind: RadioSeedKind,
    val subtitle: String? = null,
)

enum class RadioSeedKind { ARTIST, SONG, GENRE }

data class RadioTuningSection(
    val title: String,
    val style: RadioTuningStyle,
    val groups: List<RadioChipGroup>,
)

enum class RadioTuningStyle { SEGMENTED, CIRCLES, CHIPS }

/** Chips of which at most one is picked. A required group always keeps one picked. */
data class RadioChipGroup(
    val required: Boolean,
    val chips: List<RadioChip>,
    val initialChipId: String?,
)

data class RadioChip(
    val label: String,
    val id: String,
    val icon: RadioChipIcon? = null,
)

enum class RadioChipIcon { FAMILIAR, BLEND, DISCOVER }
