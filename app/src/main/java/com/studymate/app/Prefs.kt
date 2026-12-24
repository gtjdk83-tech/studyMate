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

    /** 자세 알림(베타) 사용 여부. 기본은 꺼짐 (저학년은 카메라 위치 맞추기가 어려움) */
    var postureEnabled: Boolean
        get() = getB("posture_enabled", false)
        set(v) = putB("posture_enabled", v)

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

    // ----- 공부 화면에 보일 것 (기본: 타이머·자세선·기준 잡기·경고 화면) -----

    /** 자세 선(귀·어깨·코를 잇는 선) */
    var showGuide: Boolean
        get() = getB("show_guide2", true)
        set(v) = putB("show_guide2", v)

    /** 공부 시간 타이머 */
    var showTimer: Boolean
        get() = getB("show_timer2", true)
        set(v) = putB("show_timer2", v)

    /** 오늘 목표 진행률 */
    var showGoal: Boolean
        get() = getB("show_goal", false)
        set(v) = putB("show_goal", v)

    /** 목 기울기·고개 숙임 같은 자세 수치 */
    var showPostureInfo: Boolean
        get() = getB("show_posture_info", false)
        set(v) = putB("show_posture_info", v)

    /** 타임랩스 촬영 장수 */
    var showShotCount: Boolean
        get() = getB("show_shot_count", false)
        set(v) = putB("show_shot_count", v)

    /** 기준 잡기 버튼 */
    var showCalibrateButton: Boolean
        get() = getB("show_calibrate_btn2", true)
        set(v) = putB("show_calibrate_btn2", v)

    /** 자세 경고 카드·빨간 테두리 (경고음과 별개) */
    var showWarningCard: Boolean
        get() = getB("show_warning_card", true)
        set(v) = putB("show_warning_card", v)

    fun resetToDefaults() {
        sp.edit().clear().apply()
    }
}
