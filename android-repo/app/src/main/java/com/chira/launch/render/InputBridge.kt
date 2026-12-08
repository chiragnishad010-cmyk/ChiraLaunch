package com.chira.launch.render

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * Clean input bridge implemented by the native GLFW / renderer surface layer.
 * Matches standard GLFW action constants: 0 = RELEASE, 1 = PRESS, 2 = REPEAT.
 */
interface InputBridge {
    fun sendKey(glfwKey: Int, action: Int, mods: Int = 0)
    fun sendMouseButton(button: Int, action: Int)
    fun sendCursorPos(x: Double, y: Double)
    fun sendScroll(dx: Double, dy: Double)
    fun sendChar(codepoint: Int)
}

object GlfwKeys {
    const val RELEASE = 0
    const val PRESS = 1
    const val KEY_W = 87
    const val KEY_A = 65
    const val KEY_S = 83
    const val KEY_D = 68
    const val KEY_E = 69
    const val KEY_F = 70
    const val KEY_Q = 81
    const val KEY_T = 84
    const val KEY_SPACE = 32
    const val KEY_ESCAPE = 256
    const val KEY_TAB = 258
    const val KEY_LEFT_SHIFT = 340
    const val KEY_LEFT_CONTROL = 341
    const val KEY_F1 = 290
    const val KEY_F2 = 291
    const val KEY_F3 = 292
    const val KEY_F5 = 294
    const val MOUSE_LEFT = 0
    const val MOUSE_RIGHT = 1
}

@Serializable
enum class ControlType {
    BUTTON,
    COMBO,
    TOGGLE,
    JOYSTICK,
    LOOK_PAD,
    SCROLL_UP,
    SCROLL_DOWN,
    COMMAND,
    HOTBAR,
    DPAD,
    QUICK_MENU
}

@Serializable
enum class VisibilityRule {
    ALWAYS,
    IN_GAME,
    IN_MENU
}

@Serializable
data class ControlElement(
    val id: String,
    val type: ControlType,
    val label: String,
    val xPercent: Float,
    val yPercent: Float,
    val offsetXDp: Float = 0f,
    val offsetYDp: Float = 0f,
    val widthDp: Float = 56f,
    val heightDp: Float = 56f,
    val opacity: Float = 0.72f,
    val cornerRadiusDp: Float = 12f,
    val normalColorHex: String = "#171F2B",
    val pressedColorHex: String = "#10B981",
    val borderColorHex: String = "#334155",
    val visibility: VisibilityRule = VisibilityRule.ALWAYS,
    val haptics: Boolean = true,
    val swipeable: Boolean = false,
    val holdMode: Boolean = true,
    val keys: List<Int> = emptyList(),
    val mouseButton: Int? = null,
    val sprintLock: Boolean = true,
    val commandText: String = ""
)

@Serializable
data class ControlProfile(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val id: String,
    val name: String,
    val globalScale: Float = 1.0f,
    val globalOpacity: Float = 0.85f,
    val joystickDeadzone: Float = 0.18f,
    val cameraSensitivity: Float = 1.0f,
    val invertY: Boolean = false,
    val elements: List<ControlElement> = emptyList()
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
    }
}

data class JoystickOutput(
    val w: Boolean,
    val a: Boolean,
    val s: Boolean,
    val d: Boolean,
    val sprintLocked: Boolean
)

object ControlsMath {
    /** Computes 8-way WASD directions and optional top-edge sprint lock from normalized [-1, 1] deltas. */
    fun evaluateJoystick(
        nx: Float,
        ny: Float,
        deadzone: Float = 0.18f,
        sprintLockEnabled: Boolean = true
    ): JoystickOutput {
        val dz = deadzone.coerceIn(0.02f, 0.8f)
        val mag = hypot(nx.toDouble(), ny.toDouble()).toFloat()
        if (mag < dz) {
            return JoystickOutput(false, false, false, false, false)
        }
        val angleDeg = Math.toDegrees(atan2((-ny).toDouble(), nx.toDouble()))
        val norm = if (angleDeg < 0) angleDeg + 360.0 else angleDeg
        val d = norm <= 67.5 || norm >= 292.5
        val w = norm in 22.5..157.5
        val a = norm in 112.5..247.5
        val s = norm in 202.5..337.5
        val sprint = sprintLockEnabled && w && !s && ny <= -0.92f && abs(nx) <= 0.35f
        return JoystickOutput(w = w, a = a, s = s, d = d, sprintLocked = sprint)
    }

    /** Converts percentage position + dp offset into pixel coordinates safe across rotations. */
    fun resolvePixelPosition(
        xPercent: Float,
        yPercent: Float,
        offsetXDp: Float,
        offsetYDp: Float,
        viewportWidthPx: Int,
        viewportHeightPx: Int,
        density: Float
    ): Pair<Float, Float> {
        val x = (xPercent.coerceIn(0f, 100f) / 100f) * viewportWidthPx + offsetXDp * density
        val y = (yPercent.coerceIn(0f, 100f) / 100f) * viewportHeightPx + offsetYDp * density
        return x to y
    }

    /** Dispatches multi-key combo in press order and releases in reverse LIFO order. */
    fun dispatchCombo(keys: List<Int>, pressed: Boolean, bridge: InputBridge) {
        val bounded = keys.take(4)
        if (pressed) {
            for (k in bounded) bridge.sendKey(k, GlfwKeys.PRESS, 0)
        } else {
            for (k in bounded.asReversed()) bridge.sendKey(k, GlfwKeys.RELEASE, 0)
        }
    }
}

object ControlProfileSerializer {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    fun defaultProfile(): ControlProfile = ControlProfile(
        id = "default",
        name = "Default Survival",
        elements = listOf(
            ControlElement("joy", ControlType.JOYSTICK, "Move", 12f, 70f, widthDp = 132f, heightDp = 132f),
            ControlElement("jump", ControlType.BUTTON, "Jump", 86f, 76f, widthDp = 64f, heightDp = 64f, keys = listOf(GlfwKeys.KEY_SPACE)),
            ControlElement("sneak", ControlType.TOGGLE, "Sneak", 76f, 82f, widthDp = 54f, heightDp = 54f, keys = listOf(GlfwKeys.KEY_LEFT_SHIFT)),
            ControlElement("attack", ControlType.BUTTON, "ATK", 88f, 54f, widthDp = 60f, heightDp = 60f, mouseButton = GlfwKeys.MOUSE_LEFT),
            ControlElement("use", ControlType.BUTTON, "USE", 77f, 60f, widthDp = 56f, heightDp = 56f, mouseButton = GlfwKeys.MOUSE_RIGHT),
            ControlElement("inv", ControlType.BUTTON, "INV", 50f, 92f, widthDp = 48f, heightDp = 40f, keys = listOf(GlfwKeys.KEY_E)),
            ControlElement("chat", ControlType.BUTTON, "Chat", 56f, 8f, widthDp = 50f, heightDp = 36f, keys = listOf(GlfwKeys.KEY_T)),
            ControlElement("f5", ControlType.BUTTON, "F5", 64f, 8f, widthDp = 44f, heightDp = 36f, keys = listOf(GlfwKeys.KEY_F5)),
            ControlElement("f3", ControlType.BUTTON, "F3", 71f, 8f, widthDp = 44f, heightDp = 36f, keys = listOf(GlfwKeys.KEY_F3)),
            ControlElement("esc", ControlType.BUTTON, "Menu", 6f, 8f, widthDp = 54f, heightDp = 36f, keys = listOf(GlfwKeys.KEY_ESCAPE))
        )
    )

    /** Safe decode that validates schemaVersion and falls back to defaultProfile on corrupt JSON. */
    fun parseOrDefault(raw: String): ControlProfile {
        return try {
            val decoded = json.decodeFromString(ControlProfile.serializer(), raw)
            if (decoded.schemaVersion <= 0 || decoded.elements.isEmpty()) {
                defaultProfile()
            } else {
                decoded.copy(
                    schemaVersion = ControlProfile.CURRENT_SCHEMA_VERSION,
                    globalScale = decoded.globalScale.coerceIn(0.5f, 2.0f),
                    globalOpacity = decoded.globalOpacity.coerceIn(0.15f, 1.0f),
                    joystickDeadzone = decoded.joystickDeadzone.coerceIn(0.05f, 0.7f)
                )
            }
        } catch (_: Exception) {
            defaultProfile()
        }
    }

    fun encode(profile: ControlProfile): String = json.encodeToString(ControlProfile.serializer(), profile)
}
