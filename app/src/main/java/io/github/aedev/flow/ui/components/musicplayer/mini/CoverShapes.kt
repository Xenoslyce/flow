@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.aedev.flow.ui.components.musicplayer.mini

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.toPath
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.graphics.shapes.CornerRounding
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.rectangle
import io.github.aedev.flow.data.local.CoverShape
import io.github.aedev.flow.ui.components.shared.fittedToCircle

/**
 * The classic cover's corner as a share of its side: about 12dp on a phone's full player cover, the
 * corner the full player clipped its cover to before shapes.
 */
private const val CLASSIC_CORNER_FRACTION = 0.035f

/** The library shape behind each [CoverShape]. */
internal fun CoverShape.materialShape(): RoundedPolygon =
    when (this) {
        CoverShape.CIRCLE -> MaterialShapes.Circle
        CoverShape.SQUARE -> MaterialShapes.Square
        CoverShape.CLASSIC -> RoundedPolygon.rectangle(width = 1f, height = 1f, rounding = CornerRounding(CLASSIC_CORNER_FRACTION))
        CoverShape.SLANTED -> MaterialShapes.Slanted
        CoverShape.ARCH -> MaterialShapes.Arch
        CoverShape.FAN -> MaterialShapes.Fan
        CoverShape.ARROW -> MaterialShapes.Arrow
        CoverShape.SEMI_CIRCLE -> MaterialShapes.SemiCircle
        CoverShape.OVAL -> MaterialShapes.Oval
        CoverShape.PILL -> MaterialShapes.Pill
        CoverShape.TRIANGLE -> MaterialShapes.Triangle
        CoverShape.DIAMOND -> MaterialShapes.Diamond
        CoverShape.CLAM_SHELL -> MaterialShapes.ClamShell
        CoverShape.PENTAGON -> MaterialShapes.Pentagon
        CoverShape.GEM -> MaterialShapes.Gem
        CoverShape.SUNNY -> MaterialShapes.Sunny
        CoverShape.VERY_SUNNY -> MaterialShapes.VerySunny
        CoverShape.COOKIE_4 -> MaterialShapes.Cookie4Sided
        CoverShape.COOKIE_6 -> MaterialShapes.Cookie6Sided
        CoverShape.COOKIE_7 -> MaterialShapes.Cookie7Sided
        CoverShape.COOKIE_9 -> MaterialShapes.Cookie9Sided
        CoverShape.COOKIE_12 -> MaterialShapes.Cookie12Sided
        CoverShape.GHOSTISH -> MaterialShapes.Ghostish
        CoverShape.CLOVER_4 -> MaterialShapes.Clover4Leaf
        CoverShape.CLOVER_8 -> MaterialShapes.Clover8Leaf
        CoverShape.BURST -> MaterialShapes.Burst
        CoverShape.SOFT_BURST -> MaterialShapes.SoftBurst
        CoverShape.BOOM -> MaterialShapes.Boom
        CoverShape.SOFT_BOOM -> MaterialShapes.SoftBoom
        CoverShape.FLOWER -> MaterialShapes.Flower
        CoverShape.PUFFY -> MaterialShapes.Puffy
        CoverShape.PUFFY_DIAMOND -> MaterialShapes.PuffyDiamond
        CoverShape.PIXEL_CIRCLE -> MaterialShapes.PixelCircle
        CoverShape.PIXEL_TRIANGLE -> MaterialShapes.PixelTriangle
        CoverShape.BUN -> MaterialShapes.Bun
        CoverShape.HEART -> MaterialShapes.Heart
    }

private val fitted = HashMap<CoverShape, RoundedPolygon>()

/**
 * The shape fitted to a circle so it can turn and morph inside the cover's slot; made once per shape.
 * Every angle of it fits, so a shape with corners comes out smaller than the slot: only a cover that
 * turns wants this one.
 */
internal fun CoverShape.coverPolygon(): RoundedPolygon = fitted.getOrPut(this) { materialShape().fittedToCircle() }

private val filled = HashMap<CoverShape, RoundedPolygon>()

/**
 * The shape filling the cover's slot edge to edge, for a cover that never turns: the full player, the
 * lock screen, grids and previews. A square fitted to a circle loses about a third of its width.
 */
internal fun CoverShape.filledPolygon(): RoundedPolygon = filled.getOrPut(this) { materialShape().normalized() }

/**
 * Cuts the cover out in [morph] at [progress], centred in its slot and scaled to the slot's shorter
 * side, with nothing drawn behind it: no frame, no shadow, no fill (OMEGA 3.7). The progress is read
 * from draw only, so a morph never recomposes the cover.
 */
internal fun Modifier.coverClip(
    morph: Morph,
    progress: () -> Float,
): Modifier =
    drawWithCache {
        val path = Path()
        val matrix = android.graphics.Matrix()
        val extent = size.minDimension
        matrix.setScale(extent, extent)
        matrix.postTranslate((size.width - extent) / 2f, (size.height - extent) / 2f)
        onDrawWithContent {
            path.rewind()
            morph.toPath(progress().coerceIn(0f, 1f), path)
            path.asAndroidPath().transform(matrix)
            clipPath(path) { this@onDrawWithContent.drawContent() }
        }
    }
