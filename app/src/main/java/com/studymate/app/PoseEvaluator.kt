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
    /** 측면: 목 각도 / 정면: 머리 높이 지수 */
    val value1: Float = 0f,
    /** 측면: 고개 숙임 각도 / 정면: 어깨 기울기 */
    val value2: Float = 0f,
    val hasValue2: Boolean = false
)

/**
 * ML Kit 자세 인식 결과로 '자리에 있는지'와 '자세가 바른지'를 판단.
 *
 * 측면 모드
 *  - 목 각도: 어깨→귀 선이 수직에서 얼마나 앞으로 기울었는지 (거북목)
 *  - 고개 숙임: 귀→코 선이 수평에서 얼마나 아래로 내려갔는지 (책에 머리 박기)
 * 정면 모드
 *  - 머리 높이 지수: 어깨선 위로 코가 얼마나 높이 있는지 ÷ 어깨너비 × 100
 *  - 어깨 기울기: 양 어깨를 잇는 선의 기울기
 */
class PoseEvaluator(private val prefs: Prefs) {

    @Volatile private var sideMode = prefs.sideMode
    @Volatile private var neckLimit = prefs.neckLimit
    @Volatile private var headDownLimit = prefs.headDownLimit
    @Volatile private var frontHeightLimit = prefs.frontHeightLimit
    @Volatile private var tiltLimit = prefs.shoulderTiltLimit

    private fun reload() {
        sideMode = prefs.sideMode
        neckLimit = prefs.neckLimit
        headDownLimit = prefs.headDownLimit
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
        return if (sideMode) side(pose) else front(pose)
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
        // 이미지 좌표는 y가 아래로 커짐. 귀가 어깨 바로 위면 0°, 앞으로 나올수록 커짐
        val neck = deg(atan2(abs(e.x - s.x), s.y - e.y))

        var headDown = 0f
        var hasHead = false
        if (nose != null && nose.inFrameLikelihood >= MEASURE_TH) {
            val n = nose.position
            // 코가 귀보다 아래로 내려갈수록 + 값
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

    /** 지금 자세를 '바른 자세'로 보고 여유를 더해 기준값 저장 */
    fun calibrate(r: PostureResult): String {
        val msg: String
        if (sideMode) {
            val neck = (r.value1 + 12f).toInt().coerceIn(10, 80)
            prefs.neckLimit = neck
            msg = if (r.hasValue2) {
                val hd = (r.value2 + 15f).toInt().coerceIn(10, 85)
                prefs.headDownLimit = hd
                "목 기울기 기준 ${neck}°, 고개 숙임 기준 ${hd}°로 저장했어요."
            } else {
                "목 기울기 기준 ${neck}°로 저장했어요."
            }
        } else {
            val h = (r.value1 * 0.75f).toInt().coerceIn(10, 150)
            val t = (r.value2 + 8f).toInt().coerceIn(8, 45)
            prefs.frontHeightLimit = h
            prefs.shoulderTiltLimit = t
            msg = "머리 높이 최소 ${h}, 어깨 기울기 기준 ${t}°로 저장했어요."
        }
        reload()
        return msg
    }

    companion object {
        private const val PRESENT_TH = 0.5f
        private const val MEASURE_TH = 0.5f
    }
}
