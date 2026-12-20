package com.studytimer.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.media.Image
import androidx.camera.core.ImageProxy
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicInteger

/**
 * 카메라 분석 프레임(YUV_420_888)을 작은 JPEG 장면으로 저장한다.
 */
object FrameStore {
    const val OUT_W = 640
    const val OUT_H = 360
    const val JPEG_QUALITY = 85

    private val counter = AtomicInteger(0)

    fun reset(dir: File) {
        counter.set(0)
        try {
            dir.deleteRecursively()
        } catch (_: Exception) {
        }
        dir.mkdirs()
    }

    fun captureToJpeg(proxy: ImageProxy, mirror: Boolean, dir: File): File? {
        return try {
            val media = proxy.image ?: return null
            val raw = yuvToBitmap(media)
            val degrees = proxy.imageInfo.rotationDegrees
            val m = Matrix()
            if (degrees != 0) m.postRotate(degrees.toFloat())
            if (mirror) m.postScale(-1f, 1f)
            val rotated = if (!m.isIdentity) {
                Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
            } else raw
            if (rotated !== raw) raw.recycle()

            val out = centerCrop(rotated, OUT_W, OUT_H)
            if (out !== rotated) rotated.recycle()

            if (!dir.exists()) dir.mkdirs()
            val file = File(dir, String.format("frame_%05d.jpg", counter.incrementAndGet()))
            FileOutputStream(file).use { fos ->
                out.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, fos)
            }
            out.recycle()
            file
        } catch (_: Throwable) {
            null
        }
    }

    private fun yuvToBitmap(image: Image): Bitmap {
        val w = image.width
        val h = image.height
        val yPlane = image.planes[0]
        val uPlane = image.planes[1]
        val vPlane = image.planes[2]
        val yBuf = yPlane.buffer
        val uBuf = uPlane.buffer
        val vBuf = vPlane.buffer
        val yStride = yPlane.rowStride
        val uStride = uPlane.rowStride
        val vStride = vPlane.rowStride
        val yPix = yPlane.pixelStride
        val uPix = uPlane.pixelStride
        val vPix = vPlane.pixelStride
        val pixels = IntArray(w * h)
        for (row in 0 until h) {
            val yRow = row * yStride
            val uvRowIdx = row / 2
            for (col in 0 until w) {
                val y = (yBuf.get(yRow + col * yPix).toInt() and 0xFF)
                val c = col / 2
                val u = (uBuf.get(uvRowIdx * uStride + c * uPix).toInt() and 0xFF) - 128
                val v = (vBuf.get(uvRowIdx * vStride + c * vPix).toInt() and 0xFF) - 128
                val r = clamp(y + 1.402f * v)
                val g = clamp(y - 0.344136f * u - 0.714136f * v)
                val b = clamp(y + 1.772f * u)
                pixels[row * w + col] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun clamp(v: Float): Int = when {
        v < 0f -> 0
        v > 255f -> 255
        else -> v.toInt()
    }

    private fun centerCrop(src: Bitmap, tw: Int, th: Int): Bitmap {
        val out = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.BLACK)
        val scale = maxOf(tw.toFloat() / src.width, th.toFloat() / src.height)
        val dx = (tw - src.width * scale) / 2f
        val dy = (th - src.height * scale) / 2f
        val matrix = Matrix().apply {
            postScale(scale, scale)
            postTranslate(dx, dy)
        }
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        canvas.drawBitmap(src, matrix, paint)
        return out
    }
}
