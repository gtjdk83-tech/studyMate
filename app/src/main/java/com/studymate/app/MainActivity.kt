package com.studymate.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.google.android.material.card.MaterialCardView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.progressindicator.LinearProgressIndicator
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var prefs: Prefs
    private var firstShow = true

    private val permLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        if (hasPerm(Manifest.permission.CAMERA)) {
            openStudy()
        } else {
            Toast.makeText(this, "카메라 권한이 있어야 공부 시간을 잴 수 있어요", Toast.LENGTH_LONG).show()
        }
    }

    /** 엑셀 파일로 저장 (다운로드 폴더·구글 드라이브 등 원하는 곳) */
    private val createDoc = registerForActivityResult(
        ActivityResultContracts.CreateDocument(ExcelIO.MIME)
    ) { uri -> if (uri != null) saveExcelTo(uri) }

    /** 백업 엑셀 파일 불러오기 */
    private val openDoc = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) restoreFrom(uri) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        prefs = Prefs(this)

        findViewById<View>(R.id.btnStart).setOnClickListener { startStudy() }
        findViewById<View>(R.id.btnSettings).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        findViewById<View>(R.id.btnShareExcel).setOnClickListener { shareExcel() }
        findViewById<View>(R.id.btnSaveExcel).setOnClickListener {
            if (StudyRepository.load(this).isEmpty()) {
                Toast.makeText(this, "아직 저장할 기록이 없어요", Toast.LENGTH_SHORT).show()
            } else {
                createDoc.launch(excelFileName())
            }
        }
        findViewById<View>(R.id.btnRestore).setOnClickListener {
            openDoc.launch(arrayOf(ExcelIO.MIME, "application/octet-stream", "application/zip"))
        }
        findViewById<View>(R.id.btnClear).setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setTitle("기록을 모두 지울까요?")
                .setMessage("먼저 엑셀로 백업해 두는 걸 권해요.\n갤러리에 저장된 영상은 지워지지 않아요.")
                .setPositiveButton("지우기") { _, _ ->
                    StudyRepository.clear(this)
                    refresh(animate = true)
                }
                .setNegativeButton("취소", null)
                .show()
        }
    }

    override fun onResume() {
        super.onResume()
        refresh(animate = firstShow)
        firstShow = false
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

    // ---------------- 엑셀 백업 / 공유 ----------------

    private fun excelFileName() =
        "StudyMate_records_" + SimpleDateFormat("yyyyMMdd_HHmm", Locale.KOREA).format(Date()) + ".xlsx"

    private fun shareExcel() {
        val sessions = StudyRepository.load(this)
        if (sessions.isEmpty()) {
            Toast.makeText(this, "아직 공유할 기록이 없어요", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val dir = File(cacheDir, "export").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }
            val file = File(dir, excelFileName())
            FileOutputStream(file).use { ExcelIO.write(sessions, it) }
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            val send = Intent(Intent.ACTION_SEND)
                .setType(ExcelIO.MIME)
                .putExtra(Intent.EXTRA_STREAM, uri)
                .putExtra(Intent.EXTRA_SUBJECT, "공부 지킴이 기록")
                .putExtra(Intent.EXTRA_TEXT, "공부 지킴이 공부 기록 엑셀 파일이에요.")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivity(Intent.createChooser(send, "기록 공유하기"))
        } catch (e: Exception) {
            Toast.makeText(this, "엑셀 파일을 만들지 못했어요: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun saveExcelTo(uri: Uri) {
        try {
            contentResolver.openOutputStream(uri)?.use { ExcelIO.write(StudyRepository.load(this), it) }
            Toast.makeText(this, "엑셀 파일로 저장했어요", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "저장하지 못했어요: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun restoreFrom(uri: Uri) {
        try {
            val list = contentResolver.openInputStream(uri)?.use { ExcelIO.read(it) } ?: emptyList()
            val added = StudyRepository.merge(this, list)
            MaterialAlertDialogBuilder(this)
                .setTitle("백업 불러오기")
                .setMessage(
                    if (added > 0) {
                        val skipped = list.size - added
                        "기록 ${added}개를 불러왔어요." +
                            (if (skipped > 0) "\n이미 있는 기록 ${skipped}개는 건너뛰었어요." else "")
                    } else {
                        "새로 추가할 기록이 없어요. 이미 모두 들어 있어요."
                    }
                )
                .setPositiveButton("확인", null)
                .show()
            refresh(animate = true)
        } catch (e: Exception) {
            MaterialAlertDialogBuilder(this)
                .setTitle("불러오지 못했어요")
                .setMessage("이 앱에서 만든 백업 엑셀 파일인지 확인해 주세요.\n(${e.message})")
                .setPositiveButton("확인", null)
                .show()
        }
    }

    // ---------------- 화면 갱신 ----------------

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun color(id: Int) = ContextCompat.getColor(this, id)

    private fun greeting(): String {
        val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return when (h) {
            in 5..10 -> "좋은 아침이에요 ☀️"
            in 11..16 -> "오늘도 차근차근 해 봐요"
            in 17..21 -> "저녁 공부도 힘내요"
            else -> "늦은 시간이에요, 무리하지 말아요"
        }
    }

    private fun refresh(animate: Boolean) {
        val days = StudyRepository.daySummaries(this)
        val todayKey = StudyRepository.dayKey(System.currentTimeMillis())
        val today = days.firstOrNull { it.day == todayKey }
        val todayMs = today?.totalMs ?: 0L
        val goalMs = prefs.goalMinutes * 60_000L
        val ratio = if (goalMs > 0) todayMs.toFloat() / goalMs else 0f

        findViewById<TextView>(R.id.tvGreeting).text = greeting()
        findViewById<TextView>(R.id.tvMode).text = buildString {
            append("${PostureMode.label(prefs.mode)} 모드")
            if (prefs.timelapseOn) append(" · 타임랩스 ${prefs.timelapseInterval}초")
        }
        findViewById<TextView>(R.id.tvToday).text = Fmt.duration(todayMs)
        findViewById<TextView>(R.id.tvTodayGoal).text = "목표 ${Fmt.duration(goalMs)}"
        findViewById<TextView>(R.id.tvTodayResult).apply {
            if (todayMs >= goalMs && goalMs > 0) {
                text = "오늘 목표 달성! 🎉"
                setTextColor(color(R.color.rausch))
            } else {
                text = "${Fmt.duration(goalMs - todayMs)} 남았어요"
                setTextColor(color(R.color.ink))
            }
        }
        findViewById<ProgressRingView>(R.id.ring).setProgress(ratio, animate = true)

        // 기록 목록
        val container = findViewById<LinearLayout>(R.id.historyContainer)
        container.removeAllViews()
        val history = days.take(30)
        val empty = findViewById<View>(R.id.emptyState)
        empty.visibility = if (history.isEmpty()) View.VISIBLE else View.GONE
        findViewById<View>(R.id.tvHistoryHint).visibility =
            if (history.any { d -> d.sessions.any { it.videoUri != null } }) View.VISIBLE else View.GONE

        history.forEachIndexed { idx, d -> container.addView(dayCard(d, idx == 0)) }

        if (animate) {
            Anim.fadeUp(findViewById(R.id.heroCard), 0)
            Anim.fadeUp(findViewById(R.id.btnStart), 80)
            if (history.isEmpty()) Anim.fadeUp(empty, 160)
            for (i in 0 until container.childCount) {
                Anim.fadeUp(container.getChildAt(i), 160L + i * 70L)
            }
        }
    }

    private fun dayCard(d: DaySummary, first: Boolean): View {
        val dayFmt = SimpleDateFormat("M월 d일 EEEE", Locale.KOREA)
        val timeFmt = SimpleDateFormat("HH:mm", Locale.KOREA)
        val dGoal = d.goalMin * 60_000L
        val ok = dGoal > 0 && d.totalMs >= dGoal
        val good = if (d.totalMs > 0) 100 - (d.badMs * 100 / d.totalMs).toInt() else 100
        val pct = if (dGoal > 0) (d.totalMs * 100 / dGoal).toInt().coerceIn(0, 100) else 0

        val card = MaterialCardView(this).apply {
            radius = dp(16).toFloat()
            strokeWidth = dp(1)
            strokeColor = color(R.color.divider)
            cardElevation = 0f
            setCardBackgroundColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(if (first) 12 else 12) }
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(8))
        }
        card.addView(box)

        // 날짜 + 달성 배지
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(TextView(this).apply {
            text = dayFmt.format(Date(d.sessions.first().start))
            textSize = 16f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(color(R.color.ink))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        header.addView(TextView(this).apply {
            text = if (ok) "목표 달성" else "$pct%"
            textSize = 12f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(if (ok) color(R.color.rausch) else color(R.color.ink_secondary))
            setBackgroundResource(if (ok) R.drawable.bg_pill_coral else R.drawable.bg_pill_soft)
            setPadding(dp(10), dp(4), dp(10), dp(4))
        })
        box.addView(header)

        box.addView(TextView(this).apply {
            text = "${Fmt.duration(d.totalMs)} / 목표 ${Fmt.duration(dGoal)} · 바른 자세 $good%"
            textSize = 13f
            setTextColor(color(R.color.ink_secondary))
            setPadding(0, dp(4), 0, dp(10))
        })

        box.addView(LinearProgressIndicator(this).apply {
            max = 100
            progress = pct
            setIndicatorColor(color(R.color.rausch))
            trackColor = color(R.color.divider)
            trackCornerRadius = dp(3)
            trackThickness = dp(6)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(6) }
        })

        val clickBg = TypedValue().also {
            theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true)
        }.resourceId

        for (s in d.sessions.sortedByDescending { it.start }) {
            val hasVideo = s.videoUri != null
            val sGood = if (s.studyMs > 0) 100 - (s.badMs * 100 / s.studyMs).toInt() else 100
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(10), 0, dp(10))
            }
            row.addView(ImageView(this).apply {
                setImageResource(R.drawable.ic_play)
                setBackgroundResource(if (hasVideo) R.drawable.bg_circle_coral else R.drawable.bg_circle_soft)
                imageTintList = ColorStateList.valueOf(
                    if (hasVideo) color(R.color.rausch) else color(R.color.hairline)
                )
                setPadding(dp(9), dp(9), dp(9), dp(9))
                layoutParams = LinearLayout.LayoutParams(dp(38), dp(38)).apply { marginEnd = dp(12) }
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            })
            val texts = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            texts.addView(TextView(this).apply {
                text = "${timeFmt.format(Date(s.start))} – ${timeFmt.format(Date(s.end))}"
                textSize = 15f
                setTextColor(color(R.color.ink))
                setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL))
            })
            texts.addView(TextView(this).apply {
                text = "${Fmt.duration(s.studyMs)} · 자세 $sGood% · 경고 ${s.warnings}회" +
                    if (hasVideo) "" else " · 영상 없음"
                textSize = 13f
                setTextColor(color(R.color.ink_secondary))
            })
            row.addView(texts)
            if (hasVideo) {
                row.addView(ImageView(this).apply {
                    setImageResource(R.drawable.ic_chevron)
                    imageTintList = ColorStateList.valueOf(color(R.color.ink_tertiary))
                    layoutParams = LinearLayout.LayoutParams(dp(22), dp(22))
                })
                row.setBackgroundResource(clickBg)
                row.setOnClickListener {
                    startActivity(
                        Intent(this, VideoActivity::class.java)
                            .setData(Uri.parse(s.videoUri ?: ""))
                            .putExtra(
                                VideoActivity.EXTRA_TITLE,
                                "${dayFmt.format(Date(s.start))} ${timeFmt.format(Date(s.start))}"
                            )
                    )
                }
            }
            box.addView(row)
        }
        return card
    }
}
