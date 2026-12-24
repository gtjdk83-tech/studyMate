package com.studymate.app

import com.google.mlkit.vision.pose.Pose
import com.google.mlkit.vision.pose.PoseLandmark
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

data class PostureResult(
    /** 사람이 화면에 있는지 */
    val present: Boolean,
    /** 자세 값을 잴 수 있었는지 */
    val measured: Boolean,
    /** 설정값을 벗어난 나쁜 자세인지 */
    val bad: Boolean,
    val message: String,
    /** 측면·45도: 목 각도 / 정면: 머리 높이 지수 */
    val value1: Float = 0f,
    /** 측면·45도: 고개 숙임 각도 / 정면: 어깨 기울기 */
    val value2: Float = 0f,
    val hasValue2: Boolean = false
)

/**
 * ML Kit 자세 인식 결과로 '자리에 있는지'와 '자세가 바른지'를 판단.
 *
 * 측면·45도 모드 (잘 보이는 쪽의 귀·어깨·코 사용)
 *  - 목 각도: 어깨→귀 선이 수직에서 얼마나 앞으로 기울었는지 (거북목)
 *  - 고개 숙임: 귀→코 선이 수평에서 얼마나 아래로 내려갔는지 (책에 머리 박기)
 *  - 45도에서는 앞뒤 거리가 덜 보이므로 기본 기준을 조금 더 엄격하게 둠
 * 정면 모드
 *  - 머리 높이 지수: 어깨선 위로 코가 얼마나 높이 있는지 ÷ 어깨너비 × 100
 *  - 어깨 기울기: 양 어깨를 잇는 선의 기울기
 */
class PoseEvaluator(private val prefs: Prefs) {

    @Volatile private var postureOn = prefs.postureEnabled
    @Volatile private var mode = prefs.mode
    @Volatile private var neckLimit = prefs.neckLimit(mode)
    @Volatile private var headDownLimit = prefs.headDownLimit(mode)
    @Volatile private var frontHeightLimit = prefs.frontHeightLimit
    @Volatile private var tiltLimit = prefs.shoulderTiltLimit

    private fun reload() {
        postureOn = prefs.postureEnabled
        mode = prefs.mode
        neckLimit = prefs.neckLimit(mode)
        headDownLimit = prefs.headDownLimit(mode)
        frontHeightLimit = prefs.frontHeightLimit
        tiltLimit = prefs.shoulderTiltLimit
    }

    private fun lm(pose: Pose, type: Int): PoseLandmark? = pose.getPoseLandmark(type)
    private fun lik(pose: Pose, type: Int): Float = lm(pose, type)?.inFrameLikelihood ?: 0f
    private fun deg(rad: Float): Float = Math.toDegrees(rad.toDouble()).toFloat()

    fun evaluate(pose: Pose?): PostureResult {
        if (pose == null || pose.allPoseLandmarks.isEmpty()) return notPresent()
        val head = maxOf(
            lik(pose, PoseLandmark.NOSE),
            lik(pose, PoseLandmark.LEFT_EAR),
            lik(pose, PoseLandmark.RIGHT_EAR)
        )
        val shoulder = maxOf(
            lik(pose, PoseLandmark.LEFT_SHOULDER),
            lik(pose, PoseLandmark.RIGHT_SHOULDER)
        )
        if (head < PRESENT_TH || shoulder < PRESENT_TH) return notPresent()
        // 자세 알림이 꺼져 있으면 '자리에 있는지'만 판단
        if (!postureOn) return PostureResult(true, false, false, "")
        return if (mode == PostureMode.FRONT) front(pose) else side(pose)
    }

    private fun notPresent() = PostureResult(false, false, false, "사람이 보이지 않아요")

    private fun side(pose: Pose): PostureResult {
        val leftScore = lik(pose, PoseLandmark.LEFT_EAR) + lik(pose, PoseLandmark.LEFT_SHOULDER)
        val rightScore = lik(pose, PoseLandmark.RIGHT_EAR) + lik(pose, PoseLandmark.RIGHT_SHOULDER)
        val useLeft = leftScore >= rightScore
        val ear = lm(pose, if (useLeft) PoseLandmark.LEFT_EAR else PoseLandmark.RIGHT_EAR)
        val sh = lm(pose, if (useLeft) PoseLandmark.LEFT_SHOULDER else PoseLandmark.RIGHT_SHOULDER)
        val nose = lm(pose, PoseLandmark.NOSE)

        if (ear == null || sh == null ||
            ear.inFrameLikelihood < MEASURE_TH || sh.inFrameLikelihood < MEASURE_TH
        ) {
            return PostureResult(true, false, false, "귀와 어깨가 잘 보이게 카메라를 옮겨 주세요")
        }

        val e = ear.position
        val s = sh.position
        val neck = deg(atan2(abs(e.x - s.x), s.y - e.y))

        var headDown = 0f
        var hasHead = false
        if (nose != null && nose.inFrameLikelihood >= MEASURE_TH) {
            val n = nose.position
            headDown = deg(atan2(n.y - e.y, abs(n.x - e.x)))
            hasHead = true
        }

        val neckBad = neck > neckLimit
        val headBad = hasHead && headDown > headDownLimit
        val msg = buildString {
            append("목 기울기 ${neck.toInt()}°  (기준 ${neckLimit}°)")
            if (hasHead) append("\n고개 숙임 ${headDown.toInt()}°  (기준 ${headDownLimit}°)")
            when {
                neckBad && headBad -> append("\n⚠ 목이 나오고 고개를 너무 숙였어요")
                neckBad -> append("\n⚠ 목이 앞으로 나왔어요 (거북목)")
                headBad -> append("\n⚠ 고개를 너무 숙였어요")
            }
        }
        return PostureResult(true, true, neckBad || headBad, msg, neck, headDown, hasHead)
    }

    private fun front(pose: Pose): PostureResult {
        val ls = lm(pose, PoseLandmark.LEFT_SHOULDER)
        val rs = lm(pose, PoseLandmark.RIGHT_SHOULDER)
        val nose = lm(pose, PoseLandmark.NOSE)
        if (ls == null || rs == null || nose == null ||
            ls.inFrameLikelihood < MEASURE_TH || rs.inFrameLikelihood < MEASURE_TH ||
            nose.inFrameLikelihood < MEASURE_TH
        ) {
            return PostureResult(true, false, false, "얼굴과 양쪽 어깨가 보이게 카메라를 옮겨 주세요")
        }
        val l = ls.position
        val r = rs.position
        val n = nose.position
        val sw = hypot(l.x - r.x, l.y - r.y)
        if (sw < 10f) return PostureResult(true, false, false, "어깨가 잘 보이지 않아요")

        val midY = (l.y + r.y) / 2f
        val height = (midY - n.y) / sw * 100f
        val tilt = deg(atan2(abs(l.y - r.y), abs(l.x - r.x)))

        val lowBad = height < frontHeightLimit
        val tiltBad = tilt > tiltLimit
        val msg = buildString {
            append("머리 높이 ${height.toInt()}  (최소 ${frontHeightLimit})")
            append("\n어깨 기울기 ${tilt.toInt()}°  (기준 ${tiltLimit}°)")
            when {
                lowBad -> append("\n⚠ 고개가 너무 내려갔어요")
                tiltBad -> append("\n⚠ 몸이 한쪽으로 기울었어요")
            }
        }
        return PostureResult(true, true, lowBad || tiltBad, msg, height, tilt, true)
    }

    /** 여러 번 잰 '바른 자세' 값의 평균에 여유를 더해 기준값 저장 */
    fun calibrate(v1: Float, v2: Float?): String {
        val msg: String
        if (mode == PostureMode.FRONT) {
            val h = (v1 * 0.75f).toInt().coerceIn(10, 150)
            val t = ((v2 ?: 0f) + 8f).toInt().coerceIn(8, 45)
            prefs.frontHeightLimit = h
            prefs.shoulderTiltLimit = t
            msg = "머리 높이 최소 $h, 어깨 기울기 기준 ${t}°"
        } else {
            val neck = (v1 + 12f).toInt().coerceIn(10, 80)
            prefs.setNeckLimit(mode, neck)
            msg = if (v2 != null) {
                val hd = (v2 + 15f).toInt().coerceIn(10, 85)
                prefs.setHeadDownLimit(mode, hd)
                "목 기울기 기준 ${neck}°, 고개 숙임 기준 ${hd}°"
            } else {
                "목 기울기 기준 ${neck}°"
            }
        }
        reload()
        return msg
    }

    companion object {
        private const val PRESENT_TH = 0.5f
        private const val MEASURE_TH = 0.5f
    }
}
