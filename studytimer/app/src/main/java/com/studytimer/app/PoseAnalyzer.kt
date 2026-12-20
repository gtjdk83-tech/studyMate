package com.studytimer.app

import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.pose.PoseDetection
import com.google.mlkit.vision.pose.PoseDetector
import com.google.mlkit.vision.pose.defaults.PoseDetectorOptions
import java.io.File
import java.util.concurrent.Executors

/**
 * CameraX ImageAnalysis 프레임에서 온디바이스 ML Kit 포즈 인식으로
 * '사람이 책상 앞에 있는지'를 판별하고, 촬영 주기가 되면 장면을 JPEG로 저장한다.
 */
class PoseAnalyzer(
    private val shouldCapture: () -> Boolean,
    private val onResult: (present: Boolean, saved: File?) -> Unit,
    private val mirror: Boolean,
    private val dir: File
) : ImageAnalysis.Analyzer {

    private val detector: PoseDetector = PoseDetection.getClient(
        PoseDetectorOptions.Builder()
            .setDetectorMode(PoseDetectorOptions.STREAM_MODE)
            .build()
    )
    private val worker = Executors.newSingleThreadExecutor()

    @ExperimentalGetImage
    override fun analyze(imageProxy: ImageProxy) {
        val mediaImage = imageProxy.image
        if (mediaImage == null) {
            imageProxy.close()
            return
        }
        val capture = shouldCapture()
        val input = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
        detector.process(input)
            .addOnSuccessListener(worker) { poses ->
                val present = poses.any { it.allPoseLandmarks.size >= 3 }
                val saved = if (capture) FrameStore.captureToJpeg(imageProxy, mirror, dir) else null
                onResult(present, saved)
            }
            .addOnFailureListener(worker) {
                onResult(false, null)
            }
            .addOnCompleteListener(worker) {
                imageProxy.close()
            }
    }

    fun close() {
        try {
            detector.close()
        } catch (_: Exception) {
        }
        try {
            worker.shutdown()
        } catch (_: Exception) {
        }
    }
}
