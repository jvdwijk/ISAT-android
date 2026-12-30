package com.aynstars.companion

import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import kotlin.math.abs

/**
 * Thor controller state, in W3C "standard gamepad" button order (what RPG Maker's
 * Input._updateGamepadState and nwcompat's VirtualGamepad use).
 *
 * Written from the UI thread (key/motion events), read from the JS bridge thread
 * once per game frame — hence @Volatile / synchronized.
 *
 * A press shorter than [MIN_HOLD_MS] is held until that time has passed, so a quick tap
 * can't fall between two game polls and get lost.
 */
class ThorPad {
    @Volatile private var held = 0          // buttons physically down (keys)
    @Volatile private var hatMask = 0       // D-pad from HAT axes
    @Volatile private var pending = 0       // released early, still reported
    private val pressTime = LongArray(16)

    @Volatile var axisX = 0f; private set
    @Volatile var axisY = 0f; private set

    /** Fast forward toggle on R2 (speed from our option). Starts off every launch, never saved. */
    @Volatile var fast = false; private set
    private var lastToggle = 0L
    private var triggerDown = false

    private fun toggleSpeed() {
        val now = SystemClock.uptimeMillis()
        // Some pads send R2 both as a key and as an analog axis; count one press once.
        if (now - lastToggle < 250) return
        lastToggle = now
        fast = !fast
    }

    /** Select (ISAT maps nothing to it): the dialogue backlog on the 2nd screen, or the panel on one screen. */
    var onSelect: (() -> Unit)? = null

    /** Returns true when the event was a controller event and has been consumed. */
    fun onKey(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BUTTON_SELECT) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) onSelect?.invoke()
            return true
        }
        if (event.keyCode == KeyEvent.KEYCODE_BUTTON_R2) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) toggleSpeed()
            return true // never forwarded: the game has no use for it
        }
        val bit = bitFor(event) ?: return false
        synchronized(this) {
            when (event.action) {
                KeyEvent.ACTION_DOWN -> {
                    if (event.repeatCount == 0) pressTime[bit] = SystemClock.uptimeMillis()
                    held = held or (1 shl bit)
                    pending = pending and (1 shl bit).inv()
                }
                KeyEvent.ACTION_UP -> {
                    held = held and (1 shl bit).inv()
                    if (SystemClock.uptimeMillis() - pressTime[bit] < MIN_HOLD_MS) {
                        pending = pending or (1 shl bit)
                    }
                }
            }
        }
        return true
    }

    /** Returns true when the event was a controller stick/hat event and has been consumed. */
    fun onMotion(event: MotionEvent): Boolean {
        if (event.source and InputDevice.SOURCE_JOYSTICK != InputDevice.SOURCE_JOYSTICK ||
            event.action != MotionEvent.ACTION_MOVE
        ) return false

        val hatX = event.getAxisValue(MotionEvent.AXIS_HAT_X)
        val hatY = event.getAxisValue(MotionEvent.AXIS_HAT_Y)
        var mask = 0
        if (hatY < -0.5f) mask = mask or (1 shl UP)
        if (hatY > 0.5f) mask = mask or (1 shl DOWN)
        if (hatX < -0.5f) mask = mask or (1 shl LEFT)
        if (hatX > 0.5f) mask = mask or (1 shl RIGHT)
        hatMask = mask

        axisX = deadzone(event.getAxisValue(MotionEvent.AXIS_X))
        axisY = deadzone(event.getAxisValue(MotionEvent.AXIS_Y))

        // R2 as an analog trigger: toggle on the press edge.
        val rt = maxOf(event.getAxisValue(MotionEvent.AXIS_RTRIGGER), event.getAxisValue(MotionEvent.AXIS_GAS))
        if (rt > 0.6f && !triggerDown) {
            triggerDown = true
            toggleSpeed()
        } else if (rt < 0.3f) {
            triggerDown = false
        }
        return true
    }

    /** "mask,axisX,axisY,speed" — parsed by asat-parts. */
    fun state(): String {
        val mask: Int
        synchronized(this) {
            val now = SystemClock.uptimeMillis()
            var p = pending
            for (bit in 0 until 16) {
                if (p and (1 shl bit) != 0 && now - pressTime[bit] >= MIN_HOLD_MS) {
                    p = p and (1 shl bit).inv()
                }
            }
            pending = p
            mask = held or hatMask or p
        }
        return "$mask,$axisX,$axisY,${if (fast) 2 else 1}"
    }

    fun reset() {
        synchronized(this) {
            held = 0; hatMask = 0; pending = 0
        }
        axisX = 0f; axisY = 0f
    }

    private fun deadzone(v: Float) = if (abs(v) < 0.25f) 0f else v

    private fun bitFor(event: KeyEvent): Int? {
        val fromPad = event.source and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD ||
            event.source and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK ||
            event.source and InputDevice.SOURCE_DPAD == InputDevice.SOURCE_DPAD
        return when (event.keyCode) {
            KeyEvent.KEYCODE_BUTTON_A -> 0
            KeyEvent.KEYCODE_BUTTON_B -> 1
            KeyEvent.KEYCODE_BUTTON_X -> 2
            KeyEvent.KEYCODE_BUTTON_Y -> 3
            KeyEvent.KEYCODE_BUTTON_L1 -> 4
            KeyEvent.KEYCODE_BUTTON_R1 -> 5
            KeyEvent.KEYCODE_BUTTON_L2 -> 6
            // ISAT maps button 9 to "escape", which MV counts as "menu" and "cancel" both: Start
            // opens the menu on the map and closes it again. (Until 0.1.9 it was sent as B, and
            // ISAT's map only opens the menu on "menu", so Start could only close it.)
            KeyEvent.KEYCODE_BUTTON_START -> 9
            KeyEvent.KEYCODE_BUTTON_THUMBL -> 10
            KeyEvent.KEYCODE_BUTTON_THUMBR -> 11
            KeyEvent.KEYCODE_DPAD_UP -> UP
            KeyEvent.KEYCODE_DPAD_DOWN -> DOWN
            KeyEvent.KEYCODE_DPAD_LEFT -> LEFT
            KeyEvent.KEYCODE_DPAD_RIGHT -> RIGHT
            // Some pads send these instead of A/B; only from a controller, never the system Back.
            KeyEvent.KEYCODE_DPAD_CENTER -> if (fromPad) 0 else null
            KeyEvent.KEYCODE_BACK -> if (fromPad) 1 else null
            else -> null
        }
    }

    companion object {
        const val UP = 12
        const val DOWN = 13
        const val LEFT = 14
        const val RIGHT = 15
        private const val MIN_HOLD_MS = 50L
    }
}
