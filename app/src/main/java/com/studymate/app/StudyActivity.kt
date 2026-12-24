package com.studymate.app

import android.content.Context
import android.animation.ObjectAnimator
import android.content.Intent
import android.content.res.ColorStateList
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.hardware.display.DisplayManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.util.Size
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.annotation.OptIn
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
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.progressindicator.LinearProgressIndicator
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
    private lateinit var displayManager: DisplayManager
    private var cameraProvider: ProcessCameraProvider? = null
    private var preview: Preview? = null
    private var analysis: ImageAnalysis? = null
    private var toneGen: ToneGenerator? = null
    private val handler = Handler(Looper.getMainLooper())

    private lateinit var previewView: PreviewView
    private lateinit var overlay: PoseOverlayView
    private lateinit var coverView: View
    private lateinit var tvStatus: TextView
    private lateinit var tvTimer: TextView
    private lateinit var tvGoal: TextView
    private lateinit var goalBar: LinearProgressIndicator
    private lateinit var tvPosture: TextView
    private lateinit var warningCard: View
    private lateinit var warningBorder: View
    private lateinit var tvTimelapse: TextView
    private lateinit var centerDim: View
    private lateinit var centerCard: View
    private lateinit var imgCenter: ImageView
    private lateinit var tvCountNum: TextView
    private lateinit var tvCenter: TextView
    private lateinit var statusDot: View
    private lateinit var confetti: ConfettiView
    private var warningAnim: ObjectAnimator? = null
    private var warningShown = false
    private var lastGoalPct = -1
    private lateinit var btnCover: MaterialButton
    private lateinit var btnCalibrate: Button

    // 설정값
    private var mode = PostureMode.SIDE
    private var useFrontCamera = true
    private var graceMs = 3_000L
    private var warnDelayMs = 5_000L
    private var countdownSec = 3
    private var soundOn = true
    private var goalMs = 0L
    private var coverOn = false

    // 측정 상태 (메인 스레드에서만 변경)
    @Volatile private var running = false
    private var postureOn = false

    // 잠시 멈춤 (설명 듣기, 간식 등)
    private var paused = false
    private var pauseStart = 0L
    private var breakMs = 0L
    private lateinit var btnPause: MaterialButton
    private var sessionStart = 0L
    private var studyMs = 0L
    private var badMs = 0L
    private var warnings = 0
    private var lastSeen = 0L
    private var present = false
    private var badSince = 0L
    private var warnedThisEpisode = false
    private var lastBeep = 0L
    private var todayBeforeMs = 0L
    private var goalNotified = false

    // 카운트다운 (시작 / 기준 잡기)
    private var countdownPurpose = CD_NONE
    private var countdownEnd = 0L
    private var lastCountdownShown = -1

    // 기준 잡기: 2초 동안 여러 번 재서 평균
    private var calibrating = false
    private var calibUntil = 0L
    private val calibSamples = mutableListOf<PostureResult>()

    // 타임랩스
    private var timelapse: TimelapseRecorder? = null
    private var timelapseIntervalMs = 5_000L
    private var lastCapture = 0L
    @Volatile private var captureRequested = false
    @Volatile private var captureLines: List<String> = emptyList()
    @Volatile private var captureAlert = false

    @Volatile private var finishing = false
    private var saved = false

    private val stampFormat = SimpleDateFormat("yyyy.MM.dd (E) HH:mm:ss", Locale.KOREA)
    private val hideCenter = Runnable {
        centerCard.visibility = View.GONE
        centerDim.visibility = View.GONE
    }

    private val ticker = object : Runnable {
        override fun run() {
            tick()
            if (!finishing) handler.postDelayed(this, 200)
        }
    }

    /** 화면이 돌아가면 카메라 방향도 맞춰 줌 (가로·세로·뒤집힘 모두) */
    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) {}
        override fun onDisplayRemoved(displayId: Int) {}
        override fun onDisplayChanged(displayId: Int) {
            val rotation = previewView.display?.rotation ?: return
            preview?.targetRotation = rotation
            analysis?.targetRotation = rotation
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        // 기기 자동 회전 설정을 따름 (가로·세로 모두)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_USER
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_study)

        previewView = findViewById(R.id.previewView)
        previewView.implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        overlay = findViewById(R.id.overlay)
        coverView = findViewById(R.id.coverView)
        tvStatus = findViewById(R.id.tvStatus)
        tvTimer = findViewById(R.id.tvTimer)
        tvGoal = findViewById(R.id.tvGoal)
        goalBar = findViewById(R.id.goalBar)
        tvPosture = findViewById(R.id.tvPosture)
        warningCard = findViewById(R.id.warningCard)
        warningBorder = findViewById(R.id.warningBorder)
        tvTimelapse = findViewById(R.id.tvTimelapse)
        centerDim = findViewById(R.id.centerDim)
        centerCard = findViewById(R.id.centerCard)
        imgCenter = findViewById(R.id.imgCenter)
        tvCountNum = findViewById(R.id.tvCountNum)
        tvCenter = findViewById(R.id.tvCenter)
        statusDot = findViewById(R.id.statusDot)
        confetti = findViewById(R.id.confetti)
        btnCover = findViewById(R.id.btnCover)
        btnCalibrate = findViewById(R.id.btnCalibrate)
        btnPause = findViewById(R.id.btnPause)

        mode = prefs.mode
        postureOn = prefs.postureEnabled
        useFrontCamera = prefs.useFrontCamera
        graceMs = prefs.graceSeconds * 1000L
        warnDelayMs = prefs.warnDelaySeconds * 1000L
        countdownSec = prefs.countdownSeconds
        soundOn = prefs.soundOn
        goalMs = prefs.goalMinutes * 60_000L
        coverOn = prefs.coverScreen
        timelapseIntervalMs = prefs.timelapseInterval.coerceAtLeast(1) * 1000L

        evaluator = PoseEvaluator(prefs)
        detector = PoseDetection.getClient(
            PoseDetectorOptions.Builder()
                .setDetectorMode(PoseDetectorOptions.STREAM_MODE)
                .build()
        )
        cameraExecutor = Executors.newSingleThreadExecutor()
        toneGen = try { ToneGenerator(AudioManager.STREAM_ALARM, 90) } catch (e: Exception) { null }

        btnCover.setOnClickListener {
            coverOn = !coverOn
            prefs.coverScreen = coverOn
            applyToggles()
        }
        findViewById<View>(R.id.btnDisplay).setOnClickListener {
            DisplayOptions.show(this, prefs, onCalibrate = { requestCalibrate() }) { applyToggles() }
        }
        findViewById<Button>(R.id.btnStop).setOnClickListener { confirmStop() }
        btnCalibrate.setOnClickListener { requestCalibrate() }
        btnPause.setOnClickListener { togglePause() }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { confirmStop() }
        })
        applyToggles()

        tvStatus.text = "${PostureMode.label(mode)} 모드 · 준비 중"
        showPostureText(
            if (!postureOn) "얼굴과 어깨가 카메라에 보이게 놓아 주세요"
            else when (mode) {
                PostureMode.FRONT -> "얼굴과 양쪽 어깨가 보이게 놓아 주세요"
                PostureMode.DIAG -> "45도 비스듬히, 귀·어깨·코가 보이게 놓아 주세요"
                else -> "옆에서 귀·어깨·코가 보이게 놓아 주세요"
            },
            false
        )

        displayManager = getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        displayManager.registerDisplayListener(displayListener, handler)

        startCamera()
        startCountdown(CD_START, countdownSec)
        handler.post(ticker)
    }

    // ---------------- 화면 가리기 / 자세선 ----------------

    /** 화면 가리기와 '공부 화면에 보일 것' 설정을 화면에 반영 */
    private fun applyToggles() {
        coverView.visibility = if (coverOn) View.VISIBLE else View.GONE
        btnCover.text = if (coverOn) "화면 보이기" else "화면 가리기"
        btnCover.setIconResource(if (coverOn) R.drawable.ic_eye else R.drawable.ic_eye_off)
        fun vis(on: Boolean) = if (on) View.VISIBLE else View.GONE
        overlay.visibility = if (postureOn && prefs.showGuide) View.VISIBLE else View.INVISIBLE
        tvTimer.visibility = vis(prefs.showTimer)
        tvGoal.visibility = vis(prefs.showGoal)
        goalBar.visibility = vis(prefs.showGoal)
        tvTimelapse.visibility = vis(timelapse != null && prefs.showShotCount)
        btnCalibrate.visibility = vis(postureOn && prefs.showCalibrateButton)
        if (!postureOn || !prefs.showPostureInfo) tvPosture.visibility = View.GONE
        if (!prefs.showWarningCard && warningShown) {
            warningAnim?.cancel()
            warningAnim = null
            warningCard.visibility = View.GONE
            warningBorder.visibility = View.GONE
        }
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

            val rotation = previewView.display?.rotation ?: windowManager.defaultDisplay.rotation
            val pv = Preview.Builder()
                .setResolutionSelector(selector)
                .setTargetRotation(rotation)
                .build()
            pv.setSurfaceProvider(previewView.surfaceProvider)

            val an = ImageAnalysis.Builder()
                .setResolutionSelector(selector)
                .setTargetRotation(rotation)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
            an.setAnalyzer(cameraExecutor) { analyze(it) }
            preview = pv
            analysis = an

            var camSel = if (useFrontCamera) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
            try {
                if (!provider.hasCamera(camSel)) {
                    useFrontCamera = !useFrontCamera
                    camSel = if (useFrontCamera) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
                }
                provider.unbindAll()
                provider.bindToLifecycle(this, camSel, pv, an)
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

    // ---------------- 카운트다운 ----------------

    private fun startCountdown(purpose: Int, seconds: Int) {
        if (seconds <= 0) {
            onCountdownDone(purpose, System.currentTimeMillis())
            return
        }
        countdownPurpose = purpose
        countdownEnd = System.currentTimeMillis() + seconds * 1000L
        lastCountdownShown = -1
        badSince = 0L
        warnedThisEpisode = false
    }

    private fun onCountdownDone(purpose: Int, now: Long) {
        countdownPurpose = CD_NONE
        lastCountdownShown = -1
        if (purpose == CD_START) startMeasuring(now) else beginCalibration(now)
    }

    /** 가운데 안내 카드 (카운트다운 숫자·그림·문구) */
    private fun showCenter(
        text: String,
        autoHideMs: Long = 0L,
        image: Int? = null,
        number: String? = null,
        dim: Boolean = false
    ) {
        handler.removeCallbacks(hideCenter)
        val wasHidden = centerCard.visibility != View.VISIBLE
        tvCenter.text = text
        if (image != null) {
            imgCenter.setImageResource(image)
            imgCenter.visibility = View.VISIBLE
        } else {
            imgCenter.visibility = View.GONE
        }
        if (number != null) {
            tvCountNum.text = number
            tvCountNum.visibility = View.VISIBLE
            Anim.pop(tvCountNum)
        } else {
            tvCountNum.visibility = View.GONE
        }
        centerDim.visibility = if (dim) View.VISIBLE else View.GONE
        centerCard.visibility = View.VISIBLE
        if (wasHidden) Anim.pop(centerCard)
        if (autoHideMs > 0) handler.postDelayed(hideCenter, autoHideMs)
    }

    private fun modeImage() = if (!postureOn) R.drawable.img_hero else when (mode) {
        PostureMode.FRONT -> R.drawable.img_mode_front
        PostureMode.DIAG -> R.drawable.img_mode_diag
        else -> R.drawable.img_mode_side
    }

    private fun startMeasuring(now: Long) {
        running = true
        sessionStart = now
        todayBeforeMs = StudyRepository.totalForDay(this, StudyRepository.dayKey(now))
        goalNotified = goalMs > 0 && todayBeforeMs >= goalMs
        if (prefs.timelapseOn) {
            timelapse = TimelapseRecorder(this, sessionStart)
            tvTimelapse.visibility = if (prefs.showShotCount) View.VISIBLE else View.GONE
            lastCapture = now - timelapseIntervalMs + 1000 // 첫 장은 1초 뒤
        }
        if (soundOn) toneGen?.startTone(ToneGenerator.TONE_PROP_ACK, 300)
        showCenter("측정을 시작해요!\n카메라 앞에 있는 동안만 시간이 흘러요", 2200)
    }

    // ---------------- 기준 잡기 ----------------

    /** 잠시 멈춤 ↔ 다시 시작. 멈춘 동안은 시간·촬영·자세 경고를 모두 멈춤 */
    private fun togglePause() {
        if (!running || finishing) return
        val now = System.currentTimeMillis()
        paused = !paused
        lastSeen = 0L
        badSince = 0L
        warnedThisEpisode = false
        setWarning(false)
        if (paused) {
            pauseStart = now
            btnPause.text = "다시 시작"
            btnPause.setIconResource(R.drawable.ic_play)
            if (soundOn) toneGen?.startTone(ToneGenerator.TONE_PROP_BEEP2, 200)
            showCenter("잠시 멈췄어요\n'다시 시작'을 누르면 이어서 재요", 2200, image = R.drawable.img_cover)
        } else {
            breakMs += now - pauseStart
            btnPause.text = "잠시 멈춤"
            btnPause.setIconResource(R.drawable.ic_pause)
            if (soundOn) toneGen?.startTone(ToneGenerator.TONE_PROP_ACK, 250)
            showCenter("다시 시작해요!", 1500)
        }
        updateUi(now)
    }

    private fun requestCalibrate() {
        if (!postureOn || paused) return
        if (countdownPurpose != CD_NONE || calibrating || finishing) return
        startCountdown(CD_CALIB, maxOf(3, countdownSec))
    }

    private fun beginCalibration(now: Long) {
        calibrating = true
        calibUntil = now + 2000
        calibSamples.clear()
        showCenter("재는 중이에요\n그대로 있어 주세요", image = R.drawable.img_posture_good, dim = true)
    }

    private fun finishCalibration() {
        calibrating = false
        val samples = calibSamples.toList()
        calibSamples.clear()
        if (samples.size < 3) {
            if (soundOn) toneGen?.startTone(ToneGenerator.TONE_PROP_NACK, 400)
            showCenter("자세를 인식하지 못했어요\n카메라 위치를 확인하고 다시 눌러 주세요", 3500, image = modeImage())
            return
        }
        val v1 = samples.map { it.value1 }.average().toFloat()
        val withV2 = samples.filter { it.hasValue2 }
        val v2 = if (withV2.isNotEmpty()) withV2.map { it.value2 }.average().toFloat() else null
        val msg = evaluator.calibrate(v1, v2)
        badSince = 0L
        warnedThisEpisode = false
        if (soundOn) toneGen?.startTone(ToneGenerator.TONE_PROP_ACK, 400)
        showCenter("기준을 저장했어요\n$msg", 4000, image = R.drawable.img_posture_good)
    }

    // ---------------- 판단 ----------------

    private fun warningPaused() = countdownPurpose == CD_CALIB || calibrating

    private fun onPose(pose: Pose, r: PostureResult, w: Int, h: Int) {
        if (finishing) return
        val now = System.currentTimeMillis()
        overlay.update(if (r.present) pose else null, w, h, useFrontCamera, r.bad)
        if (calibrating && r.present && r.measured) calibSamples.add(r)

        if (running && !paused && r.present) {
            // 사람이 연속으로 보인 시간만 더함 → 안 보이면 즉시 멈춤
            if (lastSeen > 0) {
                val gap = now - lastSeen
                if (gap > 0 && gap < graceMs) {
                    studyMs += gap
                    if (isWarning(now)) badMs += gap
                }
            }
            lastSeen = now
        }

        if (postureOn && running && !paused && r.present && r.bad && !warningPaused()) {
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

        if (r.present && !postureOn) {
            tvPosture.visibility = View.GONE
        } else if (r.present) {
            when {
                // 자세 수치를 켠 경우: 각도까지 모두 표시
                prefs.showPostureInfo -> showPostureText(r.message, r.bad)
                // 수치는 꺼도 '카메라를 옮겨 주세요' 같은 꼭 필요한 안내는 표시
                !r.measured -> showPostureText(r.message, false)
                else -> tvPosture.visibility = View.GONE
            }
        }
    }

    private fun showPostureText(text: String, bad: Boolean) {
        tvPosture.text = text
        tvPosture.setTextColor(postureColor(bad))
        tvPosture.visibility = View.VISIBLE
    }

    private fun postureColor(bad: Boolean) =
        ContextCompat.getColor(this, if (bad) R.color.rausch_dark else R.color.ink)

    private fun setStatus(text: String, colorRes: Int) {
        tvStatus.text = text
        statusDot.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this, colorRes))
    }

    /** 경고 카드·테두리를 애니메이션과 함께 켜고 끄기 */
    private fun setWarning(on: Boolean) {
        if (on == warningShown) return
        warningShown = on
        if (on && prefs.showWarningCard) {
            warningCard.visibility = View.VISIBLE
            warningBorder.visibility = View.VISIBLE
            Anim.pop(warningCard)
            Anim.shake(warningCard)
            warningAnim?.cancel()
            warningAnim = Anim.pulse(warningBorder)
        } else {
            warningAnim?.cancel()
            warningAnim = null
            warningCard.visibility = View.GONE
            warningBorder.visibility = View.GONE
        }
    }

    private fun isWarning(now: Long) = badSince != 0L && now - badSince >= warnDelayMs

    private fun tick() {
        if (finishing) return
        val now = System.currentTimeMillis()

        if (countdownPurpose != CD_NONE) {
            val remain = ((countdownEnd - now + 999) / 1000).toInt()
            if (remain > 0) {
                if (remain != lastCountdownShown) {
                    lastCountdownShown = remain
                    if (soundOn) toneGen?.startTone(ToneGenerator.TONE_PROP_BEEP, 120)
                    if (countdownPurpose == CD_START) {
                        showCenter(
                            "자리를 잡아 주세요\n${remain}초 뒤 측정을 시작합니다",
                            image = modeImage(), number = "$remain", dim = true
                        )
                    } else {
                        showCenter(
                            "바른 자세로 앉아 주세요\n${remain}초 뒤 기준을 잡습니다",
                            image = R.drawable.img_posture_good, number = "$remain", dim = true
                        )
                    }
                }
            } else {
                onCountdownDone(countdownPurpose, now)
            }
        }
        if (calibrating && now >= calibUntil) finishCalibration()

        val wasPresent = present
        present = running && !paused && lastSeen > 0 && now - lastSeen < graceMs
        if (wasPresent && !present) {
            badSince = 0L
            warnedThisEpisode = false
        }

        updateUi(now)

        val tl = timelapse
        if (tl != null && running && !paused && present && now - lastCapture >= timelapseIntervalMs) {
            lastCapture = now
            val status = if (!postureOn) "공부 중" else if (isWarning(now)) "자세 주의" else "바른 자세"
            captureLines = listOf(stampFormat.format(Date(now)), "공부 ${Fmt.hms(studyMs)} · $status")
            captureAlert = isWarning(now)
            captureRequested = true
        }
    }

    private fun updateUi(now: Long) {
        tvTimer.text = Fmt.hms(studyMs)
        when {
            !running -> setStatus("준비 중", R.color.ink_tertiary)
            paused -> setStatus("잠시 멈춤 · 시간 멈춤", R.color.amber)
            present -> setStatus("공부 중", R.color.success)
            lastSeen == 0L -> setStatus("카메라 앞에 앉으면 시작돼요", R.color.ink_tertiary)
            else -> {
                setStatus("자리 비움 · 시간 멈춤", R.color.amber)
                if (postureOn && prefs.showPostureInfo) showPostureText("자리로 돌아오면 다시 측정해요", false)
                else tvPosture.visibility = View.GONE
                overlay.update(null, 0, 0, false, false)
            }
        }

        val total = todayBeforeMs + studyMs
        if (goalMs > 0) {
            val pct = (total * 100 / goalMs).toInt().coerceIn(0, 100)
            if (pct != lastGoalPct) {
                goalBar.setProgressCompat(pct, lastGoalPct >= 0)
                lastGoalPct = pct
            }
            tvGoal.text = "오늘 ${Fmt.duration(total)} / 목표 ${Fmt.duration(goalMs)} ($pct%)" +
                if (total >= goalMs) "  🎉 달성!" else ""
            if (running && !goalNotified && total >= goalMs) {
                goalNotified = true
                if (soundOn) toneGen?.startTone(ToneGenerator.TONE_PROP_ACK, 800)
                confetti.burst()
                showCenter("오늘 목표 시간을 달성했어요!", 3500, image = R.drawable.img_goal)
            }
        } else {
            tvGoal.text = "오늘 ${Fmt.duration(total)}"
        }

        setWarning(present && isWarning(now))
        timelapse?.let { tvTimelapse.text = "● 촬영 ${it.count}장" }
    }

    // ---------------- 종료 ----------------

    private fun confirmStop() {
        if (finishing) return
        if (!running) {
            finish()
            return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("공부를 마칠까요?")
            .setMessage("지금까지 ${Fmt.duration(studyMs)} 공부했어요.")
            .setPositiveButton("마치기") { _, _ -> finishSession() }
            .setNegativeButton("계속하기", null)
            .show()
    }

    private fun saveSession(videoUri: Uri?) {
        if (saved) return
        saved = true
        if (studyMs < 5_000L && videoUri == null) return
        StudyRepository.add(
            this,
            StudySession(
                start = sessionStart,
                end = System.currentTimeMillis(),
                studyMs = studyMs,
                badMs = badMs,
                warnings = warnings,
                goalMin = prefs.goalMinutes,
                videoUri = videoUri?.toString(),
                mode = mode,
                breakMs = breakMs + if (paused) System.currentTimeMillis() - pauseStart else 0L
            )
        )
    }

    private fun finishSession() {
        if (finishing) return
        finishing = true
        handler.removeCallbacks(ticker)
        cameraProvider?.unbindAll()
        setWarning(false)
        centerCard.visibility = View.GONE
        centerDim.visibility = View.GONE

        val tl = timelapse
        if (tl == null || tl.count == 0) {
            tl?.cleanup()
            saveSession(null)
            showSummary(null, false)
            return
        }

        val pad = (24 * resources.displayMetrics.density).toInt()
        val tv = TextView(this).apply { text = "타임랩스 영상을 만드는 중…" }
        val bar = LinearProgressIndicator(this).apply {
            max = 100
            setIndicatorColor(ContextCompat.getColor(this@StudyActivity, R.color.rausch))
            trackCornerRadius = (3 * resources.displayMetrics.density).toInt()
            setPadding(0, pad / 2, 0, 0)
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            addView(tv)
            addView(bar)
        }
        val dlg = MaterialAlertDialogBuilder(this).setTitle("타임랩스 만드는 중").setView(box).setCancelable(false).show()

        lifecycleScope.launch {
            val uri = withContext(Dispatchers.Default) {
                cameraExecutor.shutdown()
                try { cameraExecutor.awaitTermination(3, TimeUnit.SECONDS) } catch (e: Exception) {}
                try {
                    tl.export(FPS) { done, total ->
                        runOnUiThread {
                            tv.text = "타임랩스 영상을 만드는 중… $done / $total"
                            bar.setProgressCompat(done * 100 / total, true)
                        }
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "export failed", e)
                    null
                } finally {
                    tl.cleanup()
                }
            }
            saveSession(uri)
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
            val rest = breakMs + if (paused) System.currentTimeMillis() - pauseStart else 0L
            if (rest >= 60_000L) appendLine("쉬는 시간: ${Fmt.duration(rest)}")
            if (postureOn) {
                appendLine("바른 자세 비율: $goodPct%")
                appendLine("자세 경고: ${warnings}회")
            }
            if (hadTimelapse) {
                append(
                    if (uri != null) "\n타임랩스 영상이 갤러리(Movies/StudyMate)에 저장됐어요.\n첫 화면 '최근 기록'에서 눌러서 다시 볼 수 있어요."
                    else "\n타임랩스 영상을 만들지 못했어요."
                )
            }
        }
        val achieved = goalMs > 0 && total >= goalMs
        val pad = (20 * resources.displayMetrics.density).toInt()
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad + pad / 4, pad / 2, pad + pad / 4, 0)
            addView(ImageView(this@StudyActivity).apply {
                setImageResource(if (achieved) R.drawable.img_goal else R.drawable.img_hero)
                scaleType = ImageView.ScaleType.FIT_CENTER
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, (130 * resources.displayMetrics.density).toInt()
                )
            })
            addView(TextView(this@StudyActivity).apply {
                text = msg
                textSize = 15f
                setLineSpacing(0f, 1.25f)
                setTextColor(ContextCompat.getColor(this@StudyActivity, R.color.ink))
                setPadding(0, pad / 2, 0, 0)
            })
        }
        if (achieved) confetti.burst()
        val b = MaterialAlertDialogBuilder(this)
            .setTitle(if (achieved) "오늘 목표 달성!" else "수고했어요!")
            .setView(content)
            .setCancelable(false)
            .setPositiveButton("확인") { _, _ -> finish() }
        if (uri != null) {
            b.setNeutralButton("영상 보기") { _, _ ->
                startActivity(
                    Intent(this, VideoActivity::class.java)
                        .setData(uri)
                        .putExtra(VideoActivity.EXTRA_TITLE, "방금 공부한 모습")
                )
                finish()
            }
        }
        b.show()
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacksAndMessages(null)
        try { displayManager.unregisterDisplayListener(displayListener) } catch (e: Exception) {}
        if (!finishing) {
            finishing = true
            if (running) saveSession(null)
            timelapse?.cleanup()
        }
        try { detector.close() } catch (e: Exception) {}
        toneGen?.release()
        toneGen = null
        cameraExecutor.shutdown()
    }

    companion object {
        private const val TAG = "StudyActivity"
        /** 타임랩스 영상 속도: 초당 10장 (5초 간격이면 1시간 → 72초 영상) */
        private const val FPS = 10
        private const val CD_NONE = 0
        private const val CD_START = 1
        private const val CD_CALIB = 2
    }
}
