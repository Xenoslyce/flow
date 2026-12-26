package io.github.aedev.flow.ui.theme

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import io.github.aedev.flow.R

/*
 * Fork: Graphite, the OMA Industrial look (GRAPHITE-STYLE.md), as a first test inside Flow: matte charcoal with one
 * orange accent, headings in Space Grotesk, body in Inter, and keys drawn as raised keycaps. Its light style is Porcelain,
 * Graphite's off-white sibling. Space Grotesk, Inter and IBM Plex Mono are under the SIL Open Font License
 * (assets/licenses/space-grotesk-OFL.txt, inter-OFL.txt, ibm-plex-mono-OFL.txt). Inter is fixed at its text optical size
 * and cut to Latin, Greek and Cyrillic to keep the app small; other scripts fall back to the system's fonts.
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

/** Body text in Inter, as the launcher sets it; one variable file, so each weight names its own setting. */
@OptIn(ExperimentalTextApi::class)
private val Inter =
    FontFamily(
        listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold)
            .map { Font(R.font.inter, weight = it, variationSettings = FontVariation.Settings(FontVariation.weight(it.weight))) },
    )

private fun TextStyle.body() = copy(fontFamily = Inter)

/** Labels, chips, buttons and readouts in IBM Plex Mono, as on the owner's launcher; Medium is the one weight shipped. */
private val PlexMono = FontFamily(Font(R.font.ibm_plex_mono_medium, weight = FontWeight.Medium))

/** Graphite labels run wide, as its style sets them. */
private fun TextStyle.readout() = copy(fontFamily = PlexMono, letterSpacing = LABEL_TRACKING.em)

/** [this] with Graphite's type: display, headline and title styles in Space Grotesk, body in Inter, labels in IBM Plex Mono. */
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
        bodyLarge = bodyLarge.body(),
        bodyMedium = bodyMedium.body(),
        bodySmall = bodySmall.body(),
        bodyLargeEmphasized = bodyLargeEmphasized.body(),
        bodyMediumEmphasized = bodyMediumEmphasized.body(),
        bodySmallEmphasized = bodySmallEmphasized.body(),
        labelLarge = labelLarge.readout(),
        labelMedium = labelMedium.readout(),
        labelSmall = labelSmall.readout(),
        labelLargeEmphasized = labelLargeEmphasized.readout(),
        labelMediumEmphasized = labelMediumEmphasized.readout(),
        labelSmallEmphasized = labelSmallEmphasized.readout(),
    )

/**
 * A key's face: a plain [color] fill, or under [graphite] a raised keycap, lit at the top and shaded at the bottom
 * with a 1 dp edge highlight; the [accent] key (one a surface) is lit and shaded harder, with a brighter edge, as the
 * launcher's ACAP is. Call it after the key is clipped to [shape].
 */
fun Modifier.keyFace(
    color: Color,
    shape: Shape,
    graphite: Boolean,
    accent: Boolean = false,
): Modifier =
    if (!graphite) {
        background(color)
    } else {
        val lit = mixColors(Color.White, color, if (accent) ACCENT_LIGHT else CAP_LIGHT)
        val shaded = mixColors(Color.Black, color, if (accent) ACCENT_SHADE else CAP_SHADE)
        background(Brush.verticalGradient(listOf(lit, color, shaded)))
            .border(1.dp, Color.White.copy(alpha = if (accent) ACCENT_EDGE else HAIR), shape)
    }

/** A switch key turned on: sunk flush into a dark well below the [raised] panel, with a dark edge (the launcher's TCAP). */
fun Modifier.sunkFace(
    raised: Color,
    well: Color,
    shape: Shape,
): Modifier =
    background(
        Brush.verticalGradient(
            listOf(
                mixColors(Color.Black, well, HALF),
                mixColors(Color.Black, raised, SUNK_TOP),
                mixColors(Color.Black, raised, SUNK_BOTTOM),
            ),
        ),
    ).border(1.dp, Color.Black.copy(alpha = HALF), shape)

/** A recessed display (the launcher's WELL): darker at its top edge, as light falls into a slot, with a dark rim. */
fun Modifier.graphiteWell(
    well: Color,
    shape: Shape,
): Modifier =
    clip(shape)
        .background(Brush.verticalGradient(listOf(mixColors(Color.Black, well, HALF), well, well)))
        .border(1.dp, Color.Black.copy(alpha = WELL_RIM), shape)

/**
 * How far a Graphite key stands above its base: 4 dp at rest, 1 dp while [down], flush when [sunk] (a switch that's
 * on), sprung back softly as the launcher's keys are.
 */
@Composable
fun keyLift(
    down: Boolean,
    sunk: Boolean = false,
): State<Dp> =
    animateDpAsState(
        targetValue =
            if (down) {
                KeyHeld
            } else if (sunk) {
                0.dp
            } else {
                KeyRest
            },
        animationSpec = spring(dampingRatio = KEY_DAMPING, stiffness = KEY_STIFFNESS),
        label = "keyLift",
    )

/**
 * A keycap's mount: room above it for the lift, the dark base it stands on (drawn where the key rests), and the cap
 * itself raised by [lift]. Put it before the cap's clip and face.
 */
fun Modifier.keyMount(
    shape: Shape,
    lift: () -> Dp,
): Modifier =
    padding(top = KeyRest)
        .drawBehind { drawOutline(shape.createOutline(size, layoutDirection, this), Color.Black.copy(alpha = HALF)) }
        .graphicsLayer { translationY = -lift().toPx() }

/** Graphite's key shape: 12 dp, as the launcher's keys and buttons are. */
val GraphiteKeyShape = RoundedCornerShape(12.dp)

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
private const val ACCENT_LIGHT = 0.14f
private const val ACCENT_SHADE = 0.2f
private const val ACCENT_EDGE = 0.18f
private const val SUNK_TOP = 0.3f
private const val SUNK_BOTTOM = 0.18f
private const val WELL_RIM = 0.6f
private const val KEY_DAMPING = 0.85f
private const val KEY_STIFFNESS = 1500f
private val KeyRest = 4.dp
private val KeyHeld = 1.dp
