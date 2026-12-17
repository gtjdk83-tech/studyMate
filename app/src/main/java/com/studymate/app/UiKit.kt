package com.studymate.app

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.random.Random

/** 화면 요소 등장·강조 애니메이션 모음 */
object Anim {
    private fun dp(v: View, d: Float) = d * v.resources.displayMetrics.density

    /** 아래에서 살짝 떠오르며 나타나기 */
    fun fadeUp(v: View, delay: Long = 0L) {
        v.alpha = 0f
        v.translationY = dp(v, 20f)
        v.animate().alpha(1f).translationY(0f)
            .setStartDelay(delay).setDuration(420)
            .setInterpolator(DecelerateInterpolator(1.6f))
            .start()
    }

    /** 통통 튀며 커지기 (카운트다운 숫자, 축하 그림) */
    fun pop(v: View) {
        v.animate().cancel()
        v.alpha = 0f
        v.scaleX = 0.5f
        v.scaleY = 0.5f
        v.animate().alpha(1f).scaleX(1f).scaleY(1f)
            .setStartDelay(0).setDuration(380)
            .setInterpolator(OvershootInterpolator(2.2f))
            .start()
    }

    /** 부드럽게 깜빡이기 (경고 테두리). 멈출 때는 cancel() */
    fun pulse(v: View): ObjectAnimator =
        ObjectAnimator.ofFloat(v, View.ALPHA, 0.25f, 1f).apply {
            duration = 650
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            start()
        }

    /** 좌우로 살짝 흔들기 (경고 카드) */
    fun shake(v: View) {
        ObjectAnimator.ofFloat(v, View.TRANSLATION_X, 0f, 18f, -18f, 12f, -12f, 6f, -6f, 0f).apply {
            duration = 500
            start()
        }
    }
}

/** 목표 진행률을 원형 게이지로 보여 주고, 값이 바뀌면 부드럽게 차오름 */
class ProgressRingView(context: Context, attrs: AttributeSet?) : View(context, attrs) {

    private var progress = 0f
    private var animator: ValueAnimator? = null
    private val rect = RectF()

    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.parseColor("#EBEBEB")
        strokeCap = Paint.Cap.ROUND
    }
    private val bar = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.parseColor("#FF385C")
        strokeCap = Paint.Cap.ROUND
    }
    private val big = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#222222")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#6A6A6A")
        textAlign = Paint.Align.CENTER
    }

    var label: String = "목표"
        set(value) { field = value; invalidate() }

    fun setProgress(value: Float, animate: Boolean = true) {
        val target = value.coerceIn(0f, 1f)
        animator?.cancel()
        if (!animate) {
            progress = target
            invalidate()
            return
        }
        animator = ValueAnimator.ofFloat(progress, target).apply {
            duration = 1000
            interpolator = DecelerateInterpolator(1.5f)
            addUpdateListener {
                progress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val size = min(width, height).toFloat()
        if (size <= 0f) return
        val sw = size * 0.1f
        track.strokeWidth = sw
        bar.strokeWidth = sw
        val cx = width / 2f
        val cy = height / 2f
        val r = size / 2f - sw / 2f
        rect.set(cx - r, cy - r, cx + r, cy + r)
        canvas.drawArc(rect, 0f, 360f, false, track)
        if (progress > 0f) canvas.drawArc(rect, -90f, 360f * progress, false, bar)

        big.textSize = size * 0.22f
        small.textSize = size * 0.12f
        canvas.drawText("${(progress * 100).roundToInt()}%", cx, cy + big.textSize * 0.2f, big)
        canvas.drawText(label, cx, cy + big.textSize * 0.2f + small.textSize * 1.3f, small)
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        super.onDetachedFromWindow()
    }
}

/** 목표 달성 때 터지는 색종이 */
class ConfettiView(context: Context, attrs: AttributeSet?) : View(context, attrs) {

    private class Piece(
        var x: Float, var y: Float,
        var vx: Float, var vy: Float,
        var rot: Float, val vr: Float,
        val color: Int, val w: Float, val h: Float
    )

    private val pieces = mutableListOf<Piece>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var animator: ValueAnimator? = null
    private var lastT = 0f
    private var fade = 1f

    private val colors = intArrayOf(
        Color.parseColor("#FF385C"), Color.parseColor("#FFB400"),
        Color.parseColor("#00A699"), Color.parseColor("#428BFF"),
        Color.parseColor("#8E5CF7"), Color.parseColor("#FC642D")
    )

    fun burst() {
        if (width == 0 || height == 0) return
        val d = resources.displayMetrics.density
        pieces.clear()
        repeat(90) {
            pieces += Piece(
                x = width / 2f + (Random.nextFloat() - 0.5f) * width * 0.2f,
                y = height * 0.4f,
                vx = (Random.nextFloat() - 0.5f) * width * 1.6f,
                vy = -(0.5f + Random.nextFloat()) * height * 0.9f,
                rot = Random.nextFloat() * 360f,
                vr = (Random.nextFloat() - 0.5f) * 720f,
                color = colors[Random.nextInt(colors.size)],
                w = (5 + Random.nextInt(5)) * d,
                h = (9 + Random.nextInt(7)) * d
            )
        }
        visibility = VISIBLE
        animator?.cancel()
        lastT = 0f
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = DURATION
            interpolator = LinearInterpolator()
            addUpdateListener {
                val t = it.animatedValue as Float
                val dt = (t - lastT) * DURATION / 1000f
                lastT = t
                fade = if (t > 0.7f) (1f - t) / 0.3f else 1f
                val g = height * 1.4f
                for (p in pieces) {
                    p.vy += g * dt
                    p.vx *= 0.985f
                    p.x += p.vx * dt
                    p.y += p.vy * dt
                    p.rot += p.vr * dt
                }
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    pieces.clear()
                    visibility = GONE
                }
            })
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        for (p in pieces) {
            paint.color = p.color
            paint.alpha = (255 * fade).toInt().coerceIn(0, 255)
            canvas.save()
            canvas.translate(p.x, p.y)
            canvas.rotate(p.rot)
            canvas.drawRect(-p.w / 2, -p.h / 2, p.w / 2, p.h / 2, paint)
            canvas.restore()
        }
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        super.onDetachedFromWindow()
    }

    companion object {
        private const val DURATION = 2800L
    }
}
