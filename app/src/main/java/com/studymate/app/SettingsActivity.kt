package com.studymate.app

import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.RadioButton
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat

class SettingsActivity : AppCompatActivity() {

    private lateinit var prefs: Prefs

    private fun et(id: Int): EditText = findViewById(id)
    private fun rb(id: Int): RadioButton = findViewById(id)
    private fun sw(id: Int): SwitchCompat = findViewById(id)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        prefs = Prefs(this)
        bind()

        findViewById<Button>(R.id.btnSave).setOnClickListener {
            save()
            Toast.makeText(this, "저장했어요", Toast.LENGTH_SHORT).show()
            finish()
        }
        findViewById<Button>(R.id.btnReset).setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("기본값으로")
                .setMessage("모든 설정을 처음 값으로 되돌릴까요? (공부 기록은 그대로예요)")
                .setPositiveButton("되돌리기") { _, _ ->
                    prefs.resetToDefaults()
                    bind()
                }
                .setNegativeButton("취소", null)
                .show()
        }
    }

    private fun bind() {
        et(R.id.etGoal).setText(prefs.goalMinutes.toString())
        rb(if (prefs.sideMode) R.id.rbSide else R.id.rbFront).isChecked = true
        rb(if (prefs.useFrontCamera) R.id.rbCamFront else R.id.rbCamBack).isChecked = true
        rb(if (prefs.landscape) R.id.rbLandscape else R.id.rbPortrait).isChecked = true
        et(R.id.etAway).setText(prefs.awaySeconds.toString())
        et(R.id.etNeck).setText(prefs.neckLimit.toString())
        et(R.id.etHeadDown).setText(prefs.headDownLimit.toString())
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
        prefs.sideMode = rb(R.id.rbSide).isChecked
        prefs.useFrontCamera = rb(R.id.rbCamFront).isChecked
        prefs.landscape = rb(R.id.rbLandscape).isChecked
        prefs.awaySeconds = readInt(R.id.etAway, prefs.awaySeconds, 3, 600)
        prefs.neckLimit = readInt(R.id.etNeck, prefs.neckLimit, 5, 90)
        prefs.headDownLimit = readInt(R.id.etHeadDown, prefs.headDownLimit, 5, 90)
        prefs.frontHeightLimit = readInt(R.id.etFrontHeight, prefs.frontHeightLimit, 5, 200)
        prefs.shoulderTiltLimit = readInt(R.id.etTilt, prefs.shoulderTiltLimit, 3, 45)
        prefs.warnDelaySeconds = readInt(R.id.etWarnDelay, prefs.warnDelaySeconds, 1, 120)
        prefs.soundOn = sw(R.id.swSound).isChecked
        prefs.timelapseOn = sw(R.id.swTimelapse).isChecked
        prefs.timelapseInterval = readInt(R.id.etInterval, prefs.timelapseInterval, 1, 600)
    }
}
