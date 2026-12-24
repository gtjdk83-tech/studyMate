package com.studymate.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class StudySession(
    val start: Long,
    val end: Long,
    val studyMs: Long,
    val badMs: Long,
    val warnings: Int,
    val goalMin: Int,
    /** 타임랩스 영상 주소 (없으면 null) */
    val videoUri: String? = null,
    val mode: Int = PostureMode.SIDE,
    /** 부모님이 직접 입력한 기록인지 */
    val manual: Boolean = false,
    /** 메모 (직접 입력 때 과목·내용 등) */
    val memo: String? = null,
    /** '잠시 멈춤'으로 쉰 시간 */
    val breakMs: Long = 0L
)

data class DaySummary(
    val day: String,
    val totalMs: Long,
    val badMs: Long,
    val goalMin: Int,
    val sessions: List<StudySession>
)

/** 공부 기록을 기기 안(SharedPreferences)에 JSON으로 저장 */
object StudyRepository {
    private const val PREF = "study_records"
    private const val KEY = "sessions"

    fun dayKey(time: Long): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.KOREA).format(Date(time))

    fun load(ctx: Context): List<StudySession> {
        val raw = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY, "[]") ?: "[]"
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                StudySession(
                    start = o.getLong("start"),
                    end = o.getLong("end"),
                    studyMs = o.getLong("studyMs"),
                    badMs = o.optLong("badMs", 0L),
                    warnings = o.optInt("warnings", 0),
                    goalMin = o.optInt("goalMin", 120),
                    videoUri = o.optString("videoUri", "").ifEmpty { null },
                    mode = o.optInt("mode", PostureMode.SIDE),
                    manual = o.optBoolean("manual", false),
                    memo = o.optString("memo", "").ifEmpty { null },
                    breakMs = o.optLong("breakMs", 0L)
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun save(ctx: Context, list: List<StudySession>) {
        val arr = JSONArray()
        list.sortedBy { it.start }.forEach { s ->
            arr.put(JSONObject().apply {
                put("start", s.start)
                put("end", s.end)
                put("studyMs", s.studyMs)
                put("badMs", s.badMs)
                put("warnings", s.warnings)
                put("goalMin", s.goalMin)
                put("videoUri", s.videoUri ?: "")
                put("mode", s.mode)
                put("manual", s.manual)
                put("memo", s.memo ?: "")
                put("breakMs", s.breakMs)
            })
        }
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString(KEY, arr.toString()).apply()
    }

    fun add(ctx: Context, s: StudySession) {
        save(ctx, load(ctx).filter { it.start != s.start } + s)
    }

    /** 백업에서 불러온 기록 합치기 (같은 시작 시각은 건너뜀). 추가된 개수 반환 */
    fun merge(ctx: Context, incoming: List<StudySession>): Int {
        val current = load(ctx)
        val starts = current.map { it.start }.toHashSet()
        val added = incoming.filter { starts.add(it.start) }
        if (added.isNotEmpty()) save(ctx, current + added)
        return added.size
    }

    /** 기록 하나 지우기 (시작 시각으로 찾음) */
    fun delete(ctx: Context, start: Long) {
        save(ctx, load(ctx).filter { it.start != start })
    }

    fun clear(ctx: Context) {
        save(ctx, emptyList())
    }

    fun totalForDay(ctx: Context, day: String): Long =
        load(ctx).filter { dayKey(it.start) == day }.sumOf { it.studyMs }

    fun daySummaries(ctx: Context): List<DaySummary> = summarize(load(ctx))

    fun summarize(list: List<StudySession>): List<DaySummary> =
        list.groupBy { dayKey(it.start) }
            .map { (day, items) ->
                val sorted = items.sortedBy { it.start }
                DaySummary(
                    day = day,
                    totalMs = items.sumOf { it.studyMs },
                    badMs = items.sumOf { it.badMs },
                    goalMin = sorted.last().goalMin,
                    sessions = sorted
                )
            }
            .sortedByDescending { it.day }
}
