package com.studymate.app

import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.util.Size
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.annotation.OptIn
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.pose.Pose
import com.google.mlkit.vision.pose.PoseDetection
import com.google.mlkit.vision.pose.PoseDetector
import com.google.mlkit.vision.pose.defaults.PoseDetectorOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class StudyActivity : AppCompatActivity() {

    private lateinit var prefs: Prefs
    private lateinit var evaluator: PoseEvaluator
    private lateinit var detector: PoseDetector
    private lateinit var cameraExecutor: ExecutorService
    private var cameraProvider: ProcessCameraProvider? = null
    private var toneGen: ToneGenerator? = null
    private val handler = Handler(Looper.getMainLooper())

    private lateinit var previewView: PreviewView
    private lateinit var overlay: PoseOverlayView
    private lateinit var tvStatus: TextView
    private lateinit var tvTimer: TextView
    private lateinit var tvGoal: TextView
    private lateinit var goalBar: ProgressBar
    private lateinit var tvPosture: TextView
    private lateinit var tvWarning: TextView
    private lateinit var tvTimelapse: TextView

    // 설정값
    private var useFrontCamera = true
    private var awayMs = 15_000L
    private var warnDelayMs = 5_000L
    private var soundOn = true
    private var goalMs = 0L

    // 측정 상태 (메인 스레드에서만 변경)
    private val sessionStart = System.currentTimeMillis()
    private var studyMs = 0L
    private var badMs = 0L
    private var warnings = 0
    private var lastTick = 0L
    private var lastSeen = 0L
    private var present = false
    private var badSince = 0L
    private var warnedThisEpisode = false
    private var lastBeep = 0L
    private var latestResult: PostureResult? = null
    private var todayBeforeMs = 0L
    private var goalNotified = false

    // 타임랩스
    private var timelapse: TimelapseRecorder? = null
    private var timelapseIntervalMs = 10_000L
    private var lastCapture = 0L
    @Volatile private var captureRequested = false
    @Volatile private var captureLines: List<String> = emptyList()
    @Volatile private var captureAlert = false

    @Volatile private var finishing = false
    private var saved = false

    private val stampFormat = SimpleDateFormat("yyyy.MM.dd (E) HH:mm:ss", Locale.KOREA)

    private val ticker = object : Runnable {
        override fun run() {
            tick()
            if (!finishing) handler.postDelayed(this, 500)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        requestedOrientation = if (prefs.landscape)
            ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_study)

        previewView = findViewById(R.id.previewView)
        overlay = findViewById(R.id.overlay)
        tvStatus = findViewById(R.id.tvStatus)
        tvTimer = findViewById(R.id.tvTimer)
        tvGoal = findViewById(R.id.tvGoal)
        goalBar = findViewById(R.id.goalBar)
        tvPosture = findViewById(R.id.tvPosture)
        tvWarning = findViewById(R.id.tvWarning)
        tvTimelapse = findViewById(R.id.tvTimelapse)

        useFrontCamera = prefs.useFrontCamera
        awayMs = prefs.awaySeconds * 1000L
        warnDelayMs = prefs.warnDelaySeconds * 1000L
        soundOn = prefs.soundOn
        goalMs = prefs.goalMinutes * 60_000L
        todayBeforeMs = StudyRepository.totalForDay(this, StudyRepository.dayKey(sessionStart))
        goalNotified = goalMs > 0 && todayBeforeMs >= goalMs

        evaluator = PoseEvaluator(prefs)
        detector = PoseDetection.getClient(
            PoseDetectorOptions.Builder()
                .setDetectorMode(PoseDetectorOptions.STREAM_MODE)
                .build()
        )
        cameraExecutor = Executors.newSingleThreadExecutor()
        toneGen = try { ToneGenerator(AudioManager.STREAM_ALARM, 90) } catch (e: Exception) { null }

        if (prefs.timelapseOn) {
            timelapse = TimelapseRecorder(this, sessionStart)
            timelapseIntervalMs = prefs.timelapseInterval.coerceAtLeast(1) * 1000L
            tvTimelapse.visibility = View.VISIBLE
        }

        findViewById<Button>(R.id.btnStop).setOnClickListener { confirmStop() }
        findViewById<Button>(R.id.btnCalibrate).setOnClickListener { calibrate() }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { confirmStop() }
        })

        tvPosture.text = if (prefs.sideMode) "측면 모드 · 옆에서 귀와 어깨가 보이게 놓아 주세요"
        else "정면 모드 · 얼굴과 양쪽 어깨가 보이게 놓아 주세요"

        startCamera()
        lastTick = System.currentTimeMillis()
        lastCapture = lastTick - timelapseIntervalMs + 3000 // 첫 장은 3초 뒤
        handler.post(ticker)
    }

    // ---------------- 카메라 ----------------

    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            val provider = try { future.get() } catch (e: Exception) {
                Toast.makeText(this, "카메라를 열 수 없어요", Toast.LENGTH_LONG).show()
                return@addListener
            }
            cameraProvider = provider

            val selector = ResolutionSelector.Builder()
                .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
                .setResolutionStrategy(
                    ResolutionStrategy(
                        Size(1280, 720),
                        ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER
                    )
                )
                .build()

            val preview = Preview.Builder()
                .setResolutionSelector(selector)
                .build()
            preview.setSurfaceProvider(previewView.surfaceProvider)

            val analysis = ImageAnalysis.Builder()
                .setResolutionSelector(selector)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
            analysis.setAnalyzer(cameraExecutor) { analyze(it) }

            var camSel = if (useFrontCamera) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
            try {
                if (!provider.hasCamera(camSel)) {
                    useFrontCamera = !useFrontCamera
                    camSel = if (useFrontCamera) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
                }
                provider.unbindAll()
                provider.bindToLifecycle(this, camSel, preview, analysis)
            } catch (e: Exception) {
                Log.e(TAG, "bind failed", e)
                Toast.makeText(this, "카메라 연결에 실패했어요: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }, ContextCompat.getMainExecutor(this))
    }

    @OptIn(ExperimentalGetImage::class)
    private fun analyze(imageProxy: ImageProxy) {
        val mediaImage = imageProxy.image
        if (mediaImage == null || finishing) {
            imageProxy.close()
            return
        }
        val rotation = imageProxy.imageInfo.rotationDegrees
        val sideways = rotation == 90 || rotation == 270
        val w = if (sideways) imageProxy.height else imageProxy.width
        val h = if (sideways) imageProxy.width else imageProxy.height

        val input = InputImage.fromMediaImage(mediaImage, rotation)
        detector.process(input)
            .addOnSuccessListener(cameraExecutor) { pose ->
                val r = evaluator.evaluate(pose)
                runOnUiThread { onPose(pose, r, w, h) }
            }
            .addOnCompleteListener(cameraExecutor) {
                if (captureRequested) {
                    captureRequested = false
                    captureFrame(imageProxy, rotation)
                }
                imageProxy.close()
            }
    }

    private fun captureFrame(imageProxy: ImageProxy, rotation: Int) {
        val tl = timelapse ?: return
        try {
            val bmp = imageProxy.toBitmap()
            val upright = if (rotation != 0) {
                val m = Matrix().apply { postRotate(rotation.toFloat()) }
                Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
            } else bmp
            tl.addFrame(upright, captureLines, captureAlert)
            if (upright !== bmp) upright.recycle()
            bmp.recycle()
        } catch (e: Exception) {
            Log.e(TAG, "timelapse capture failed", e)
        }
    }

    // ---------------- 판단 ----------------

    private fun onPose(pose: Pose, r: PostureResult, w: Int, h: Int) {
        if (finishing) return
        val now = System.currentTimeMillis()
        latestResult = r
        overlay.update(if (r.present) pose else null, w, h, useFrontCamera, r.bad)

        if (r.present) lastSeen = now

        if (r.present && r.bad) {
            if (badSince == 0L) badSince = now
            if (now - badSince >= warnDelayMs) {
                if (!warnedThisEpisode) {
                    warnedThisEpisode = true
                    warnings++
                }
                if (soundOn && now - lastBeep >= 3000) {
                    lastBeep = now
                    toneGen?.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 500)
                }
            }
        } else {
            badSince = 0L
            warnedThisEpisode = false
        }

        if (r.present) {
            tvPosture.text = r.message
            tvPosture.setTextColor(if (r.bad) Color.rgb(255, 138, 128) else Color.WHITE)
        }
    }

    private fun isWarning(now: Long) = badSince != 0L && now - badSince >= warnDelayMs

    private fun tick() {
        if (finishing) return
        val now = System.currentTimeMillis()
        val delta = (now - lastTick).coerceIn(0L, 5000L)
        lastTick = now

        val nowPresent = lastSeen > 0 && now - lastSeen < awayMs
        if (nowPresent) {
            studyMs += delta
            if (isWarning(now)) badMs += delta
        } else if (present) {
            // 방금 자리를 떠남: 마지막으로 보인 뒤에 더해진 시간은 빼기
            studyMs = (studyMs - (now - lastSeen)).coerceAtLeast(0L)
            badMs = badMs.coerceAtMost(studyMs)
        }
        present = nowPresent

        updateUi(now)

        val tl = timelapse
        if (tl != null && now - lastCapture >= timelapseIntervalMs) {
            lastCapture = now
            val status = when {
                !present -> "자리 비움"
                isWarning(now) -> "자세 주의"
                else -> "바른 자세"
            }
            captureLines = listOf(stampFormat.format(Date(now)), "공부 ${Fmt.hms(studyMs)} · $status")
            captureAlert = present && isWarning(now)
            captureRequested = true
        }
    }

    private fun updateUi(now: Long) {
        tvTimer.text = Fmt.hms(studyMs)
        when {
            present -> {
                tvStatus.text = "📚 공부 중 — 시간을 재고 있어요"
                tvStatus.setTextColor(Color.rgb(105, 240, 174))
            }
            lastSeen == 0L -> {
                tvStatus.text = "카메라 앞에 앉으면 측정이 시작돼요"
                tvStatus.setTextColor(Color.WHITE)
            }
            else -> {
                tvStatus.text = "자리 비움 — 측정 일시정지"
                tvStatus.setTextColor(Color.rgb(255, 213, 79))
                tvPosture.text = "자리로 돌아오면 다시 측정해요"
                tvPosture.setTextColor(Color.WHITE)
                overlay.update(null, 0, 0, false, false)
            }
        }

        val total = todayBeforeMs + studyMs
        if (goalMs > 0) {
            val pct = (total * 100 / goalMs).toInt().coerceIn(0, 100)
            goalBar.progress = pct
            tvGoal.text = "오늘 ${Fmt.duration(total)} / 목표 ${Fmt.duration(goalMs)} ($pct%)" +
                if (total >= goalMs) "  🎉 달성!" else ""
            if (!goalNotified && total >= goalMs) {
                goalNotified = true
                celebrate()
            }
        } else {
            tvGoal.text = "오늘 ${Fmt.duration(total)}"
        }

        tvWarning.visibility = if (present && isWarning(now)) View.VISIBLE else View.GONE
        timelapse?.let { tvTimelapse.text = "● 타임랩스 촬영 중 (${it.count}장)" }
    }

    private fun celebrate() {
        if (soundOn) toneGen?.startTone(ToneGenerator.TONE_PROP_ACK, 800)
        Toast.makeText(this, "🎉 오늘 목표 시간을 달성했어요!", Toast.LENGTH_LONG).show()
    }

    private fun calibrate() {
        val r = latestResult
        if (r == null || !r.present || !r.measured || !present) {
            Toast.makeText(this, "자세가 인식된 상태(초록 선이 보일 때)에서 눌러 주세요", Toast.LENGTH_LONG).show()
            return
        }
        val msg = evaluator.calibrate(r)
        badSince = 0L
        warnedThisEpisode = false
        AlertDialog.Builder(this)
            .setTitle("바른 자세 기준 저장")
            .setMessage("$msg\n\n이 기준보다 목이 더 나오거나 고개를 더 숙이면 경고음이 울려요.")
            .setPositiveButton("확인", null)
            .show()
    }

    // ---------------- 종료 ----------------

    private fun confirmStop() {
        if (finishing) return
        AlertDialog.Builder(this)
            .setTitle("공부를 마칠까요?")
            .setMessage("지금까지 ${Fmt.duration(studyMs)} 공부했어요.")
            .setPositiveButton("마치기") { _, _ -> finishSession() }
            .setNegativeButton("계속하기", null)
            .show()
    }

    private fun saveSession() {
        if (saved) return
        saved = true
        if (studyMs < 5_000L) return
        StudyRepository.add(
            this,
            StudySession(sessionStart, System.currentTimeMillis(), studyMs, badMs, warnings, prefs.goalMinutes)
        )
    }

    private fun finishSession() {
        if (finishing) return
        finishing = true
        handler.removeCallbacks(ticker)
        cameraProvider?.unbindAll()
        tvWarning.visibility = View.GONE
        saveSession()

        val tl = timelapse
        if (tl == null || tl.count == 0) {
            tl?.cleanup()
            showSummary(null, false)
            return
        }

        val pad = (24 * resources.displayMetrics.density).toInt()
        val tv = TextView(this).apply { text = "타임랩스 영상을 만드는 중…" }
        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100 }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            addView(tv)
            addView(bar)
        }
        val dlg = AlertDialog.Builder(this).setTitle("잠시만 기다려 주세요").setView(box).setCancelable(false).show()

        lifecycleScope.launch {
            val uri = withContext(Dispatchers.Default) {
                cameraExecutor.shutdown()
                try { cameraExecutor.awaitTermination(3, TimeUnit.SECONDS) } catch (e: Exception) {}
                try {
                    tl.export(FPS) { done, total ->
                        runOnUiThread {
                            tv.text = "타임랩스 영상을 만드는 중… $done / $total"
                            bar.progress = done * 100 / total
                        }
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "export failed", e)
                    null
                } finally {
                    tl.cleanup()
                }
            }
            dlg.dismiss()
            showSummary(uri, true)
        }
    }

    private fun showSummary(uri: Uri?, hadTimelapse: Boolean) {
        val goodPct = if (studyMs > 0) (100 - badMs * 100 / studyMs).toInt().coerceIn(0, 100) else 100
        val total = todayBeforeMs + studyMs
        val msg = buildString {
            appendLine("이번 공부 시간: ${Fmt.duration(studyMs)}")
            appendLine("오늘 총 공부: ${Fmt.duration(total)}")
            if (goalMs > 0) {
                appendLine(
                    if (total >= goalMs) "오늘 목표: 달성 🎉"
                    else "오늘 목표까지: ${Fmt.duration(goalMs - total)} 남음"
                )
            }
            appendLine("바른 자세 비율: $goodPct%")
            appendLine("자세 경고: ${warnings}회")
            if (hadTimelapse) {
                append(
                    if (uri != null) "\n타임랩스 영상이 갤러리(Movies/StudyMate)에 저장됐어요."
                    else "\n타임랩스 영상을 만들지 못했어요."
                )
            }
        }
        val b = AlertDialog.Builder(this)
            .setTitle("공부 기록")
            .setMessage(msg)
            .setCancelable(false)
            .setPositiveButton("확인") { _, _ -> finish() }
        if (uri != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            b.setNeutralButton("영상 보기") { _, _ ->
                try {
                    startActivity(
                        Intent(Intent.ACTION_VIEW)
                            .setDataAndType(uri, "video/mp4")
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    )
                } catch (e: Exception) {
                    Toast.makeText(this, "갤러리 앱에서 Movies/StudyMate 폴더를 열어 주세요", Toast.LENGTH_LONG).show()
                }
                finish()
            }
        }
        b.show()
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(ticker)
        if (!finishing) {
            finishing = true
            saveSession()
            timelapse?.cleanup()
        }
        try { detector.close() } catch (e: Exception) {}
        toneGen?.release()
        toneGen = null
        cameraExecutor.shutdown()
    }

    companion object {
        private const val TAG = "StudyActivity"
        /** 타임랩스 영상 속도: 초당 10장 (10초 간격 촬영이면 1시간 → 36초 영상) */
        private const val FPS = 10
    }
}
