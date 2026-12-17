package com.studymate.app

import android.content.Context

object PostureMode {
    const val SIDE = 0
    const val DIAG = 1
    const val FRONT = 2

    fun label(mode: Int) = when (mode) {
        SIDE -> "측면"
        DIAG -> "45도"
        else -> "정면"
    }
}

/** 앱 설정값 (기기 안에 저장) */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private fun getI(key: String, def: Int) = sp.getInt(key, def)
    private fun putI(key: String, v: Int) = sp.edit().putInt(key, v).apply()
    private fun getB(key: String, def: Boolean) = sp.getBoolean(key, def)
    private fun putB(key: String, v: Boolean) = sp.edit().putBoolean(key, v).apply()

    /** 하루 목표 공부 시간(분) */
    var goalMinutes: Int
        get() = getI("goalMinutes", 120)
        set(v) = putI("goalMinutes", v)

    /** 자세 모드: 측면 / 45도 / 정면 */
    var mode: Int
        get() = getI("postureMode", PostureMode.SIDE)
        set(v) = putI("postureMode", v)

    var useFrontCamera: Boolean
        get() = getB("useFrontCamera", true)
        set(v) = putB("useFrontCamera", v)

    /** 사람이 이 시간(초) 넘게 안 보이면 시간을 멈춤 (인식이 잠깐 끊기는 것 허용) */
    var graceSeconds: Int
        get() = getI("graceSeconds", 3)
        set(v) = putI("graceSeconds", v)

    /** 측정 시작 / 기준 잡기 전 카운트다운(초) */
    var countdownSeconds: Int
        get() = getI("countdownSeconds", 3)
        set(v) = putI("countdownSeconds", v)

    /** 측면·45도: 목 기울기 한계(°) */
    fun neckLimit(mode: Int) = getI("neckLimit_$mode", if (mode == PostureMode.DIAG) 30 else 35)
    fun setNeckLimit(mode: Int, v: Int) = putI("neckLimit_$mode", v)

    /** 측면·45도: 고개 숙임 한계(°) */
    fun headDownLimit(mode: Int) = getI("headDownLimit_$mode", if (mode == PostureMode.DIAG) 40 else 45)
    fun setHeadDownLimit(mode: Int, v: Int) = putI("headDownLimit_$mode", v)

    /** 정면: 머리 높이 지수 최소값 */
    var frontHeightLimit: Int
        get() = getI("frontHeightLimit", 45)
        set(v) = putI("frontHeightLimit", v)

    /** 정면: 어깨 기울기 한계(°) */
    var shoulderTiltLimit: Int
        get() = getI("shoulderTiltLimit", 12)
        set(v) = putI("shoulderTiltLimit", v)

    /** 나쁜 자세가 이 시간(초) 이상 계속되면 경고 */
    var warnDelaySeconds: Int
        get() = getI("warnDelaySeconds", 5)
        set(v) = putI("warnDelaySeconds", v)

    var soundOn: Boolean
        get() = getB("soundOn", true)
        set(v) = putB("soundOn", v)

    var timelapseOn: Boolean
        get() = getB("timelapseOn", true)
        set(v) = putB("timelapseOn", v)

    /** 타임랩스 촬영 간격(초) */
    var timelapseInterval: Int
        get() = getI("timelapseInterval", 5)
        set(v) = putI("timelapseInterval", v)

    /** 공부 화면: 카메라 화면 가리기 */
    var coverScreen: Boolean
        get() = getB("coverScreen", false)
        set(v) = putB("coverScreen", v)

    /** 공부 화면: 자세 선·각도 표시 */
    var showGuide: Boolean
        get() = getB("showGuide", true)
        set(v) = putB("showGuide", v)

    fun resetToDefaults() {
        sp.edit().clear().apply()
    }
}
