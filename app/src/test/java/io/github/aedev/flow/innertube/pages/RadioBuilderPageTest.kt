package io.github.aedev.flow.innertube.pages

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.innertube.models.RadioChipIcon
import io.github.aedev.flow.innertube.models.RadioSeedKind
import io.github.aedev.flow.innertube.models.RadioTuningStyle
import kotlinx.serialization.json.Json
import org.junit.Test

class RadioBuilderPageTest {
    @Test
    fun `a 13 character artist radio gets the trailing z`() {
        assertThat(RadioBuilderPage.radioId(listOf("RDATa0gjdn4cEz"), emptyList()))
            .isEqualTo("RDATa0gjdn4cEz")
        assertThat(RadioBuilderPage.radioId(listOf("RDATa05mt_qE"), emptyList()))
            .isEqualTo("RDATa05mt_qE")
    }

    @Test
    fun `chips go before artists in reverse page order`() {
        val id =
            RadioBuilderPage.radioId(
                seedTokens = listOf("RDATa05mt_qE"),
                selectedChipIds = listOf("RDATpY", "RDATmX"),
            )

        assertThat(id).isEqualTo("RDATmXpYa05mt_qE")
    }

    @Test
    fun `songs follow artists and genres lead the id`() {
        val id =
            RadioBuilderPage.radioId(
                seedTokens = listOf("RDATa05mt_qE", "RDATv5mt_q", "RDATG123E"),
                selectedChipIds = listOf("RDATz"),
            )

        assertThat(id).isEqualTo("RDATG123Ea05mt_qEv5mt_q")
    }

    @Test
    fun `the android page parses seeds, tuning styles and initial chips`() {
        val root =
            Json.parseToJsonElement(
                """
                {
                  "musicRadioBuilderModel": {
                    "title": "Your music tuner",
                    "tuningPageButton": { "title": "Tune" },
                    "seedGrid": {
                      "items": [
                        {
                          "title": "The Weeknd",
                          "opaqueToken": "RDATa0gjdn4cEz",
                          "style": "SELECTABLE_THUMBNAIL_ITEM_STYLE_ARTIST",
                          "musicThumbnail": { "image": { "sources": [{ "url": "https://img/artist" }] } }
                        },
                        {
                          "title": "Blinding Lights",
                          "opaqueToken": "RDATv5mt_q",
                          "style": "SELECTABLE_THUMBNAIL_ITEM_STYLE_SONG",
                          "musicThumbnail": { "image": { "sources": [{ "url": "https://img/song" }] } }
                        }
                      ]
                    },
                    "formSchema": {
                      "initialValues": {
                        "selectedChips": [
                          { "chipId": "RDATz", "chipLabel": "Medium" },
                          { "chipId": "RDATz", "chipLabel": "Blend" }
                        ]
                      }
                    },
                    "tuningPage": {
                      "data": {
                        "title": "Tune your radio",
                        "playbackButton": { "title": "Done" },
                        "tuningSections": [
                          {
                            "sectionTitle": "Artist variety",
                            "tuningChipGroups": [
                              {
                                "requiredChoice": true,
                                "chips": [
                                  { "chipLabel": "Low", "chipId": "RDATrX", "chipStyle": "MEDIUM_ROUNDED" },
                                  { "chipLabel": "Medium", "chipId": "RDATz", "chipStyle": "MEDIUM_ROUNDED" },
                                  { "chipLabel": "High", "chipId": "RDATrZ", "chipStyle": "MEDIUM_ROUNDED" }
                                ]
                              }
                            ]
                          },
                          {
                            "sectionTitle": "Discovery",
                            "tuningChipGroups": [
                              {
                                "chips": [
                                  {
                                    "chipLabel": "Familiar",
                                    "chipId": "RDATiY",
                                    "chipStyle": "LARGE_ROUND",
                                    "iconVariant": "MUSIC_CHIP_ICON_VARIANT_FAMILIAR"
                                  },
                                  {
                                    "chipLabel": "Blend",
                                    "chipId": "RDATz",
                                    "chipStyle": "LARGE_ROUND",
                                    "iconVariant": "MUSIC_CHIP_ICON_VARIANT_BLEND"
                                  }
                                ]
                              }
                            ]
                          }
                        ]
                      }
                    }
                  }
                }
                """.trimIndent(),
            )

        val builder = RadioBuilderPage.parse(root)!!

        assertThat(builder.title).isEqualTo("Your music tuner")
        assertThat(builder.seeds).hasSize(2)
        assertThat(builder.seeds[0].kind).isEqualTo(RadioSeedKind.ARTIST)
        assertThat(builder.seeds[0].thumbnail).isEqualTo("https://img/artist")
        assertThat(builder.sections[0].style).isEqualTo(RadioTuningStyle.SEGMENTED)
        assertThat(builder.sections[1].style).isEqualTo(RadioTuningStyle.CIRCLES)
        assertThat(builder.sections[0].groups[0].initialChipId).isEqualTo("RDATz")
        assertThat(builder.sections[1].groups[0].initialChipId).isEqualTo("RDATz")
        assertThat(
            builder.sections[1]
                .groups[0]
                .chips[0]
                .icon,
        ).isEqualTo(RadioChipIcon.FAMILIAR)
    }
}
