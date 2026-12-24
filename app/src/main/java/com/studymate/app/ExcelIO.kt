package com.studymate.app

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.math.roundToInt

/**
 * 공부 기록을 엑셀(.xlsx) 파일로 저장하고 다시 불러오기.
 * 시트1: 날짜별 요약, 시트2: 공부 기록(회차별). 시트2의 (복원용) 열로 백업을 복원함.
 */
object ExcelIO {
    const val MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
    private const val NS = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
    private const val NS_R = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
    private const val NS_PR = "http://schemas.openxmlformats.org/package/2006/relationships"

    private const val H_START = "(복원용) start"
    private const val H_END = "(복원용) end"
    private const val H_STUDY = "(복원용) study_ms"
    private const val H_BAD = "(복원용) bad_ms"
    private const val H_VIDEO = "(복원용) video"
    private const val H_MODE = "(복원용) mode"
    private const val H_MANUAL = "(복원용) manual"
    private const val H_BREAK = "(복원용) break_ms"
    private const val H_MEMO = "메모"
    private const val H_WARN = "자세 경고(회)"
    private const val H_GOAL = "목표(분)"

    // ---------------- 저장 ----------------

    fun write(sessions: List<StudySession>, out: OutputStream) {
        val sorted = sessions.sortedBy { it.start }
        val dayF = SimpleDateFormat("yyyy-MM-dd (E)", Locale.KOREA)
        val timeF = SimpleDateFormat("HH:mm", Locale.KOREA)

        val summary = mutableListOf<List<Any?>>(
            listOf("날짜", "공부 시간(분)", H_GOAL, "목표 달성", "바른 자세(%)", H_WARN, "공부 횟수")
        )
        StudyRepository.summarize(sorted).sortedBy { it.day }.forEach { d ->
            summary.add(listOf(
                dayF.format(Date(d.sessions.first().start)),
                minutes(d.totalMs),
                d.goalMin,
                if (d.goalMin > 0 && d.totalMs >= d.goalMin * 60_000L) "달성" else "미달성",
                goodPct(d.totalMs, d.badMs),
                d.sessions.sumOf { it.warnings },
                d.sessions.size
            ))
        }

        val detail = mutableListOf<List<Any?>>(
            listOf(
                "날짜", "시작", "종료", "공부 시간(분)", "쉬는 시간(분)", "입력 방식", H_MEMO,
                "바른 자세(%)", H_WARN, H_GOAL, "자세 모드", "타임랩스",
                H_START, H_END, H_STUDY, H_BAD, H_VIDEO, H_MODE, H_MANUAL, H_BREAK
            )
        )
        sorted.forEach { s ->
            detail.add(listOf(
                dayF.format(Date(s.start)),
                timeF.format(Date(s.start)),
                timeF.format(Date(s.end)),
                minutes(s.studyMs),
                minutes(s.breakMs),
                if (s.manual) "직접 입력" else "앱 측정",
                s.memo ?: "",
                goodPct(s.studyMs, s.badMs),
                s.warnings,
                s.goalMin,
                PostureMode.label(s.mode),
                if (s.videoUri != null) "있음" else "없음",
                s.start, s.end, s.studyMs, s.badMs, s.videoUri ?: "", s.mode,
                if (s.manual) 1 else 0, s.breakMs
            ))
        }

        ZipOutputStream(out).use { zip ->
            fun put(name: String, content: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            put(
                "[Content_Types].xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
                    """<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">""" +
                    """<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>""" +
                    """<Default Extension="xml" ContentType="application/xml"/>""" +
                    """<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>""" +
                    """<Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>""" +
                    """<Override PartName="/xl/worksheets/sheet2.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>""" +
                    """</Types>"""
            )
            put(
                "_rels/.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
                    """<Relationships xmlns="$NS_PR">""" +
                    """<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>""" +
                    """</Relationships>"""
            )
            put(
                "xl/workbook.xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
                    """<workbook xmlns="$NS" xmlns:r="$NS_R"><sheets>""" +
                    """<sheet name="날짜별 요약" sheetId="1" r:id="rId1"/>""" +
                    """<sheet name="공부 기록" sheetId="2" r:id="rId2"/>""" +
                    """</sheets></workbook>"""
            )
            put(
                "xl/_rels/workbook.xml.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
                    """<Relationships xmlns="$NS_PR">""" +
                    """<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>""" +
                    """<Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet2.xml"/>""" +
                    """</Relationships>"""
            )
            put("xl/worksheets/sheet1.xml", sheetXml(summary))
            put("xl/worksheets/sheet2.xml", sheetXml(detail))
        }
    }

    private fun minutes(ms: Long): Double = (ms / 6000.0).roundToInt() / 10.0

    private fun goodPct(total: Long, bad: Long): Int =
        if (total > 0) (100 - bad * 100 / total).toInt().coerceIn(0, 100) else 100

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;")
        .replace(">", "&gt;").replace("\"", "&quot;")

    private fun col(index: Int): String {
        var n = index
        val sb = StringBuilder()
        do {
            sb.insert(0, ('A' + n % 26))
            n = n / 26 - 1
        } while (n >= 0)
        return sb.toString()
    }

    private fun sheetXml(rows: List<List<Any?>>): String {
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?><worksheet xmlns="$NS">""")
        val cols = rows.maxOfOrNull { it.size } ?: 0
        if (cols > 0) sb.append("""<cols><col min="1" max="$cols" width="16" customWidth="1"/></cols>""")
        sb.append("<sheetData>")
        rows.forEachIndexed { ri, row ->
            val r = ri + 1
            sb.append("<row r=\"$r\">")
            row.forEachIndexed { ci, v ->
                val ref = col(ci) + r
                when (v) {
                    null -> {}
                    is Number -> sb.append("<c r=\"$ref\"><v>$v</v></c>")
                    else -> sb.append("<c r=\"$ref\" t=\"inlineStr\"><is><t>${esc(v.toString())}</t></is></c>")
                }
            }
            sb.append("</row>")
        }
        sb.append("</sheetData></worksheet>")
        return sb.toString()
    }

    // ---------------- 불러오기 ----------------

    /** 이 앱에서 만든 백업 엑셀 파일을 읽어 공부 기록 목록으로 변환 */
    fun read(input: InputStream): List<StudySession> {
        var shared: List<String> = emptyList()
        val sheets = mutableListOf<ByteArray>()
        ZipInputStream(input).use { zis ->
            var e = zis.nextEntry
            while (e != null) {
                val name = e.name
                if (name == "xl/sharedStrings.xml") {
                    shared = parseShared(zis.readBytes())
                } else if (name.startsWith("xl/worksheets/") && name.endsWith(".xml")) {
                    sheets += zis.readBytes()
                }
                e = zis.nextEntry
            }
        }
        for (bytes in sheets) {
            val rows = parseRows(bytes, shared)
            val headerIndex = rows.indexOfFirst { row -> row.values.any { it.trim() == H_START } }
            if (headerIndex < 0) continue
            val header = rows[headerIndex].entries.associate { (k, v) -> v.trim() to k }
            val cStart = header[H_START] ?: continue
            val cEnd = header[H_END]
            val cStudy = header[H_STUDY]
            val cBad = header[H_BAD]
            val cVideo = header[H_VIDEO]
            val cMode = header[H_MODE]
            val cWarn = header[H_WARN]
            val cGoal = header[H_GOAL]
            val cManual = header[H_MANUAL]
            val cBreak = header[H_BREAK]
            val cMemo = header[H_MEMO]
            return rows.drop(headerIndex + 1).mapNotNull { row ->
                fun num(c: String?): Long? = c?.let { row[it]?.trim()?.toDoubleOrNull()?.toLong() }
                val start = num(cStart) ?: return@mapNotNull null
                StudySession(
                    start = start,
                    end = num(cEnd) ?: start,
                    studyMs = num(cStudy) ?: 0L,
                    badMs = num(cBad) ?: 0L,
                    warnings = (num(cWarn) ?: 0L).toInt(),
                    goalMin = (num(cGoal) ?: 120L).toInt(),
                    videoUri = cVideo?.let { row[it]?.trim() }?.ifEmpty { null },
                    mode = (num(cMode) ?: 0L).toInt(),
                    manual = (num(cManual) ?: 0L) == 1L,
                    memo = cMemo?.let { row[it]?.trim() }?.ifEmpty { null },
                    breakMs = num(cBreak) ?: 0L
                )
            }
        }
        throw IllegalArgumentException("이 앱에서 만든 백업 파일이 아니에요")
    }

    private fun tag(p: XmlPullParser) = p.name.substringAfter(':')

    private fun parseShared(bytes: ByteArray): List<String> {
        val list = mutableListOf<String>()
        val p = Xml.newPullParser()
        p.setInput(ByteArrayInputStream(bytes), "UTF-8")
        val sb = StringBuilder()
        var inT = false
        var ev = p.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            when (ev) {
                XmlPullParser.START_TAG -> when (tag(p)) {
                    "si" -> sb.setLength(0)
                    "t" -> inT = true
                }
                XmlPullParser.TEXT -> if (inT) sb.append(p.text)
                XmlPullParser.END_TAG -> when (tag(p)) {
                    "t" -> inT = false
                    "si" -> list += sb.toString()
                }
            }
            ev = p.next()
        }
        return list
    }

    /** 각 행을 (열 글자 → 값) 맵으로 */
    private fun parseRows(bytes: ByteArray, shared: List<String>): List<Map<String, String>> {
        val rows = mutableListOf<Map<String, String>>()
        val p = Xml.newPullParser()
        p.setInput(ByteArrayInputStream(bytes), "UTF-8")
        var row: MutableMap<String, String>? = null
        var cellCol = ""
        var cellType = ""
        val text = StringBuilder()
        var inValue = false
        var ev = p.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            when (ev) {
                XmlPullParser.START_TAG -> when (tag(p)) {
                    "row" -> row = mutableMapOf()
                    "c" -> {
                        cellCol = (p.getAttributeValue(null, "r") ?: "").takeWhile { it.isLetter() }
                        cellType = p.getAttributeValue(null, "t") ?: ""
                        text.setLength(0)
                    }
                    "v", "t" -> inValue = true
                }
                XmlPullParser.TEXT -> if (inValue) text.append(p.text)
                XmlPullParser.END_TAG -> when (tag(p)) {
                    "v", "t" -> inValue = false
                    "c" -> {
                        var s = text.toString()
                        if (cellType == "s") s = shared.getOrNull(s.trim().toIntOrNull() ?: -1) ?: ""
                        if (cellCol.isNotEmpty()) row?.put(cellCol, s)
                    }
                    "row" -> {
                        row?.let { rows += it }
                        row = null
                    }
                }
            }
            ev = p.next()
        }
        return rows
    }
}
