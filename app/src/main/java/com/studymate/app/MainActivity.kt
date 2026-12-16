package com.studymate.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var prefs: Prefs

    private val permLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        if (hasPerm(Manifest.permission.CAMERA)) {
            openStudy()
        } else {
            Toast.makeText(this, "카메라 권한이 있어야 공부 시간을 잴 수 있어요", Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        prefs = Prefs(this)

        findViewById<Button>(R.id.btnStart).setOnClickListener { startStudy() }
        findViewById<Button>(R.id.btnSettings).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        findViewById<Button>(R.id.btnClear).setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("기록 지우기")
                .setMessage("모든 공부 기록을 지울까요? 되돌릴 수 없어요.")
                .setPositiveButton("지우기") { _, _ ->
                    StudyRepository.clear(this)
                    refresh()
                }
                .setNegativeButton("취소", null)
                .show()
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun hasPerm(p: String) =
        ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

    private fun startStudy() {
        val perms = mutableListOf(Manifest.permission.CAMERA)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q && prefs.timelapseOn) {
            perms += Manifest.permission.WRITE_EXTERNAL_STORAGE
        }
        val missing = perms.filter { !hasPerm(it) }
        if (missing.isEmpty()) openStudy() else permLauncher.launch(missing.toTypedArray())
    }

    private fun openStudy() {
        startActivity(Intent(this, StudyActivity::class.java))
    }

    private fun refresh() {
        val days = StudyRepository.daySummaries(this)
        val todayKey = StudyRepository.dayKey(System.currentTimeMillis())
        val today = days.firstOrNull { it.day == todayKey }
        val todayMs = today?.totalMs ?: 0L
        val goalMs = prefs.goalMinutes * 60_000L
        val pct = if (goalMs > 0) (todayMs * 100 / goalMs).toInt().coerceIn(0, 100) else 0

        findViewById<TextView>(R.id.tvMode).text = buildString {
            append(if (prefs.sideMode) "측면 모드" else "정면 모드")
            append(" · ")
            append(if (prefs.useFrontCamera) "전면 카메라" else "후면 카메라")
            append(" · ")
            append(if (prefs.landscape) "가로 화면" else "세로 화면")
            if (prefs.timelapseOn) append(" · 타임랩스 ${prefs.timelapseInterval}초 간격")
        }
        findViewById<TextView>(R.id.tvToday).text = Fmt.duration(todayMs)
        findViewById<ProgressBar>(R.id.todayBar).progress = pct
        findViewById<TextView>(R.id.tvTodayGoal).text = "목표 ${Fmt.duration(goalMs)} · $pct%"
        findViewById<TextView>(R.id.tvTodayResult).apply {
            if (todayMs >= goalMs && goalMs > 0) {
                text = "🎉 오늘 목표 달성!"
                setTextColor(Color.rgb(46, 125, 50))
            } else {
                text = "목표까지 ${Fmt.duration(goalMs - todayMs)} 남았어요"
                setTextColor(Color.rgb(97, 97, 97))
            }
        }

        val timeFmt = SimpleDateFormat("HH:mm", Locale.KOREA)
        findViewById<TextView>(R.id.tvTodaySessions).apply {
            val list = today?.sessions ?: emptyList()
            if (list.isEmpty()) {
                visibility = View.GONE
            } else {
                visibility = View.VISIBLE
                text = list.joinToString("\n") { s ->
                    val good = if (s.studyMs > 0) 100 - (s.badMs * 100 / s.studyMs).toInt() else 100
                    "${timeFmt.format(Date(s.start))}~${timeFmt.format(Date(s.end))}  " +
                        "${Fmt.duration(s.studyMs)} · 바른 자세 $good% · 경고 ${s.warnings}회"
                }
            }
        }

        val container = findViewById<LinearLayout>(R.id.historyContainer)
        container.removeAllViews()
        val dayFmt = SimpleDateFormat("M월 d일 (E)", Locale.KOREA)
        val history = days.take(30)
        if (history.isEmpty()) {
            container.addView(TextView(this).apply {
                text = "아직 기록이 없어요. 공부를 시작해 보세요!"
                setPadding(0, 8, 0, 8)
            })
        }
        for (d in history) {
            val dGoal = d.goalMin * 60_000L
            val ok = dGoal > 0 && d.totalMs >= dGoal
            val good = if (d.totalMs > 0) 100 - (d.badMs * 100 / d.totalMs).toInt() else 100
            container.addView(TextView(this).apply {
                text = "${if (ok) "✅" else "⬜"}  ${dayFmt.format(Date(d.sessions.first().start))}   " +
                    "${Fmt.duration(d.totalMs)} / ${Fmt.duration(dGoal)}   바른 자세 $good%"
                textSize = 15f
                setTextColor(Color.rgb(33, 33, 33))
                setPadding(0, 10, 0, 10)
            })
        }
    }
}
