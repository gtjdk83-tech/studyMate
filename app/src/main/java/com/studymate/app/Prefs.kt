package com.studymate.app

import android.content.Context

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

    /** true = 측면 모드, false = 정면 모드 */
    var sideMode: Boolean
        get() = getB("sideMode", true)
        set(v) = putB("sideMode", v)

    var useFrontCamera: Boolean
        get() = getB("useFrontCamera", true)
        set(v) = putB("useFrontCamera", v)

    var landscape: Boolean
        get() = getB("landscape", false)
        set(v) = putB("landscape", v)

    /** 이 시간(초) 동안 사람이 안 보이면 자리 비움으로 판단 */
    var awaySeconds: Int
        get() = getI("awaySeconds", 15)
        set(v) = putI("awaySeconds", v)

    /** 측면: 목 기울기 한계(°). 귀가 어깨보다 앞으로 나온 각도 */
    var neckLimit: Int
        get() = getI("neckLimit", 35)
        set(v) = putI("neckLimit", v)

    /** 측면: 고개 숙임 한계(°). 귀→코 선이 아래로 숙여진 각도 */
    var headDownLimit: Int
        get() = getI("headDownLimit", 45)
        set(v) = putI("headDownLimit", v)

    /** 정면: 머리 높이 지수 최소값 (어깨선 위 코 높이 ÷ 어깨너비 × 100) */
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
        get() = getI("timelapseInterval", 10)
        set(v) = putI("timelapseInterval", v)

    fun resetToDefaults() {
        sp.edit().clear().apply()
    }
}
