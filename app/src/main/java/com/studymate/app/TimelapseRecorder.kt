package com.studymate.app

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 공부 중 일정 간격으로 사진을 찍어 두었다가(시각·상태 표시),
 * 공부를 마치면 MP4 타임랩스 영상으로 만들어 갤러리(Movies/StudyMate)에 저장.
 */
class TimelapseRecorder(private val context: Context, private val sessionStart: Long) {

    private val dir = File(context.cacheDir, "timelapse/$sessionStart").apply { mkdirs() }

    @Volatile
    var count = 0
        private set

    private var outW = 0
    private var outH = 0

    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val boxPaint = Paint().apply { color = Color.argb(160, 0, 0, 0) }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.DEFAULT_BOLD
    }
    private val alertPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(255, 82, 82)
        style = Paint.Style.STROKE
    }

    /** 카메라 스레드에서 호출 */
    fun addFrame(src: Bitmap, lines: List<String>, alert: Boolean) {
        if (outW == 0) {
            if (src.width >= src.height) { outW = 1280; outH = 720 } else { outW = 720; outH = 1280 }
        }
        val frame = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val c = Canvas(frame)
        c.drawColor(Color.BLACK)

        val scale = minOf(outW.toFloat() / src.width, outH.toFloat() / src.height)
        val dw = src.width * scale
        val dh = src.height * scale
        val left = (outW - dw) / 2f
        val top = (outH - dh) / 2f
        c.drawBitmap(src, null, RectF(left, top, left + dw, top + dh), bitmapPaint)

        // 아래쪽에 시각 / 공부 시간 / 상태 표시
        val ts = minOf(outW, outH) / 22f
        textPaint.textSize = ts
        val lineH = ts * 1.35f
        val pad = ts * 0.6f
        val boxH = lines.size * lineH + pad * 2
        c.drawRect(0f, outH - boxH, outW.toFloat(), outH.toFloat(), boxPaint)
        lines.forEachIndexed { i, s ->
            c.drawText(s, pad, outH - boxH + pad + ts + i * lineH, textPaint)
        }
        if (alert) {
            alertPaint.strokeWidth = ts * 0.4f
            c.drawRect(0f, 0f, outW.toFloat(), outH.toFloat(), alertPaint)
        }

        val f = File(dir, String.format(Locale.US, "%05d.jpg", count))
        FileOutputStream(f).use { frame.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        frame.recycle()
        count++
    }

    /** 백그라운드 스레드에서 호출. 저장된 영상 Uri 반환 */
    fun export(fps: Int, onProgress: (Int, Int) -> Unit): Uri? {
        val frames = dir.listFiles()?.filter { it.name.endsWith(".jpg") }?.sortedBy { it.name } ?: return null
        if (frames.isEmpty()) return null
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(frames[0].absolutePath, opts)
        val w = opts.outWidth
        val h = opts.outHeight
        if (w <= 0 || h <= 0) return null

        val tmp = File(context.cacheDir, "timelapse_$sessionStart.mp4")
        encode(frames, tmp, w, h, fps, onProgress)

        val name = "StudyMate_" +
            SimpleDateFormat("yyyyMMdd_HHmm", Locale.KOREA).format(Date(sessionStart)) + ".mp4"
        val uri = saveToGallery(tmp, name)
        tmp.delete()
        return uri
    }

    fun cleanup() {
        dir.deleteRecursively()
    }

    // ---------------- MP4 인코딩 ----------------

    private fun encode(frames: List<File>, out: File, w: Int, h: Int, fps: Int, onProgress: (Int, Int) -> Unit) {
        val mime = MediaFormat.MIMETYPE_VIDEO_AVC
        val format = MediaFormat.createVideoFormat(mime, w, h).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_BIT_RATE, 4_000_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        val codec = MediaCodec.createEncoderByType(mime)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        val muxer = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

        var track = -1
        var muxerStarted = false
        val info = MediaCodec.BufferInfo()
        val argb = IntArray(w * h)
        var index = 0
        var inputDone = false
        var outputDone = false

        try {
            while (!outputDone) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000)
                    if (inIdx >= 0) {
                        val pts = index * 1_000_000L / fps
                        if (index >= frames.size) {
                            codec.queueInputBuffer(inIdx, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            var bmp = BitmapFactory.decodeFile(frames[index].absolutePath)
                                ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                            if (bmp.width != w || bmp.height != h) {
                                val scaled = Bitmap.createScaledBitmap(bmp, w, h, true)
                                bmp.recycle()
                                bmp = scaled
                            }
                            bmp.getPixels(argb, 0, w, 0, 0, w, h)
                            bmp.recycle()
                            val image = codec.getInputImage(inIdx)
                                ?: throw IllegalStateException("encoder input image unavailable")
                            fillYuv(image, argb, w, h)
                            codec.queueInputBuffer(inIdx, 0, w * h * 3 / 2, pts, 0)
                            index++
                            onProgress(index, frames.size)
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        track = muxer.addTrack(codec.outputFormat)
                        muxer.start()
                        muxerStarted = true
                    }
                    outIdx >= 0 -> {
                        val buf = codec.getOutputBuffer(outIdx)
                        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                        if (buf != null && info.size > 0 && muxerStarted) {
                            buf.position(info.offset)
                            buf.limit(info.offset + info.size)
                            muxer.writeSampleData(track, buf, info)
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                }
            }
        } finally {
            try { codec.stop() } catch (e: Exception) {}
            codec.release()
            try { if (muxerStarted) muxer.stop() } catch (e: Exception) {}
            muxer.release()
        }
    }

    private fun clamp(v: Int) = if (v < 0) 0 else if (v > 255) 255 else v

    /** ARGB 픽셀을 인코더 입력 이미지(YUV420)에 기록 */
    private fun fillYuv(image: Image, argb: IntArray, w: Int, h: Int) {
        val planes = image.planes
        val yBuf = planes[0].buffer
        val yRow = planes[0].rowStride
        val yPix = planes[0].pixelStride
        val uBuf = planes[1].buffer
        val uRow = planes[1].rowStride
        val uPix = planes[1].pixelStride
        val vBuf = planes[2].buffer
        val vRow = planes[2].rowStride
        val vPix = planes[2].pixelStride

        for (j in 0 until h) {
            val rowBase = j * yRow
            val src = j * w
            for (i in 0 until w) {
                val c = argb[src + i]
                val r = (c shr 16) and 0xff
                val g = (c shr 8) and 0xff
                val b = c and 0xff
                val y = ((66 * r + 129 * g + 25 * b + 128) shr 8) + 16
                yBuf.put(rowBase + i * yPix, clamp(y).toByte())
            }
        }
        for (j in 0 until h / 2) {
            for (i in 0 until w / 2) {
                val c = argb[(j * 2) * w + i * 2]
                val r = (c shr 16) and 0xff
                val g = (c shr 8) and 0xff
                val b = c and 0xff
                val u = ((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128
                val v = ((112 * r - 94 * g - 18 * b + 128) shr 8) + 128
                uBuf.put(j * uRow + i * uPix, clamp(u).toByte())
                vBuf.put(j * vRow + i * vPix, clamp(v).toByte())
            }
        }
    }

    // ---------------- 갤러리 저장 ----------------

    private fun saveToGallery(file: File, name: String): Uri? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/StudyMate")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return null
            resolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            uri
        } else {
            @Suppress("DEPRECATION")
            val base = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES)
            val outDir = File(base, "StudyMate").apply { mkdirs() }
            val dest = File(outDir, name)
            file.copyTo(dest, overwrite = true)
            MediaScannerConnection.scanFile(context, arrayOf(dest.absolutePath), arrayOf("video/mp4"), null)
            Uri.fromFile(dest)
        }
    }
}
