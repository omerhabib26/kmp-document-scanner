package scanner

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import scanner.model.Point
import scanner.model.validCorners
import scanner.ui.theme.CameraColors

/** Pixel-sized keyboard/switch movement, clamped to the image without crossing other corners. */
internal fun nudgeCorner(points: List<Point>, index: Int, dx: Int, dy: Int, width: Int, height: Int): List<Point> {
    if (index !in points.indices || width <= 0 || height <= 0) return points
    val next = points.toMutableList()
    val p = next[index]
    next[index] = Point((p.x + dx.toFloat()/width).coerceIn(0f,1f), (p.y + dy.toFloat()/height).coerceIn(0f,1f))
    return next.takeIf(::validCorners) ?: points
}

@Composable
internal fun CornerLoupe(image: ImageBitmap, point: Point, index: Int, zoom: Float, modifier: Modifier) {
    Canvas(modifier.clip(CircleShape).background(CameraColors.shell).border(2.dp, CameraColors.guide, CircleShape)
        .semantics { contentDescription = "Magnified corner ${index + 1}" }) {
        // Keep the selected point at the crosshair, even at image edges; outside pixels remain dark.
        withTransform({
            translate(size.width / 2 - point.x * image.width * zoom, size.height / 2 - point.y * image.height * zoom)
            scale(zoom, zoom, pivot = Offset.Zero)
        }) { drawImage(image) }
        val center = Offset(size.width / 2, size.height / 2)
        val arm = 10.dp.toPx()
        drawLine(CameraColors.guide, center - Offset(arm, 0f), center + Offset(arm, 0f), 1.dp.toPx())
        drawLine(CameraColors.guide, center - Offset(0f, arm), center + Offset(0f, arm), 1.dp.toPx())
    }
}
