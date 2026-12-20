package com.studytimer.app

import android.Manifest
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.media.RingtoneManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Size
import android.view.WindowManager
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.progressindicator.LinearProgressIndicator
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class MainActivity : AppCompatActivity() {

    companion object {
        private const val ABSENCE_GRACE_MS = 4000L
        private const val PREFS = "study_timer"
        private const val KEY_GOAL = "goal_minutes"
        private const val KEY_INTERVAL = "interval_sec"
        private const val MIN_GOAL = 10
        private const val MAX_GOAL = 600
        private const val GOAL_STEP = 10
        private const val MIN_INTERVAL = 5
        private const val MAX_INTERVAL = 10
    }

    // ---- views ----
    private lateinit var previewView: PreviewView
    private lateinit var statusBadge: TextView
    private lateinit var frameBadge: TextView
    private lateinit var timerText: TextView
    private lateinit var goalInfoText: TextView
    private lateinit var progress: LinearProgressIndicator
    private lateinit var goalValueText: TextView
    private lateinit var intervalText: TextView
    private lateinit var btnStart: MaterialButton
    private lateinit var btnSwitch: MaterialButton
    private lateinit var hintText: TextView

    // ---- settings ----
    private var goalMinutes = 60
    private var intervalSec = 5

    // ---- session state ----
    private var sessionActive = false
    private var saving = false
    private var accumulatedMs = 0L
    private var presentSince = 0L
    private var lastSeenAt = 0L
    private var isPresent = false
    private var goalReached = false
    private var lastCaptureAt = 0L
    private var frameCount = 0
    private val frameFiles = mutableListOf<File>()
    private val captureWanted = AtomicBoolean(false)
    private lateinit var frameDir: File

    // ---- camera ----
    private var cameraProvider: ProcessCameraProvider? = null
    private var analysisUseCase: ImageAnalysis? = null
    private var analyzer: PoseAnalyzer? = null
    private var cameraExecutor: ExecutorService? = null
    private var lensFacing = CameraSelector.LENS_FACING_FRONT

    private val handler = Handler(Looper.getMainLooper())

    private val ticker = object : Runnable {
        override fun run() {
            if (!sessionActive) return
            val now = SystemClock.elapsedRealtime()

            // 약 4초 넘게 사람이 안 보이면 자리 비움 → 일시정지
            if (isPresent && now - lastSeenAt > ABSENCE_GRACE_MS) {
                accumulatedMs += (lastSeenAt - presentSince).coerceAtLeast(0L)
                presentSince = 0L
                isPresent = false
                setStatus("자리 비움 · 일시정지", R.color.statusPause)
            }

            if (isPresent) {
                val elapsed = elapsedNow(now)
                val goalMs = goalMinutes * 60_000L
                if (!goalReached && elapsed >= goalMs) {
                    goalReached = true
                    setStatus("목표 달성!", R.color.statusDone)
                    notifyGoal()
                }
                // 측정 중일 때만 설정 주기마다 장면 캡처 요청
                if (now - lastCaptureAt >= intervalSec * 1000L) {
                    lastCaptureAt = now
                    captureWanted.set(true)
                }
            }

            updateTimerUi(now)
            handler.postDelayed(this, 200)
        }
    }

    private val cameraPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) startSession() else toast("카메라 권한이 있어야 측정할 수 있습니다.")
        }

    private var pendingSaveFrames: List<File>? = null
    private val storagePermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val frames = pendingSaveFrames
            pendingSaveFrames = null
            if (granted && frames != null) {
                beginEncode(frames)
            } else {
                toast("영상 저장 권한이 필요합니다.")
                resetSessionState()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        frameDir = File(cacheDir, "timelapse")

        val root = findViewById<android.view.View>(R.id.root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        previewView = findViewById(R.id.previewView)
        statusBadge = findViewById(R.id.statusBadge)
        frameBadge = findViewById(R.id.frameBadge)
        timerText = findViewById(R.id.timerText)
        goalInfoText = findViewById(R.id.goalInfoText)
        progress = findViewById(R.id.progress)
        goalValueText = findViewById(R.id.goalValueText)
        intervalText = findViewById(R.id.intervalText)
        btnStart = findViewById(R.id.btnStart)
        btnSwitch = findViewById(R.id.btnSwitch)
        hintText = findViewById(R.id.hintText)

        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        goalMinutes = prefs.getInt(KEY_GOAL, 60).coerceIn(MIN_GOAL, MAX_GOAL)
        intervalSec = prefs.getInt(KEY_INTERVAL, 5).coerceIn(MIN_INTERVAL, MAX_INTERVAL)

        btnStart.setOnClickListener {
            if (saving) return@setOnClickListener
            if (sessionActive) stopSessionAndSave() else ensureCameraAndStart()
        }
        btnSwitch.setOnClickListener {
            if (saving) return@setOnClickListener
            switchCamera()
        }

        findViewById<MaterialButton>(R.id.btnMinus10).setOnClickListener {
            setGoalMinutes(goalMinutes - GOAL_STEP)
        }
        findViewById<MaterialButton>(R.id.btnPlus10).setOnClickListener {
            setGoalMinutes(goalMinutes + GOAL_STEP)
        }
        findViewById<MaterialButton>(R.id.btnPreset30).setOnClickListener { setGoalMinutes(30) }
        findViewById<MaterialButton>(R.id.btnPreset60).setOnClickListener { setGoalMinutes(60) }
        findViewById<MaterialButton>(R.id.btnPreset120).setOnClickListener { setGoalMinutes(120) }
        findViewById<MaterialButton>(R.id.btnPreset180).setOnClickListener { setGoalMinutes(180) }

        findViewById<MaterialButton>(R.id.btnIntervalMinus).setOnClickListener {
            setInterval(intervalSec - 1)
        }
        findViewById<MaterialButton>(R.id.btnIntervalPlus).setOnClickListener {
            setInterval(intervalSec + 1)
        }

        updateGoalUi()
        updateIntervalUi()
        updateCameraUi()
        updateButtons()
        updateFramesUi()
        updateTimerUi(SystemClock.elapsedRealtime())
        setStatus("대기 중", R.color.statusIdle)
    }

    // ------------------------------------------------------------------ settings

    private fun setGoalMinutes(minutes: Int) {
        goalMinutes = minutes.coerceIn(MIN_GOAL, MAX_GOAL)
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putInt(KEY_GOAL, goalMinutes).apply()
        if (sessionActive) {
            // 목표를 바꾸면 달성 알림을 다시 계산
            goalReached = elapsedNow(SystemClock.elapsedRealtime()) >= goalMinutes * 60_000L
            if (goalReached) setStatus("목표 달성!", R.color.statusDone)
            else if (isPresent) setStatus("공부 중", R.color.statusStudy)
        }
        updateGoalUi()
        updateTimerUi(SystemClock.elapsedRealtime())
    }

    private fun setInterval(sec: Int) {
        intervalSec = sec.coerceIn(MIN_INTERVAL, MAX_INTERVAL)
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putInt(KEY_INTERVAL, intervalSec).apply()
        updateIntervalUi()
        updateFramesUi()
    }

    private fun updateGoalUi() {
        goalValueText.text = formatGoal(goalMinutes)
        progress.max = 1000
    }

    private fun updateIntervalUi() {
        intervalText.text = "${intervalSec}초"
    }

    private fun updateFramesUi() {
        frameBadge.text = "장면 ${frameCount}장 · 촬영 주기 ${intervalSec}초"
    }

    private fun updateCameraUi() {
        btnSwitch.text = if (lensFacing == CameraSelector.LENS_FACING_FRONT) "전면 카메라" else "후면 카메라"
    }

    private fun updateButtons() {
        btnStart.isEnabled = !saving
        btnSwitch.isEnabled = !saving
        btnStart.text = when {
            saving -> "영상 저장 중…"
            sessionActive -> "공부 종료 및 영상 저장"
            else -> "측정 시작"
        }
    }

    // ------------------------------------------------------------------ timer

    private fun elapsedNow(now: Long): Long {
        return accumulatedMs + if (isPresent && presentSince > 0L) (now - presentSince).coerceAtLeast(0L) else 0L
    }

    private fun updateTimerUi(now: Long) {
        val elapsed = elapsedNow(now)
        val goalMs = goalMinutes * 60_000L
        timerText.text = formatHms(elapsed)
        val remaining = (goalMs - elapsed).coerceAtLeast(0L)
        goalInfoText.text = when {
            goalReached && sessionActive -> "목표 달성! 🎉 · 계속 측정 중"
            else -> "목표 ${formatGoal(goalMinutes)} · 남은 시간 ${formatHms(remaining)}"
        }
        progress.progress = ((elapsed.toFloat() / goalMs) * 1000f).toInt().coerceIn(0, 1000)
    }

    private fun formatHms(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val h = totalSec / 3600
        val m = (totalSec % 3600) / 60
        val s = totalSec % 60
        return String.format(Locale.US, "%02d:%02d:%02d", h, m, s)
    }

    private fun formatGoal(minutes: Int): String {
        val h = minutes / 60
        val m = minutes % 60
        return when {
            h == 0 -> "${m}분"
            m == 0 -> "${h}시간"
            else -> "${h}시간 ${m}분"
        }
    }

    private fun setStatus(text: String, colorRes: Int) {
        statusBadge.text = text
        statusBadge.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this, colorRes))
    }

    private fun notifyGoal() {
        try {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            RingtoneManager.getRingtone(this, uri)?.play()
        } catch (_: Exception) {
        }
        try {
            val effect = VibrationEffect.createOneShot(600, VibrationEffect.DEFAULT_AMPLITUDE)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = getSystemService(VibratorManager::class.java)
                vm?.defaultVibrator?.vibrate(effect)
            } else {
                @Suppress("DEPRECATION")
                val v = getSystemService(Vibrator::class.java)
                v?.vibrate(effect)
            }
        } catch (_: Exception) {
        }
        toast("목표 공부 시간을 달성했습니다! 🎉")
    }

    // ------------------------------------------------------------------ session

    private fun ensureCameraAndStart() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
            == PackageManager.PERMISSION_GRANTED
        ) {
            startSession()
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun startSession() {
        if (sessionActive || saving) return
        FrameStore.reset(frameDir)
        synchronized(frameFiles) { frameFiles.clear() }
        frameCount = 0
        accumulatedMs = 0L
        presentSince = 0L
        lastSeenAt = 0L
        isPresent = false
        goalReached = false
        captureWanted.set(false)
        lastCaptureAt = SystemClock.elapsedRealtime()
        sessionActive = true

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setStatus("사람을 찾는 중…", R.color.statusIdle)
        updateButtons()
        updateFramesUi()
        updateTimerUi(SystemClock.elapsedRealtime())

        startCamera()
        handler.removeCallbacks(ticker)
        handler.post(ticker)
    }

    private fun stopSessionAndSave() {
        if (!sessionActive) return
        val now = SystemClock.elapsedRealtime()
        if (isPresent && presentSince > 0L) {
            accumulatedMs += (now - presentSince).coerceAtLeast(0L)
            presentSince = 0L
        }
        isPresent = false
        sessionActive = false
        handler.removeCallbacks(ticker)
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        stopCamera()
        updateTimerUi(SystemClock.elapsedRealtime())
        setStatus("종료됨", R.color.statusIdle)

        val frames = synchronized(frameFiles) { ArrayList(frameFiles) }
        if (frames.isEmpty()) {
            toast("저장할 장면이 없습니다. (측정 중일 때만 장면을 찍습니다)")
            resetSessionState()
            return
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE)
            != PackageManager.PERMISSION_GRANTED
        ) {
            pendingSaveFrames = frames
            storagePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            return
        }
        beginEncode(frames)
    }

    private fun beginEncode(frames: List<File>) {
        saving = true
        updateButtons()
        setStatus("영상 저장 중…", R.color.statusPause)
        val name = "StudyTimer_" +
            SimpleDateFormat("yyyyMMdd_HHmmss", Locale.KOREA).format(Date()) + ".mp4"
        TimelapseEncoder.encodeAsync(this, frames, name) { savedPath ->
            runOnUiThread {
                saving = false
                if (savedPath != null) {
                    toast("타임랩스 저장 완료: 갤러리 > $savedPath (${frames.size}장면)")
                } else {
                    toast("영상 저장에 실패했습니다.")
                }
                resetSessionState()
            }
        }
    }

    private fun resetSessionState() {
        sessionActive = false
        accumulatedMs = 0L
        presentSince = 0L
        lastSeenAt = 0L
        isPresent = false
        goalReached = false
        captureWanted.set(false)
        synchronized(frameFiles) { frameFiles.clear() }
        frameCount = 0
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setStatus("대기 중", R.color.statusIdle)
        updateButtons()
        updateFramesUi()
        updateTimerUi(SystemClock.elapsedRealtime())
    }

    // ------------------------------------------------------------------ camera

    private fun switchCamera() {
        lensFacing = if (lensFacing == CameraSelector.LENS_FACING_FRONT) {
            CameraSelector.LENS_FACING_BACK
        } else {
            CameraSelector.LENS_FACING_FRONT
        }
        updateCameraUi()
        if (sessionActive) startCamera()
    }

    private fun startCamera() {
        stopCamera()
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            if (!sessionActive) return@addListener
            try {
                val provider = future.get()
                cameraProvider = provider

                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(previewView.surfaceProvider)
                }

                val resolutionSelector = ResolutionSelector.Builder()
                    .setResolutionStrategy(
                        ResolutionStrategy(
                            Size(640, 480),
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER
                        )
                    )
                    .build()

                val analysis = ImageAnalysis.Builder()
                    .setResolutionSelector(resolutionSelector)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()

                val exec = Executors.newSingleThreadExecutor()
                cameraExecutor = exec

                val pa = PoseAnalyzer(
                    shouldCapture = { sessionActive && captureWanted.getAndSet(false) },
                    onResult = { present, saved ->
                        val now = SystemClock.elapsedRealtime()
                        handler.post { onAnalysis(present, saved, now) }
                    },
                    mirror = lensFacing == CameraSelector.LENS_FACING_FRONT,
                    dir = frameDir
                )
                analyzer = pa
                analysis.setAnalyzer(exec, pa)
                analysisUseCase = analysis

                val selector = CameraSelector.Builder().requireLensFacing(lensFacing).build()
                provider.unbindAll()
                provider.bindToLifecycle(this, selector, preview, analysis)
            } catch (e: Exception) {
                toast("카메라를 시작하지 못했습니다: ${e.message}")
                sessionActive = false
                handler.removeCallbacks(ticker)
                resetSessionState()
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun stopCamera() {
        try {
            cameraProvider?.unbindAll()
        } catch (_: Exception) {
        }
        try {
            analysisUseCase?.clearAnalyzer()
        } catch (_: Exception) {
        }
        analysisUseCase = null
        try {
            analyzer?.close()
        } catch (_: Exception) {
        }
        analyzer = null
        try {
            cameraExecutor?.shutdown()
        } catch (_: Exception) {
        }
        cameraExecutor = null
    }

    private fun onAnalysis(present: Boolean, saved: File?, now: Long) {
        if (!sessionActive) {
            saved?.delete()
            return
        }
        if (saved != null) {
            synchronized(frameFiles) { frameFiles.add(saved) }
            frameCount = synchronized(frameFiles) { frameFiles.size }
            updateFramesUi()
        }
        if (present) {
            lastSeenAt = now
            if (!isPresent) {
                isPresent = true
                presentSince = now
                if (goalReached) setStatus("목표 달성!", R.color.statusDone)
                else setStatus("공부 중", R.color.statusStudy)
            }
        }
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
    }

    override fun onDestroy() {
        handler.removeCallbacks(ticker)
        sessionActive = false
        stopCamera()
        super.onDestroy()
    }
}
