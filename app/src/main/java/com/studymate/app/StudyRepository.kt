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
    val goalMin: Int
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
                    goalMin = o.optInt("goalMin", 120)
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun save(ctx: Context, list: List<StudySession>) {
        val arr = JSONArray()
        list.forEach { s ->
            arr.put(JSONObject().apply {
                put("start", s.start)
                put("end", s.end)
                put("studyMs", s.studyMs)
                put("badMs", s.badMs)
                put("warnings", s.warnings)
                put("goalMin", s.goalMin)
            })
        }
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString(KEY, arr.toString()).apply()
    }

    fun add(ctx: Context, s: StudySession) {
        save(ctx, load(ctx) + s)
    }

    fun clear(ctx: Context) {
        save(ctx, emptyList())
    }

    fun totalForDay(ctx: Context, day: String): Long =
        load(ctx).filter { dayKey(it.start) == day }.sumOf { it.studyMs }

    fun daySummaries(ctx: Context): List<DaySummary> =
        load(ctx).groupBy { dayKey(it.start) }
            .map { (day, list) ->
                val sorted = list.sortedBy { it.start }
                DaySummary(
                    day = day,
                    totalMs = list.sumOf { it.studyMs },
                    badMs = list.sumOf { it.badMs },
                    goalMin = sorted.last().goalMin,
                    sessions = sorted
                )
            }
            .sortedByDescending { it.day }
}
