package scanner.android

import android.graphics.Bitmap
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.core.*
import org.opencv.imgproc.Imgproc
import scanner.model.Point as ScanPoint
import scanner.model.validCorners
import kotlin.math.*

/** Bundled native processing: no service, model download, account or network call. */
internal object DocumentScanner {
    private val loaded by lazy { OpenCVLoader.initLocal() }
    private fun ensureLoaded() { check(loaded) { "Could not initialize document processing" } }

    fun corners(bitmap: Bitmap): List<ScanPoint>? {
        ensureLoaded()
        val rgba = Mat(); val gray = Mat(); val smooth = Mat(); val mask = Mat(); val closed = Mat()
        val kernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(3.0, 3.0))
        var best: List<ScanPoint>? = null
        var bestScore = 0.0
        fun inspect(binary: Mat) {
            val contours = mutableListOf<MatOfPoint>(); val hierarchy = Mat()
            try {
                Imgproc.findContours(binary, contours, hierarchy, Imgproc.RETR_LIST, Imgproc.CHAIN_APPROX_SIMPLE)
                for (contour in contours) {
                    val contourArea = abs(Imgproc.contourArea(contour))
                    if (contourArea < bitmap.width * bitmap.height * .08) continue
                    val curve = MatOfPoint2f(*contour.toArray()); val approx = MatOfPoint2f()
                    try {
                        val perimeter = Imgproc.arcLength(curve, true)
                        for (epsilon in listOf(.015, .025, .04)) {
                            Imgproc.approxPolyDP(curve, approx, perimeter * epsilon, true)
                            if (approx.total() != 4L) continue
                            val raw = approx.toArray()
                            val centerX = raw.sumOf { it.x } / 4; val centerY = raw.sumOf { it.y } / 4
                            val ordered = raw.sortedBy { atan2(it.y-centerY, it.x-centerX) }
                            val start = ordered.indices.minBy { ordered[it].x + ordered[it].y }
                            val points = List(4) { i -> ordered[(start+i)%4].let { ScanPoint((it.x/(bitmap.width-1)).toFloat(), (it.y/(bitmap.height-1)).toFloat()) } }
                            if (!validCorners(points)) continue
                            val area = abs(points.indices.sumOf { i -> val a=points[i]; val b=points[(i+1)%4]; (a.x*b.y-a.y*b.x).toDouble() })/2
                            if (area !in .08.. .97) continue // Wider range: small pages far away and pages filling the frame.
                            val fit = contourArea / (area * bitmap.width * bitmap.height)
                            if (fit !in .8..1.2) continue // Reject curved objects and loose enclosing quads; tolerate slightly bent pages.
                            val borderCorners = points.count { it.x < .008 || it.y < .008 || it.x > .992 || it.y > .992 }
                            if (borderCorners >= 3) continue // Thresholding the whole background is not a page.
                            var anglePenalty = 0.0
                            for (i in 0..3) {
                                val a = ordered[i]; val b=ordered[(i+1)%4]; val c=ordered[(i+3)%4]
                                val cosine = abs(((b.x-a.x)*(c.x-a.x)+(b.y-a.y)*(c.y-a.y)) / (hypot(b.x-a.x,b.y-a.y)*hypot(c.x-a.x,c.y-a.y)))
                                anglePenalty = max(anglePenalty, cosine)
                            }
                            if (anglePenalty > .87) continue // Allow steeper camera angles.
                            val score = area * (1 - .2*anglePenalty) * (if(borderCorners==0) 1.0 else .9)
                            if (score > bestScore) { bestScore=score; best=points }
                        }
                    } finally { curve.release(); approx.release() }
                }
            } finally { contours.forEach { it.release() }; hierarchy.release() }
        }
        try {
            Utils.bitmapToMat(bitmap, rgba)
            Imgproc.cvtColor(rgba, gray, Imgproc.COLOR_RGBA2GRAY)
            Imgproc.GaussianBlur(gray, smooth, Size(5.0,5.0), 0.0)
            // Edges tolerate shadows and darker paper; intensity masks recover faint boundaries.
            for (threshold in listOf(20.0, 50.0, 90.0)) {
                Imgproc.Canny(smooth, mask, threshold, threshold*3)
                Imgproc.morphologyEx(mask, closed, Imgproc.MORPH_CLOSE, kernel)
                inspect(closed)
            }
            Imgproc.threshold(smooth, mask, 0.0, 255.0, Imgproc.THRESH_BINARY or Imgproc.THRESH_OTSU)
            inspect(mask)
            Core.bitwise_not(mask, mask); inspect(mask)
            return best
        } finally { rgba.release(); gray.release(); smooth.release(); mask.release(); closed.release(); kernel.release() }
    }

    /** Estimate the local paper illumination, then remove it while retaining ink and colour. */
    fun clean(bitmap: Bitmap): Bitmap {
        ensureLoaded()
        val rgba=Mat(); val gray=Mat(); val small=Mat(); val background=Mat(); val backgroundRgba=Mat(); val result=Mat()
        val scale = min(1.0, 512.0/max(bitmap.width,bitmap.height))
        val size = ((min(bitmap.width,bitmap.height)*scale/20).toInt().coerceIn(25,65) or 1)
        val kernel=Imgproc.getStructuringElement(Imgproc.MORPH_RECT,Size(size.toDouble(),size.toDouble()))
        try {
            Utils.bitmapToMat(bitmap,rgba)
            Imgproc.cvtColor(rgba,gray,Imgproc.COLOR_RGBA2GRAY)
            Imgproc.resize(gray,small,Size(max(1.0,bitmap.width*scale),max(1.0,bitmap.height*scale)),0.0,0.0,Imgproc.INTER_AREA)
            Imgproc.morphologyEx(small,background,Imgproc.MORPH_CLOSE,kernel)
            Imgproc.GaussianBlur(background,background,Size(0.0,0.0),size/3.0)
            Core.max(background,Scalar(128.0),background)
            Imgproc.resize(background,gray,Size(bitmap.width.toDouble(),bitmap.height.toDouble()),0.0,0.0,Imgproc.INTER_LINEAR)
            Imgproc.cvtColor(gray,backgroundRgba,Imgproc.COLOR_GRAY2RGBA)
            Core.divide(rgba,backgroundRgba,result,255.0)
            result.convertTo(result,-1,1.08,-12.0)
            return Bitmap.createBitmap(bitmap.width,bitmap.height,Bitmap.Config.ARGB_8888).also { Utils.matToBitmap(result,it) }
        } finally { rgba.release(); gray.release(); small.release(); background.release(); backgroundRgba.release(); result.release(); kernel.release() }
    }
}
