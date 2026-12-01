package scanner

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import scanner.model.Point
import scanner.model.validCorners
import kotlin.math.*

/** Conservative offline proposal for a light page against a contrasting background.
 * Uncertain/full-frame images keep their original bounds. Never modifies the source image.
 */
fun suggestCorners(image: ImageBitmap): List<Point>? {
    val scale = min(1f, 320f / max(image.width, image.height))
    val width = max(1, (image.width * scale).toInt())
    val height = max(1, (image.height * scale).toInt())
    val pixels = image.toPixelMap()
    val luminance = IntArray(width * height) { index ->
        val color = pixels[min(image.width - 1, (index % width / scale).toInt()), min(image.height - 1, (index / width / scale).toInt())]
        ((color.red * .299f + color.green * .587f + color.blue * .114f) * 255).roundToInt()
    }
    return detectPaperCorners(luminance, width, height)
}

internal fun detectPaperCorners(gray: IntArray, width: Int, height: Int): List<Point>? {
    require(width > 0 && height > 0 && gray.size == width * height)
    require(gray.all { it in 0..255 })
    if (width < 16 || height < 16) return null
    val histogram = IntArray(256)
    gray.forEach { histogram[it]++ }
    val total = gray.size
    val sum = gray.sum().toDouble()
    var lowCount = 0; var lowSum = 0.0; var best = 0.0; var threshold = 0; var separation = 0.0
    for (level in 0..254) {
        lowCount += histogram[level]; lowSum += histogram[level] * level.toDouble()
        val highCount = total - lowCount
        if (lowCount == 0 || highCount == 0) continue
        val difference = (sum - lowSum) / highCount - lowSum / lowCount
        val score = lowCount.toDouble() * highCount * difference * difference
        if (score > best) { best = score; threshold = level; separation = difference }
    }
    if (separation < 35) return null
    val seen = BooleanArray(total)
    val queue = IntArray(total)
    var largest = emptyList<Point>()
    var largestCount = 0
    for (seed in gray.indices) {
        if (seen[seed] || gray[seed] <= threshold) continue
        var head = 0; var tail = 1; queue[0] = seed; seen[seed] = true
        var touchesBorder = false
        val boundary = mutableListOf<Point>()
        while (head < tail) {
            val at = queue[head++]; val x = at % width; val y = at / width
            if (x <= 1 || y <= 1 || x >= width - 2 || y >= height - 2) touchesBorder = true
            var edge = false
            fun visit(next: Int) {
                if (gray[next] <= threshold) edge = true
                else if (!seen[next]) { seen[next] = true; queue[tail++] = next }
            }
            if (x > 0) visit(at - 1)
            if (x < width - 1) visit(at + 1)
            if (y > 0) visit(at - width)
            if (y < height - 1) visit(at + width)
            if (edge) boundary.add(Point(x.toFloat() / (width - 1), y.toFloat() / (height - 1)))
        }
        if (!touchesBorder && tail > largestCount) { largestCount = tail; largest = boundary }
    }
    if (largestCount < total * .12 || largest.size < 4) return null
    fun cross(a: Point, b: Point, c: Point) = (b.x-a.x)*(c.y-a.y)-(b.y-a.y)*(c.x-a.x)
    val sorted = largest.distinct().sortedWith(compareBy<Point> { it.x }.thenBy { it.y })
    fun half(points: List<Point>): MutableList<Point> {
        val result = mutableListOf<Point>()
        for (p in points) {
            while (result.size >= 2 && cross(result[result.size-2], result.last(), p) <= 0) result.removeAt(result.lastIndex)
            result.add(p)
        }
        return result
    }
    val hull = (half(sorted).dropLast(1) + half(sorted.reversed()).dropLast(1)).toMutableList()
    fun area(points: List<Point>) = abs(points.indices.sumOf { i -> val a=points[i];val b=points[(i+1)%points.size]; (a.x*b.y-a.y*b.x).toDouble() }) / 2
    val originalArea = area(hull)
    while (hull.size > 4) {
        val remove = hull.indices.minBy { i -> abs(cross(hull[(i+hull.size-1)%hull.size], hull[i], hull[(i+1)%hull.size])) }
        hull.removeAt(remove)
    }
    if (hull.size != 4 || area(hull) < originalArea * .92 || largestCount.toDouble()/total < area(hull)*.70) return null
    val start = hull.indices.minBy { hull[it].x + hull[it].y }
    return List(4) { hull[(start + it) % 4] }.takeIf(::validCorners)
}
