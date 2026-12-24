package com.studymate.app

import android.content.res.ColorStateList
import android.graphics.Typeface
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup

/**
 * '공부 화면에 보일 것'을 고르는 아래쪽 창.
 * 켠 항목은 코랄색으로 불이 들어오고, 끈 항목은 회색이에요.
 * 공부 화면과 설정 화면에서 함께 씀.
 */
object DisplayOptions {

    private class Item(
        val label: String,
        val get: (Prefs) -> Boolean,
        val set: (Prefs, Boolean) -> Unit,
        /** 자세 알림을 켰을 때만 보이는 항목 */
        val posture: Boolean = false
    )

    private val allItems = listOf(
        Item("타이머", { it.showTimer }, { p, v -> p.showTimer = v }),
        Item("목표 진행률", { it.showGoal }, { p, v -> p.showGoal = v }),
        Item("자세 수치", { it.showPostureInfo }, { p, v -> p.showPostureInfo = v }, posture = true),
        Item("자세선", { it.showGuide }, { p, v -> p.showGuide = v }, posture = true),
        Item("촬영 장수", { it.showShotCount }, { p, v -> p.showShotCount = v }),
        Item("기준 잡기 버튼", { it.showCalibrateButton }, { p, v -> p.showCalibrateButton = v }, posture = true),
        Item("경고 화면", { it.showWarningCard }, { p, v -> p.showWarningCard = v }, posture = true)
    )

    /** 기본값 */
    private val defaults = setOf("타이머", "자세선", "기준 잡기 버튼", "경고 화면")

    /**
     * @param onCalibrate 공부 화면에서 열었을 때만 넘김 → '지금 기준 잡기' 버튼이 생김
     * @param onChanged 항목을 켜고 끌 때마다 호출 (화면 바로 반영)
     */
    fun show(
        activity: AppCompatActivity,
        prefs: Prefs,
        onCalibrate: (() -> Unit)? = null,
        onChanged: () -> Unit = {}
    ) {
        val ctx = activity
        val items = allItems.filter { !it.posture || prefs.postureEnabled }
        val d = ctx.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()
        val ink = ContextCompat.getColor(ctx, R.color.ink)
        val sub = ContextCompat.getColor(ctx, R.color.ink_secondary)

        val dialog = BottomSheetDialog(ctx)
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(20), dp(24), dp(28))
        }

        root.addView(TextView(ctx).apply {
            text = "공부 화면에 보일 것"
            textSize = 20f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(ink)
        })
        root.addView(TextView(ctx).apply {
            text = "누르면 불이 들어온 항목만 화면에 보여요.\n'공부 중' 표시, 잠시 멈춤, 화면 가리기, 공부 마치기는 항상 보여요." +
                if (prefs.postureEnabled) "" else "\n자세 관련 항목은 설정에서 '자세 알림'을 켜면 나타나요."
            textSize = 13f
            setTextColor(sub)
            setLineSpacing(0f, 1.2f)
            setPadding(0, dp(6), 0, dp(14))
        })

        val group = ChipGroup(ctx).apply {
            chipSpacingHorizontal = dp(8)
            chipSpacingVertical = dp(8)
        }
        val chips = items.map { item ->
            Chip(ctx).apply {
                text = item.label
                textSize = 14f
                isCheckable = true
                isCheckedIconVisible = false
                chipBackgroundColor = ContextCompat.getColorStateList(ctx, R.color.chip_bg)
                setTextColor(ContextCompat.getColorStateList(ctx, R.color.chip_text))
                chipStrokeColor = ContextCompat.getColorStateList(ctx, R.color.chip_stroke)
                chipStrokeWidth = d
                chipMinHeight = dp(40).toFloat()
                isChecked = item.get(prefs)
                setOnCheckedChangeListener { _, checked ->
                    item.set(prefs, checked)
                    onChanged()
                }
                group.addView(this)
            }
        }
        root.addView(group)

        // 한 번에 고르기
        val quick = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.START
            setPadding(0, dp(10), 0, 0)
        }
        fun quickButton(label: String, action: () -> Unit) = MaterialButton(
            ctx, null, androidx.appcompat.R.attr.borderlessButtonStyle
        ).apply {
            text = label
            setTextColor(ink)
            textSize = 14f
            isAllCaps = false
            setOnClickListener { action() }
        }
        quick.addView(quickButton("기본으로") {
            items.forEachIndexed { i, item -> chips[i].isChecked = item.label in defaults }
        })
        quick.addView(quickButton("모두 보기") {
            chips.forEach { it.isChecked = true }
        })
        root.addView(quick)

        if (onCalibrate != null && prefs.postureEnabled) {
            root.addView(MaterialButton(ctx, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                text = "지금 기준 잡기 (${maxOf(3, prefs.countdownSeconds)}초 뒤)"
                setTextColor(ink)
                strokeColor = ColorStateList.valueOf(ink)
                cornerRadius = dp(12)
                isAllCaps = false
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(52)
                ).apply { topMargin = dp(8) }
                setOnClickListener {
                    dialog.dismiss()
                    onCalibrate()
                }
            })
        }

        dialog.setContentView(root)
        dialog.show()
    }
}
