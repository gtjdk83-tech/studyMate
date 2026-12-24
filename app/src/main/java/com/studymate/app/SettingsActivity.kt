package com.studymate.app

import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder

class SettingsActivity : AppCompatActivity() {

    private lateinit var prefs: Prefs
    private var selectedMode = PostureMode.SIDE
    private var frontCamera = true

    private fun et(id: Int): EditText = findViewById(id)
    private fun sw(id: Int): SwitchCompat = findViewById(id)

    private val modeCards by lazy {
        mapOf(
            PostureMode.SIDE to findViewById<View>(R.id.cardSide),
            PostureMode.DIAG to findViewById<View>(R.id.cardDiag),
            PostureMode.FRONT to findViewById<View>(R.id.cardFront)
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        prefs = Prefs(this)
        bind()

        modeCards.forEach { (mode, card) ->
            card.setOnClickListener {
                selectedMode = mode
                updateSelection()
                card.animate().scaleX(0.96f).scaleY(0.96f).setDuration(90).withEndAction {
                    card.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
                }.start()
            }
        }
        sw(R.id.swPosture).setOnCheckedChangeListener { _, on -> updatePostureGroups(on) }
        findViewById<View>(R.id.cardCamFront).setOnClickListener { frontCamera = true; updateSelection() }
        findViewById<View>(R.id.cardCamBack).setOnClickListener { frontCamera = false; updateSelection() }

        findViewById<View>(R.id.rowDisplay).setOnClickListener {
            // 방금 바꾼 '자세 알림' 스위치를 창에 바로 반영
            prefs.postureEnabled = sw(R.id.swPosture).isChecked
            DisplayOptions.show(this, prefs) { updateDisplaySummary() }
        }
        // 저장 버튼, 화면의 뒤로 버튼, 기기의 뒤로 가기 모두 저장하고 나감
        findViewById<View>(R.id.btnSave).setOnClickListener { saveAndClose() }
        findViewById<View>(R.id.btnBack).setOnClickListener { saveAndClose() }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { saveAndClose() }
        })
        findViewById<View>(R.id.btnReset).setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setTitle("기본값으로 되돌릴까요?")
                .setMessage("모든 설정이 처음 값으로 돌아가요. 공부 기록은 그대로예요.")
                .setPositiveButton("되돌리기") { _, _ ->
                    prefs.resetToDefaults()
                    bind()
                }
                .setNegativeButton("취소", null)
                .show()
        }
    }

    /** 자세 알림이 꺼져 있으면 카메라 위치·자세 기준 설정을 숨김 */
    private fun updatePostureGroups(on: Boolean) {
        val v = if (on) View.VISIBLE else View.GONE
        findViewById<View>(R.id.postureModeGroup).visibility = v
        findViewById<View>(R.id.postureLimitGroup).visibility = v
    }

    private fun saveAndClose() {
        save()
        Toast.makeText(this, "저장했어요", Toast.LENGTH_SHORT).show()
        finish()
    }

    private fun updateSelection() {
        modeCards.forEach { (mode, card) ->
            card.setBackgroundResource(if (mode == selectedMode) R.drawable.bg_select_on else R.drawable.bg_select_off)
        }
        findViewById<View>(R.id.cardCamFront).setBackgroundResource(
            if (frontCamera) R.drawable.bg_select_on else R.drawable.bg_select_off
        )
        findViewById<View>(R.id.cardCamBack).setBackgroundResource(
            if (!frontCamera) R.drawable.bg_select_on else R.drawable.bg_select_off
        )
    }

    /** '타이머 · 경고 화면'처럼 지금 켜진 항목 요약 */
    private fun updateDisplaySummary() {
        val p = prefs.postureEnabled
        val on = listOfNotNull(
            "타이머".takeIf { prefs.showTimer },
            "목표 진행률".takeIf { prefs.showGoal },
            "자세 수치".takeIf { p && prefs.showPostureInfo },
            "자세선".takeIf { p && prefs.showGuide },
            "촬영 장수".takeIf { prefs.showShotCount },
            "기준 잡기 버튼".takeIf { p && prefs.showCalibrateButton },
            "경고 화면".takeIf { p && prefs.showWarningCard }
        )
        findViewById<android.widget.TextView>(R.id.tvDisplaySummary).text =
            if (on.isEmpty()) "'공부 중' 표시와 버튼만 보여요" else "켜짐: " + on.joinToString(" · ")
    }

    private fun bind() {
        sw(R.id.swPosture).isChecked = prefs.postureEnabled
        updatePostureGroups(prefs.postureEnabled)
        updateDisplaySummary()
        selectedMode = prefs.mode
        frontCamera = prefs.useFrontCamera
        updateSelection()
        et(R.id.etGoal).setText(prefs.goalMinutes.toString())
        et(R.id.etCountdown).setText(prefs.countdownSeconds.toString())
        et(R.id.etGrace).setText(prefs.graceSeconds.toString())
        et(R.id.etNeckSide).setText(prefs.neckLimit(PostureMode.SIDE).toString())
        et(R.id.etHeadSide).setText(prefs.headDownLimit(PostureMode.SIDE).toString())
        et(R.id.etNeckDiag).setText(prefs.neckLimit(PostureMode.DIAG).toString())
        et(R.id.etHeadDiag).setText(prefs.headDownLimit(PostureMode.DIAG).toString())
        et(R.id.etFrontHeight).setText(prefs.frontHeightLimit.toString())
        et(R.id.etTilt).setText(prefs.shoulderTiltLimit.toString())
        et(R.id.etWarnDelay).setText(prefs.warnDelaySeconds.toString())
        sw(R.id.swSound).isChecked = prefs.soundOn
        sw(R.id.swTimelapse).isChecked = prefs.timelapseOn
        et(R.id.etInterval).setText(prefs.timelapseInterval.toString())
    }

    private fun readInt(id: Int, def: Int, min: Int, max: Int): Int =
        et(id).text.toString().trim().toIntOrNull()?.coerceIn(min, max) ?: def

    private fun save() {
        prefs.goalMinutes = readInt(R.id.etGoal, prefs.goalMinutes, 1, 1440)
        prefs.postureEnabled = sw(R.id.swPosture).isChecked
        prefs.mode = selectedMode
        prefs.useFrontCamera = frontCamera
        prefs.countdownSeconds = readInt(R.id.etCountdown, prefs.countdownSeconds, 0, 30)
        prefs.graceSeconds = readInt(R.id.etGrace, prefs.graceSeconds, 1, 60)
        prefs.setNeckLimit(PostureMode.SIDE, readInt(R.id.etNeckSide, prefs.neckLimit(PostureMode.SIDE), 5, 90))
        prefs.setHeadDownLimit(PostureMode.SIDE, readInt(R.id.etHeadSide, prefs.headDownLimit(PostureMode.SIDE), 5, 90))
        prefs.setNeckLimit(PostureMode.DIAG, readInt(R.id.etNeckDiag, prefs.neckLimit(PostureMode.DIAG), 5, 90))
        prefs.setHeadDownLimit(PostureMode.DIAG, readInt(R.id.etHeadDiag, prefs.headDownLimit(PostureMode.DIAG), 5, 90))
        prefs.frontHeightLimit = readInt(R.id.etFrontHeight, prefs.frontHeightLimit, 5, 200)
        prefs.shoulderTiltLimit = readInt(R.id.etTilt, prefs.shoulderTiltLimit, 3, 45)
        prefs.warnDelaySeconds = readInt(R.id.etWarnDelay, prefs.warnDelaySeconds, 1, 120)
        prefs.soundOn = sw(R.id.swSound).isChecked
        prefs.timelapseOn = sw(R.id.swTimelapse).isChecked
        prefs.timelapseInterval = readInt(R.id.etInterval, prefs.timelapseInterval, 1, 600)
    }
}
