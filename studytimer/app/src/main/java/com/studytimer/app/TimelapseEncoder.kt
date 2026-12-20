package com.studytimer.app

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.min

/**
 * 모아 둔 JPEG 장면들을 안드로이드 기본 MediaCodec(H.264) + MediaMuxer(MP4)로 인코딩해서
 * MediaStore(Movies/StudyTimer)에 저장한다. 외부 FFmpeg 바이너리는 쓰지 않는다.
 */
object TimelapseEncoder {
    private const val FPS = 10
    private const val BIT_RATE = 2_000_000
    private const val TIMEOUT_US = 10_000L

    fun encodeAsync(
        context: Context,
        frames: List<File>,
        displayName: String,
        onDone: (savedPath: String?) -> Unit
    ) {
        Executors.newSingleThreadExecutor().execute {
            val result = try {
                encode(context.applicationContext, frames, displayName)
            } catch (_: Throwable) {
                null
            }
            onDone(result)
        }
    }

    private fun encode(context: Context, frames: List<File>, displayName: String): String? {
        if (frames.isEmpty()) return null
        val w = FrameStore.OUT_W
        val h = FrameStore.OUT_H

        val mime = MediaFormat.MIMETYPE_VIDEO_AVC
        val format = MediaFormat.createVideoFormat(mime, w, h).apply {
            setInteger(
                MediaFormat.KEY_COLOR_FORMAT,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible
            )
            setInteger(MediaFormat.KEY_BIT_RATE, BIT_RATE)
            setInteger(MediaFormat.KEY_FRAME_RATE, FPS)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }

        val codec = MediaCodec.createEncoderByType(mime)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()

        var pfd: ParcelFileDescriptor? = null
        var uri: Uri? = null
        var outFile: File? = null
        val muxer: MediaMuxer
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(
                    MediaStore.Video.Media.RELATIVE_PATH,
                    Environment.DIRECTORY_MOVIES + "/StudyTimer"
                )
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val u = context.contentResolver.insert(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values
            ) ?: run {
                codec.stop()
                codec.release()
                return null
            }
            uri = u
            val d = context.contentResolver.openFileDescriptor(u, "rw") ?: run {
                codec.stop()
                codec.release()
                context.contentResolver.delete(u, null, null)
                return null
            }
            pfd = d
            muxer = MediaMuxer(d.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        } else {
            @Suppress("DEPRECATION")
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
                "StudyTimer"
            )
            dir.mkdirs()
            val f = File(dir, displayName)
            outFile = f
            muxer = MediaMuxer(f.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        }

        val info = MediaCodec.BufferInfo()
        val stepUs = 1_000_000L / FPS
        var frameIdx = 0
        var inputDone = false
        var trackIndex = -1
        var muxerStarted = false
        var ok = false

        try {
            while (true) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(TIMEOUT_US)
                    if (inIdx >= 0) {
                        if (frameIdx < frames.size) {
                            val bmp = BitmapFactory.decodeFile(frames[frameIdx].absolutePath)
                            if (bmp != null) {
                                val img = codec.getInputImage(inIdx)
                                if (img != null) fillImage(img, bmp)
                                bmp.recycle()
                            }
                            codec.queueInputBuffer(
                                inIdx, 0, w * h * 3 / 2, frameIdx * stepUs, 0
                            )
                            frameIdx++
                        } else {
                            codec.queueInputBuffer(
                                inIdx, 0, 0, frames.size * stepUs,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM
                            )
                            inputDone = true
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(info, TIMEOUT_US)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        if (!muxerStarted) {
                            trackIndex = muxer.addTrack(codec.outputFormat)
                            muxer.start()
                            muxerStarted = true
                        }
                    }

                    outIdx >= 0 -> {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                            info.size = 0
                        }
                        if (outBuf != null && info.size > 0 && muxerStarted) {
                            outBuf.position(info.offset)
                            outBuf.limit(info.offset + info.size)
                            muxer.writeSampleData(trackIndex, outBuf, info)
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                            ok = true
                            break
                        }
                    }
                }
            }
        } finally {
            try {
                codec.stop()
            } catch (_: Exception) {
            }
            codec.release()
            if (muxerStarted) {
                try {
                    muxer.stop()
                } catch (_: Exception) {
                    ok = false
                }
            }
            try {
                muxer.release()
            } catch (_: Exception) {
            }
            try {
                pfd?.close()
            } catch (_: Exception) {
            }
        }

        if (ok && muxerStarted) {
            if (uri != null) {
                val cv = ContentValues().apply {
                    put(MediaStore.Video.Media.IS_PENDING, 0)
                }
                context.contentResolver.update(uri, cv, null, null)
            }
            outFile?.let { f ->
                MediaScannerConnection.scanFile(
                    context, arrayOf(f.absolutePath), arrayOf("video/mp4"), null
                )
            }
            return "Movies/StudyTimer/$displayName"
        }

        // 실패 시 어중간한 파일 정리
        if (uri != null) {
            try {
                context.contentResolver.delete(uri, null, null)
            } catch (_: Exception) {
            }
        }
        outFile?.delete()
        return null
    }

    /** ARGB 비트맵을 MediaCodec 입력 Image(YUV420 flexible) 평면에 채운다. */
    private fun fillImage(image: Image, bmp: Bitmap) {
        val w = image.width
        val h = image.height
        val scaled = if (bmp.width == w && bmp.height == h) bmp
        else Bitmap.createScaledBitmap(bmp, w, h, true)
        val argb = IntArray(w * h)
        scaled.getPixels(argb, 0, w, 0, 0, w, h)
        if (scaled !== bmp) scaled.recycle()

        val cw = w / 2
        val ch = h / 2
        val yArr = ByteArray(w * h)
        val uArr = ByteArray(cw * ch)
        val vArr = ByteArray(cw * ch)

        for (j in 0 until h) {
            val row = j * w
            for (i in 0 until w) {
                val c = argb[row + i]
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                val y = ((66 * r + 129 * g + 25 * b + 128) shr 8) + 16
                yArr[row + i] = y.coerceIn(0, 255).toByte()
                if ((j and 1) == 0 && (i and 1) == 0) {
                    val u = ((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128
                    val v = ((112 * r - 94 * g - 18 * b + 128) shr 8) + 128
                    val ci = (j / 2) * cw + (i / 2)
                    uArr[ci] = u.coerceIn(0, 255).toByte()
                    vArr[ci] = v.coerceIn(0, 255).toByte()
                }
            }
        }

        val planes = image.planes
        writePlane(planes[0], yArr, w, h)
        writePlane(planes[1], uArr, cw, ch)
        writePlane(planes[2], vArr, cw, ch)
    }

    private fun writePlane(plane: Image.Plane, data: ByteArray, w: Int, h: Int) {
        val buf = plane.buffer
        val base = buf.position()
        val rowStride = plane.rowStride
        val pixStride = plane.pixelStride
        val capacity = buf.limit()
        for (row in 0 until h) {
            val rowStart = base + row * rowStride
            val srcRow = row * w
            for (col in 0 until w) {
                val idx = rowStart + col * pixStride
                if (idx < capacity) {
                    buf.put(idx, data[srcRow + col])
                }
            }
        }
    }
}
