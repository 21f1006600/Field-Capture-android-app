
package com.example.fieldcapture.quality

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

data class ImageQualityResult(
    val accepted: Boolean,
    val brightness: Double,
    val blurScore: Double,
    val edgeDensity: Double,
    val centerEdgeDensity: Double,
    val issues: List<String>,
    val recommendations: List<String>
)

object ImageQualityAnalyzer {

    private const val ANALYSIS_SIZE = 320

    private const val MIN_BRIGHTNESS = 45.0
    private const val MAX_BRIGHTNESS = 235.0
    private const val MIN_BLUR_SCORE = 100.0
    private const val MIN_EDGE_DENSITY = 0.025
    private const val MIN_CENTER_EDGE_DENSITY = 0.015

    fun analyze(bitmap: Bitmap): ImageQualityResult {

        val scale = ANALYSIS_SIZE.toDouble() /
            max(bitmap.width, bitmap.height)

        val width = max(
            3,
            (bitmap.width * scale).roundToInt()
        )

        val height = max(
            3,
            (bitmap.height * scale).roundToInt()
        )

        val resized = Bitmap.createScaledBitmap(
            bitmap,
            width,
            height,
            true
        )

        val pixels = IntArray(width * height)

        resized.getPixels(
            pixels,
            0,
            width,
            0,
            0,
            width,
            height
        )

        if (resized !== bitmap) {
            resized.recycle()
        }

        val gray = DoubleArray(pixels.size)

        var brightnessSum = 0.0

        for (i in pixels.indices) {

            val pixel = pixels[i]

            val red = (pixel shr 16) and 0xFF
            val green = (pixel shr 8) and 0xFF
            val blue = pixel and 0xFF

            val luminance =
                0.299 * red +
                0.587 * green +
                0.114 * blue

            gray[i] = luminance
            brightnessSum += luminance
        }

        val brightness =
            brightnessSum / gray.size

        var laplacianSum = 0.0
        var laplacianSquaredSum = 0.0

        var edgeCount = 0
        var centerEdgeCount = 0

        var totalSamples = 0
        var centerSamples = 0

        for (y in 1 until height - 1) {

            for (x in 1 until width - 1) {

                val index = y * width + x

                val center = gray[index]
                val left = gray[index - 1]
                val right = gray[index + 1]
                val top = gray[index - width]
                val bottom = gray[index + width]

                val laplacian =
                    left + right + top + bottom -
                        4.0 * center

                laplacianSum += laplacian

                laplacianSquaredSum +=
                    laplacian * laplacian

                val gradientX = abs(right - left)
                val gradientY = abs(bottom - top)

                val gradient =
                    gradientX + gradientY

                val isEdge = gradient > 40.0

                if (isEdge) {
                    edgeCount++
                }

                totalSamples++

                val isCenter =
                    x >= width / 4 &&
                    x < width * 3 / 4 &&
                    y >= height / 4 &&
                    y < height * 3 / 4

                if (isCenter) {

                    centerSamples++

                    if (isEdge) {
                        centerEdgeCount++
                    }
                }
            }
        }

        val laplacianMean =
            laplacianSum / totalSamples

        val blurScore = max(
            0.0,
            laplacianSquaredSum / totalSamples -
                laplacianMean * laplacianMean
        )

        val edgeDensity =
            edgeCount.toDouble() / totalSamples

        val centerEdgeDensity =
            if (centerSamples > 0) {
                centerEdgeCount.toDouble() /
                    centerSamples
            } else {
                0.0
            }

        val issues = mutableListOf<String>()

        val recommendations =
            mutableListOf<String>()

        if (brightness < MIN_BRIGHTNESS) {

            issues.add("LOW_LIGHT")

            recommendations.add(
                "Increase lighting or move to a brighter area."
            )
        }

        if (brightness > MAX_BRIGHTNESS) {

            issues.add("OVEREXPOSED")

            recommendations.add(
                "Avoid direct glare or excessive lighting."
            )
        }

        if (blurScore < MIN_BLUR_SCORE) {

            issues.add("BLURRY_IMAGE")

            recommendations.add(
                "Hold the camera steady and retake the photo."
            )
        }

        if (edgeDensity < MIN_EDGE_DENSITY ||
            centerEdgeDensity < MIN_CENTER_EDGE_DENSITY
        ) {

            issues.add("POSSIBLE_POOR_FRAMING")

            recommendations.add(
                "Center the inspection target and move closer."
            )
        }

        return ImageQualityResult(
            accepted = issues.isEmpty(),
            brightness = brightness,
            blurScore = blurScore,
            edgeDensity = edgeDensity,
            centerEdgeDensity = centerEdgeDensity,
            issues = issues.toList(),
            recommendations = recommendations.toList()
        )
    }
}
