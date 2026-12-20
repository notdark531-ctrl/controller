package com.example.phonepad

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.min

/** Full-screen multi-touch gamepad: two sticks, D-pad, A/B/X/Y, bumpers, triggers, Select/Start. */
class ControllerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    fun interface Listener {
        fun onState(buttons: Int, hat: Int, lx: Int, ly: Int, rx: Int, ry: Int)
    }

    var listener: Listener? = null

    // Button bit positions in the HID report
    private companion object {
        const val A = 0
        const val B = 1
        const val X = 2
        const val Y = 3
        const val LB = 4
        const val RB = 5
        const val LT = 6
        const val RT = 7
        const val SELECT = 8
        const val START = 9
        const val L3 = 10
        const val R3 = 11
    }

    private class Btn(val bit: Int, val label: String, val round: Boolean) {
        val rect = RectF()
        var cx = 0f
        var cy = 0f
        var r = 0f
        fun hit(x: Float, y: Float) =
            if (round) hypot(x - cx, y - cy) <= r * 1.15f else rect.contains(x, y)
    }

    private class Stick(val bit: Int) {
        var cx = 0f
        var cy = 0f
        var r = 0f
        var pointerId = -1
        var dx = 0f // -1..1
        var dy = 0f
    }

    private val buttons = listOf(
        Btn(A, "A", true), Btn(B, "B", true), Btn(X, "X", true), Btn(Y, "Y", true),
        Btn(LB, "LB", false), Btn(RB, "RB", false), Btn(LT, "LT", false), Btn(RT, "RT", false),
        Btn(SELECT, "SEL", false), Btn(START, "START", false),
    )
    private val left = Stick(L3)
    private val right = Stick(R3)

    // D-pad
    private var dpadCx = 0f
    private var dpadCy = 0f
    private var dpadR = 0f
    private var hat = 0

    private var pressedMask = 0
    private var lastSent = longArrayOf(-1, -1, -1, -1, -1, -1)

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF2A2F3A.toInt() }
    private val fillOn = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF4C8DFF.toInt() }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF565E70.toInt(); style = Paint.Style.STROKE; strokeWidth = 4f
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFE8ECF4.toInt(); textAlign = Paint.Align.CENTER; isFakeBoldText = true
    }

    init {
        setBackgroundColor(0xFF12151C.toInt())
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val u = min(w, h) / 100f // layout unit

        // Left side: stick (lower), D-pad (upper)
        left.cx = w * 0.17f; left.cy = h * 0.68f; left.r = u * 17
        dpadCx = w * 0.17f; dpadCy = h * 0.33f; dpadR = u * 15
        // Right side: face buttons (upper), stick (lower)
        right.cx = w * 0.80f; right.cy = h * 0.74f; right.r = u * 17
        val fx = w * 0.83f; val fy = h * 0.33f; val fo = u * 13; val fr = u * 7.5f
        place("A", fx, fy + fo, fr)
        place("B", fx + fo, fy, fr)
        place("X", fx - fo, fy, fr)
        place("Y", fx, fy - fo, fr)

        // Shoulders along the top
        val bw = u * 22; val bh = u * 9
        rectBtn("LT", w * 0.04f, h * 0.02f, bw, bh)
        rectBtn("LB", w * 0.04f + bw + u * 2, h * 0.02f, bw, bh)
        rectBtn("RB", w - w * 0.04f - 2 * bw - u * 2, h * 0.02f, bw, bh)
        rectBtn("RT", w - w * 0.04f - bw, h * 0.02f, bw, bh)

        // Select / Start in the middle
        rectBtn("SEL", w * 0.5f - u * 22, h * 0.62f, u * 18, u * 8)
        rectBtn("START", w * 0.5f + u * 4, h * 0.62f, u * 18, u * 8)

        text.textSize = u * 5
    }

    private fun place(label: String, cx: Float, cy: Float, r: Float) {
        buttons.first { it.label == label }.apply { this.cx = cx; this.cy = cy; this.r = r }
    }

    private fun rectBtn(label: String, x: Float, y: Float, w: Float, h: Float) {
        buttons.first { it.label == label }.rect.set(x, y, x + w, y + h)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val action = e.actionMasked
        val liftedIndex = if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP) e.actionIndex else -1

        when (action) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val i = e.actionIndex
                val id = e.getPointerId(i)
                val x = e.getX(i); val y = e.getY(i)
                when {
                    left.pointerId == -1 && hypot(x - left.cx, y - left.cy) <= left.r * 1.8f -> left.pointerId = id
                    right.pointerId == -1 && hypot(x - right.cx, y - right.cy) <= right.r * 1.8f -> right.pointerId = id
                }
                performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val id = e.getPointerId(e.actionIndex)
                if (left.pointerId == id) release(left)
                if (right.pointerId == id) release(right)
            }
            MotionEvent.ACTION_CANCEL -> {
                release(left); release(right)
            }
        }

        // Recompute everything from the pointers currently on the screen
        var mask = 0
        var hatDir = 0
        for (i in 0 until e.pointerCount) {
            if (i == liftedIndex || action == MotionEvent.ACTION_CANCEL) continue
            val id = e.getPointerId(i)
            val x = e.getX(i); val y = e.getY(i)
            when (id) {
                left.pointerId -> updateStick(left, x, y)
                right.pointerId -> updateStick(right, x, y)
                else -> {
                    for (b in buttons) if (b.hit(x, y)) mask = mask or (1 shl b.bit)
                    val d = dpadDirection(x, y)
                    if (d != 0) hatDir = d
                }
            }
        }
        pressedMask = mask
        hat = hatDir
        emit()
        invalidate()
        return true
    }

    private fun release(s: Stick) {
        s.pointerId = -1; s.dx = 0f; s.dy = 0f
    }

    private fun updateStick(s: Stick, x: Float, y: Float) {
        var dx = (x - s.cx) / s.r
        var dy = (y - s.cy) / s.r
        val len = hypot(dx, dy)
        if (len > 1f) { dx /= len; dy /= len }
        s.dx = dx; s.dy = dy
    }

    /** 1=N, 2=NE, 3=E, 4=SE, 5=S, 6=SW, 7=W, 8=NW, 0=none */
    private fun dpadDirection(x: Float, y: Float): Int {
        val dx = x - dpadCx
        val dy = y - dpadCy
        val dist = hypot(dx, dy)
        if (dist > dpadR * 1.6f || dist < dpadR * 0.25f) return 0
        // angle: 0 = up, clockwise
        var deg = Math.toDegrees(atan2(dx.toDouble(), -dy.toDouble()))
        if (deg < 0) deg += 360.0
        return ((deg + 22.5) / 45.0).toInt() % 8 + 1
    }

    private fun emit() {
        val lx = (left.dx * 127).toInt(); val ly = (left.dy * 127).toInt()
        val rx = (right.dx * 127).toInt(); val ry = (right.dy * 127).toInt()
        // stick click: double-tap not implemented; L3/R3 stay unpressed by default
        val state = longArrayOf(pressedMask.toLong(), hat.toLong(), lx.toLong(), ly.toLong(), rx.toLong(), ry.toLong())
        if (state.contentEquals(lastSent)) return
        lastSent = state
        listener?.onState(pressedMask, hat, lx, ly, rx, ry)
    }

    override fun onDraw(c: Canvas) {
        // Sticks
        drawStick(c, left)
        drawStick(c, right)

        // D-pad
        val arm = dpadR * 0.55f
        val len = dpadR * 1.5f
        val dirs = mapOf(
            1 to RectF(dpadCx - arm, dpadCy - len, dpadCx + arm, dpadCy - arm * 0.2f),
            3 to RectF(dpadCx + arm * 0.2f, dpadCy - arm, dpadCx + len, dpadCy + arm),
            5 to RectF(dpadCx - arm, dpadCy + arm * 0.2f, dpadCx + arm, dpadCy + len),
            7 to RectF(dpadCx - len, dpadCy - arm, dpadCx - arm * 0.2f, dpadCy + arm),
        )
        for ((d, r) in dirs) {
            val on = hat == d || hat == (d % 8) + 1 || hat == ((d + 6) % 8) + 1
            c.drawRoundRect(r, 14f, 14f, if (on) fillOn else fill)
            c.drawRoundRect(r, 14f, 14f, stroke)
        }

        // Buttons
        for (b in buttons) {
            val on = pressedMask and (1 shl b.bit) != 0
            val p = if (on) fillOn else fill
            if (b.round) {
                c.drawCircle(b.cx, b.cy, b.r, p)
                c.drawCircle(b.cx, b.cy, b.r, stroke)
                c.drawText(b.label, b.cx, b.cy + text.textSize / 3, text)
            } else {
                c.drawRoundRect(b.rect, 18f, 18f, p)
                c.drawRoundRect(b.rect, 18f, 18f, stroke)
                c.drawText(b.label, b.rect.centerX(), b.rect.centerY() + text.textSize / 3, text)
            }
        }
    }

    private fun drawStick(c: Canvas, s: Stick) {
        c.drawCircle(s.cx, s.cy, s.r, fill)
        c.drawCircle(s.cx, s.cy, s.r, stroke)
        val kx = s.cx + s.dx * s.r
        val ky = s.cy + s.dy * s.r
        c.drawCircle(kx, ky, s.r * 0.45f, if (s.pointerId != -1) fillOn else fill)
        c.drawCircle(kx, ky, s.r * 0.45f, stroke)
    }
}
