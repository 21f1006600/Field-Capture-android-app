package com.example.fieldcapture.device

import android.graphics.Bitmap
import java.nio.ByteBuffer

object FrameConverter {

    fun toGrayscaleBitmap(
        buffer: ByteBuffer,
        width: Int,
        height: Int
    ): Bitmap {

        require(width > 0 && height > 0)

        val pixelCount = width * height
        val source = buffer.duplicate()

        require(source.remaining() >= pixelCount) {
            "Invalid frame buffer size"
        }

        val pixels = IntArray(pixelCount)

        for (i in 0 until pixelCount) {

            val y = source.get().toInt() and 0xFF

            pixels[i] = (0xFF shl 24) or
                (y shl 16) or
                (y shl 8) or
                y
        }

        return Bitmap.createBitmap(
            pixels,
            width,
            height,
            Bitmap.Config.ARGB_8888
        )
    }
}