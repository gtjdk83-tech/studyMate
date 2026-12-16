package com.studymate.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PointF
import android.util.AttributeSet
import android.view.View
import com.google.mlkit.vision.pose.Pose
import com.google.mlkit.vision.pose.PoseLandmark
import kotlin.math.max

/** 카메라 화면 위에 귀-어깨-코 선을 그려 줌 (초록: 바른 자세, 빨강: 나쁜 자세) */
class PoseOverlayView(context: Context, attrs: AttributeSet?) : View(context, attrs) {

    private var pose: Pose? = null
    private var imgW = 0
    private var imgH = 0
    private var mirror = false
    private var bad = false

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 10f
        strokeCap = Paint.Cap.ROUND
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    private val pairs = listOf(
        PoseLandmark.LEFT_EAR to PoseLandmark.LEFT_SHOULDER,
        PoseLandmark.RIGHT_EAR to PoseLandmark.RIGHT_SHOULDER,
        PoseLandmark.LEFT_SHOULDER to PoseLandmark.RIGHT_SHOULDER,
        PoseLandmark.NOSE to PoseLandmark.LEFT_EAR,
        PoseLandmark.NOSE to PoseLandmark.RIGHT_EAR,
        PoseLandmark.LEFT_SHOULDER to PoseLandmark.LEFT_HIP,
        PoseLandmark.RIGHT_SHOULDER to PoseLandmark.RIGHT_HIP
    )
    private val points = listOf(
        PoseLandmark.NOSE, PoseLandmark.LEFT_EAR, PoseLandmark.RIGHT_EAR,
        PoseLandmark.LEFT_SHOULDER, PoseLandmark.RIGHT_SHOULDER
    )

    fun update(pose: Pose?, w: Int, h: Int, mirror: Boolean, bad: Boolean) {
        this.pose = pose
        this.imgW = w
        this.imgH = h
        this.mirror = mirror
        this.bad = bad
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val p = pose ?: return
        if (imgW == 0 || imgH == 0) return

        // PreviewView 기본값(FILL_CENTER)과 같은 방식으로 좌표 변환
        val scale = max(width.toFloat() / imgW, height.toFloat() / imgH)
        val offX = (width - imgW * scale) / 2f
        val offY = (height - imgH * scale) / 2f
        fun map(pt: PointF): PointF {
            var x = pt.x * scale + offX
            val y = pt.y * scale + offY
            if (mirror) x = width - x
            return PointF(x, y)
        }

        val color = if (bad) Color.rgb(255, 82, 82) else Color.rgb(105, 240, 174)
        linePaint.color = color
        dotPaint.color = color

        for ((a, b) in pairs) {
            val la = p.getPoseLandmark(a) ?: continue
            val lb = p.getPoseLandmark(b) ?: continue
            if (la.inFrameLikelihood < 0.5f || lb.inFrameLikelihood < 0.5f) continue
            val pa = map(la.position)
            val pb = map(lb.position)
            canvas.drawLine(pa.x, pa.y, pb.x, pb.y, linePaint)
        }
        for (t in points) {
            val l = p.getPoseLandmark(t) ?: continue
            if (l.inFrameLikelihood < 0.5f) continue
            val pt = map(l.position)
            canvas.drawCircle(pt.x, pt.y, 12f, dotPaint)
        }
    }
}
