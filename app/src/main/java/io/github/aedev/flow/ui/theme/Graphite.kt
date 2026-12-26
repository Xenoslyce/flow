package io.github.aedev.flow.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import io.github.aedev.flow.R

/*
 * Fork: Graphite, the OMA Industrial look (GRAPHITE-STYLE.md), as a first test inside Flow: matte charcoal with one
 * orange accent, headings in Space Grotesk, and transport keys drawn as raised keycaps. Its light style is Porcelain,
 * Graphite's off-white sibling. Space Grotesk and IBM Plex Mono are under the SIL Open Font License
 * (assets/licenses/space-grotesk-OFL.txt, assets/licenses/ibm-plex-mono-OFL.txt).
 */

/** Graphite's palette: gi-graphite's tokens in the dark style, Porcelain's in the light one. */
internal val GraphitePalette =
    PalettePair(
        id = "graphite",
        light =
            PaletteSeed(
                primary = Color(0xFFB23B12),
                onPrimary = Color(0xFFFFFFFF),
                secondary = Color(0xFF6E7178),
                background = Color(0xFFF2F1EC),
                surface = Color(0xFFE7E5DF),
                onSurface = Color(0xFF1C1D20),
                onSurfaceVariant = Color(0xFF55585E),
                outline = Color(0xFFCFCCC4),
                error = Color(0xFFB3261E),
            ),
        dark =
            PaletteSeed(
                primary = Color(0xFFFF641E),
                onPrimary = Color(0xFF191B1E),
                secondary = Color(0xFFA0A4AA),
                background = Color(0xFF191B1E),
                surface = Color(0xFF25282D),
                onSurface = Color(0xFFECECE8),
                onSurfaceVariant = Color(0xFFA0A4AA),
                outline = Color(0xFF2E3238),
                error = Color(0xFFFF6868),
            ),
    )

/** Palettes only this fork has, kept apart from Flow's own catalogue so that stays Flow Desktop's. */
internal val ForkPalettes: Map<ThemeMode, PalettePair> = mapOf(ThemeMode.GRAPHITE to GraphitePalette)

/** Whether the app is showing Graphite right now, for the parts it draws its own way. */
val LocalGraphite = staticCompositionLocalOf { false }

@OptIn(ExperimentalTextApi::class)
private val SpaceGrotesk =
    FontFamily(
        // Space Grotesk ships as one variable file; without a weight setting every weight drew its light default.
        listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold)
            .map { Font(R.font.space_grotesk, weight = it, variationSettings = FontVariation.Settings(FontVariation.weight(it.weight))) },
    )

private fun TextStyle.heading() = copy(fontFamily = SpaceGrotesk)

/** Labels, chips, buttons and readouts in IBM Plex Mono, as on the owner's launcher; Medium is the one weight shipped. */
private val PlexMono = FontFamily(Font(R.font.ibm_plex_mono_medium, weight = FontWeight.Medium))

/** Graphite labels run wide, as its style sets them. */
private fun TextStyle.readout() = copy(fontFamily = PlexMono, letterSpacing = LABEL_TRACKING.em)

/** [this] with Graphite's type: display, headline and title styles in Space Grotesk, label styles in IBM Plex Mono; body stays. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
fun Typography.withGraphiteHeadings(): Typography =
    copy(
        displayLarge = displayLarge.heading(),
        displayMedium = displayMedium.heading(),
        displaySmall = displaySmall.heading(),
        headlineLarge = headlineLarge.heading(),
        headlineMedium = headlineMedium.heading(),
        headlineSmall = headlineSmall.heading(),
        titleLarge = titleLarge.heading(),
        titleMedium = titleMedium.heading(),
        titleSmall = titleSmall.heading(),
        displayLargeEmphasized = displayLargeEmphasized.heading(),
        displayMediumEmphasized = displayMediumEmphasized.heading(),
        displaySmallEmphasized = displaySmallEmphasized.heading(),
        headlineLargeEmphasized = headlineLargeEmphasized.heading(),
        headlineMediumEmphasized = headlineMediumEmphasized.heading(),
        headlineSmallEmphasized = headlineSmallEmphasized.heading(),
        titleLargeEmphasized = titleLargeEmphasized.heading(),
        titleMediumEmphasized = titleMediumEmphasized.heading(),
        titleSmallEmphasized = titleSmallEmphasized.heading(),
        labelLarge = labelLarge.readout(),
        labelMedium = labelMedium.readout(),
        labelSmall = labelSmall.readout(),
        labelLargeEmphasized = labelLargeEmphasized.readout(),
        labelMediumEmphasized = labelMediumEmphasized.readout(),
        labelSmallEmphasized = labelSmallEmphasized.readout(),
    )

/**
 * A key's face: a plain [color] fill, or under [graphite] a raised keycap, lit at the top and shaded at the bottom
 * with a 1 dp edge highlight. Call it after the key is clipped to [shape].
 */
fun Modifier.keyFace(
    color: Color,
    shape: Shape,
    graphite: Boolean,
): Modifier =
    if (!graphite) {
        background(color)
    } else {
        val lit = mixColors(Color.White, color, CAP_LIGHT)
        val shaded = mixColors(Color.Black, color, CAP_SHADE)
        background(Brush.verticalGradient(listOf(lit, color, shaded))).border(1.dp, Color.White.copy(alpha = HAIR), shape)
    }

/**
 * [this] layered the way Graphite's style sets surfaces: wells (text fields, tracks, info panels) recessed below the
 * page, cards and keys raised above it, selected chips and tabs on a raised key, hairline edges, and the success green
 * as the third colour. Works for both styles: Graphite's charcoal and Porcelain's off-white.
 */
fun ColorScheme.withGraphiteLayers(): ColorScheme {
    val dark = background.luminance() < HALF
    val toward = if (dark) Color.White else Color.Black
    val raised = surface
    val key = mixColors(toward, raised, if (dark) CAP_LIGHT else KEY_SHADE_LIGHT)
    return copy(
        surfaceContainerLowest = if (dark) GraphiteWell else mixColors(Color.Black, background, WELL_SHADE_LIGHT),
        surfaceContainerLow = mixColors(raised, background, HALF),
        surfaceContainer = raised,
        surfaceContainerHigh = mixColors(toward, raised, KEY_STEP),
        surfaceContainerHighest = key,
        surfaceVariant = key,
        secondaryContainer = key,
        onSecondaryContainer = onSurface,
        tertiary = if (dark) GraphiteSuccess else GraphiteSuccessLight,
        tertiaryContainer = mixColors(if (dark) GraphiteSuccess else GraphiteSuccessLight, raised, SUCCESS_CONTAINER),
        outlineVariant = if (dark) GraphiteEdge else outlineVariant,
    )
}

/** Graphite's radii: 24 for sheets and large panels, 16 for cards, 12 for chips, keys and small panels. */
val GraphiteShapes =
    Shapes(
        extraSmall = RoundedCornerShape(6.dp),
        small = RoundedCornerShape(12.dp),
        medium = RoundedCornerShape(16.dp),
        large = RoundedCornerShape(24.dp),
        extraLarge = RoundedCornerShape(28.dp),
    )

private val GraphiteWell = Color(0xFF121416)
private val GraphiteEdge = Color(0xFF2E3238)
private val GraphiteSuccess = Color(0xFFA6D68B)
private val GraphiteSuccessLight = Color(0xFF3F7A2A)
private const val HALF = 0.5f
private const val KEY_STEP = 0.04f
private const val KEY_SHADE_LIGHT = 0.06f
private const val WELL_SHADE_LIGHT = 0.05f
private const val SUCCESS_CONTAINER = 0.22f
private const val LABEL_TRACKING = 0.06f
private const val CAP_LIGHT = 0.07f
private const val CAP_SHADE = 0.16f
private const val HAIR = 0.07f
