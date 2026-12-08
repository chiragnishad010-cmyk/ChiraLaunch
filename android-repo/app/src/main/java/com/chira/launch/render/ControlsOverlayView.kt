package com.chira.launch.render

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Handler
import android.os.HandlerThread
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import kotlin.math.hypot

/**
 * Low-latency custom Android View overlay for in-game controls (avoids Compose recomposition).
 * Supports simultaneous multitouch (5+ pointers) and dispatches InputBridge callbacks on a
 * dedicated HandlerThread so input never blocks the UI thread.
 */
class ControlsOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val inputThread = HandlerThread("ChiraInputBridge").apply { start() }
    private val inputHandler = Handler(inputThread.looper)

    private var bridge: InputBridge? = null
    private var profile: ControlProfile = ControlProfileSerializer.defaultProfile()
    private var inMenuMode: Boolean = false

    private val pointerToElement = mutableMapOf<Int, String>()
    private val pressedIds = mutableSetOf<String>()
    private val toggledIds = mutableSetOf<String>()
    private var lastJoystickState = JoystickOutput(false, false, false, false, false)

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = resources.displayMetrics.density * 1.25f
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        textSize = resources.displayMetrics.density * 12f
        isFakeBoldText = true
    }
    private val rectPool = RectF()

    fun attachBridge(inputBridge: InputBridge) {
        bridge = inputBridge
    }

    fun setProfile(newProfile: ControlProfile) {
        profile = newProfile
        pressedIds.clear()
        pointerToElement.clear()
        invalidate()
    }

    fun setInMenuMode(inMenu: Boolean) {
        inMenuMode = inMenu
        invalidate()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        inputThread.quitSafely()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val density = resources.displayMetrics.density
        for (el in visibleElements()) {
            computeBounds(el, density, rectPool)
            val active = el.id in pressedIds || el.id in toggledIds
            val colorHex = if (active) el.pressedColorHex else el.normalColorHex
            val alpha = ((el.opacity * profile.globalOpacity).coerceIn(0.08f, 1f) * 255).toInt()

            fillPaint.color = safeParseColor(colorHex, Color.DKGRAY)
            fillPaint.alpha = alpha
            strokePaint.color = safeParseColor(el.borderColorHex, Color.GRAY)
            strokePaint.alpha = (alpha + 40).coerceAtMost(255)

            if (el.type == ControlType.JOYSTICK) {
                val cx = rectPool.centerX()
                val cy = rectPool.centerY()
                val r = rectPool.width() / 2f
                canvas.drawCircle(cx, cy, r, fillPaint)
                canvas.drawCircle(cx, cy, r, strokePaint)
                fillPaint.color = Color.WHITE
                fillPaint.alpha = (alpha * 0.7f).toInt()
                canvas.drawCircle(cx, cy, r * 0.34f, fillPaint)
            } else {
                val radius = el.cornerRadiusDp * density
                canvas.drawRoundRect(rectPool, radius, radius, fillPaint)
                canvas.drawRoundRect(rectPool, radius, radius, strokePaint)
                val textY = rectPool.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f
                canvas.drawText(el.label, rectPool.centerX(), textY, textPaint)
            }
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val density = resources.displayMetrics.density
        val actionIndex = event.actionIndex
        val pointerId = event.getPointerId(actionIndex)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val x = event.getX(actionIndex)
                val y = event.getY(actionIndex)
                val hit = visibleElements().lastOrNull { el ->
                    computeBounds(el, density, rectPool)
                    rectPool.contains(x, y)
                } ?: return false

                pointerToElement[pointerId] = hit.id
                if (hit.haptics) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)

                if (hit.type == ControlType.TOGGLE) {
                    val nowActive = if (hit.id in toggledIds) {
                        toggledIds.remove(hit.id)
                        false
                    } else {
                        toggledIds.add(hit.id)
                        true
                    }
                    dispatchElement(hit, nowActive)
                } else if (hit.type == ControlType.JOYSTICK) {
                    pressedIds.add(hit.id)
                    handleJoystickMove(hit, x, y, density)
                } else {
                    pressedIds.add(hit.id)
                    dispatchElement(hit, true)
                }
                invalidate()
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until event.pointerCount) {
                    val pid = event.getPointerId(i)
                    val id = pointerToElement[pid] ?: continue
                    val el = profile.elements.firstOrNull { it.id == id } ?: continue
                    if (el.type == ControlType.JOYSTICK) {
                        handleJoystickMove(el, event.getX(i), event.getY(i), density)
                    }
                }
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_CANCEL -> {
                val id = pointerToElement.remove(pointerId) ?: return false
                val el = profile.elements.firstOrNull { it.id == id } ?: return true
                pressedIds.remove(id)
                when (el.type) {
                    ControlType.TOGGLE -> Unit
                    ControlType.JOYSTICK -> applyJoystickState(JoystickOutput(false, false, false, false, false))
                    else -> dispatchElement(el, false)
                }
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun handleJoystickMove(el: ControlElement, x: Float, y: Float, density: Float) {
        computeBounds(el, density, rectPool)
        val radius = (rectPool.width() / 2f).coerceAtLeast(1f)
        val dx = x - rectPool.centerX()
        val dy = y - rectPool.centerY()
        val dist = hypot(dx.toDouble(), dy.toDouble()).toFloat()
        val scale = if (dist > radius) radius / dist else 1f
        val nx = (dx * scale) / radius
        val ny = (dy * scale) / radius
        val next = ControlsMath.evaluateJoystick(nx, ny, profile.joystickDeadzone, el.sprintLock)
        applyJoystickState(next)
    }

    private fun applyJoystickState(next: JoystickOutput) {
        val prev = lastJoystickState
        if (prev == next) return
        lastJoystickState = next
        val target = bridge ?: return
        inputHandler.post {
            if (prev.w != next.w) target.sendKey(GlfwKeys.KEY_W, if (next.w) GlfwKeys.PRESS else GlfwKeys.RELEASE)
            if (prev.a != next.a) target.sendKey(GlfwKeys.KEY_A, if (next.a) GlfwKeys.PRESS else GlfwKeys.RELEASE)
            if (prev.s != next.s) target.sendKey(GlfwKeys.KEY_S, if (next.s) GlfwKeys.PRESS else GlfwKeys.RELEASE)
            if (prev.d != next.d) target.sendKey(GlfwKeys.KEY_D, if (next.d) GlfwKeys.PRESS else GlfwKeys.RELEASE)
            if (prev.sprintLocked != next.sprintLocked) {
                target.sendKey(GlfwKeys.KEY_LEFT_CONTROL, if (next.sprintLocked) GlfwKeys.PRESS else GlfwKeys.RELEASE)
            }
        }
    }

    private fun dispatchElement(el: ControlElement, pressed: Boolean) {
        val target = bridge ?: return
        val action = if (pressed) GlfwKeys.PRESS else GlfwKeys.RELEASE
        inputHandler.post {
            when {
                el.mouseButton != null -> target.sendMouseButton(el.mouseButton, action)
                el.type == ControlType.SCROLL_UP && pressed -> target.sendScroll(0.0, 1.0)
                el.type == ControlType.SCROLL_DOWN && pressed -> target.sendScroll(0.0, -1.0)
                el.type == ControlType.COMBO -> ControlsMath.dispatchCombo(el.keys, pressed, target)
                el.keys.isNotEmpty() -> target.sendKey(el.keys.first(), action, 0)
            }
        }
    }

    private fun visibleElements(): List<ControlElement> = profile.elements.filter { el ->
        when (el.visibility) {
            VisibilityRule.ALWAYS -> true
            VisibilityRule.IN_GAME -> !inMenuMode
            VisibilityRule.IN_MENU -> inMenuMode
        }
    }

    private fun computeBounds(el: ControlElement, density: Float, out: RectF) {
        val (cx, cy) = ControlsMath.resolvePixelPosition(
            el.xPercent, el.yPercent, el.offsetXDp, el.offsetYDp, width, height, density
        )
        val halfW = (el.widthDp * profile.globalScale * density) / 2f
        val halfH = (el.heightDp * profile.globalScale * density) / 2f
        out.set(cx - halfW, cy - halfH, cx + halfW, cy + halfH)
    }

    private fun safeParseColor(hex: String, fallback: Int): Int =
        try { Color.parseColor(hex) } catch (_: IllegalArgumentException) { fallback }
}
