// Copyright 2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.kids

import kotlin.math.hypot

/**
 * Turns touches into game input. Has no dependency on Android so that it can be unit tested.
 *
 * - The first finger on the picture moves the character.
 * - A quick tap, or any further finger on the picture, presses the main button.
 * - Touches on the bottom screen are passed on to the touch screen of the 3DS.
 *
 * Times are in milliseconds and positions in pixels, with Y pointing down.
 */
class KidTouchController(private val output: Output) {
    interface Output {
        /** Both axes go from -1 to 1. */
        fun onStick(x: Float, y: Float)
        fun onButton(button: KidButton, pressed: Boolean)
        fun onScreenDown(x: Float, y: Float)
        fun onScreenMove(x: Float, y: Float)
        fun onScreenUp()
    }

    data class Area(val left: Float, val top: Float, val right: Float, val bottom: Float) {
        val centerX get() = (left + right) / 2
        val centerY get() = (top + bottom) / 2
        val height get() = bottom - top

        fun contains(x: Float, y: Float) = x >= left && x < right && y >= top && y < bottom
    }

    data class Button(
        val button: KidButton,
        val centerX: Float,
        val centerY: Float,
        val radius: Float
    )

    private enum class Role { MOVE, BUTTON, SCREEN, NONE }

    private class Pointer(
        var role: Role,
        val startX: Float,
        val startY: Float,
        val startTime: Long
    ) {
        var button: KidButton? = null
        var isPressing = false
        var moved = false
    }

    private class Task(val time: Long, val action: () -> Unit)

    var movement = KidMovement.DRAG
    var holdLock = false
    var mainButton: KidButton? = null
    var buttons: List<Button> = emptyList()

    /** Where the 3DS screens are, or null if not visible. */
    var topScreen: Area? = null
    var bottomScreen: Area? = null

    /** Finger travel for full speed when dragging. */
    var stickRadius = 100f

    var stickX = 0f
        private set
    var stickY = 0f
        private set

    /** Center of the joystick while dragging, otherwise null. */
    var stickCenter: Pair<Float, Float>? = null
        private set

    /** Whether the main button stays held without a finger on it. */
    var isLocked = false
        private set

    private val pointers = HashMap<Int, Pointer>()
    private val holders = HashMap<KidButton, Int>()
    private val tasks = ArrayList<Task>()

    fun isPressed(button: KidButton): Boolean = (holders[button] ?: 0) > 0

    /** When [tick] has to be called next, or null if nothing is pending. */
    val nextTick: Long? get() = tasks.minOfOrNull { it.time }

    /** Runs everything that is due. */
    fun tick(time: Long) {
        while (true) {
            val task = tasks.filter { it.time <= time }.minByOrNull { it.time } ?: return
            tasks.remove(task)
            task.action()
        }
    }

    fun down(id: Int, x: Float, y: Float, time: Long) {
        tick(time)
        up(id, time, isTap = false) // Should never be needed, but a stuck button is worse

        val pointer = Pointer(Role.NONE, x, y, time)
        pointers[id] = pointer

        val button = buttonAt(x, y)
        val hasRole = { role: Role -> pointers.values.any { it.role == role } }
        when {
            button != null -> pressWith(pointer, button, time)

            bottomScreen?.contains(x, y) == true -> {
                // The 3DS only supports a single touch
                if (!hasRole(Role.SCREEN)) {
                    pointer.role = Role.SCREEN
                    output.onScreenDown(x, y)
                }
            }

            movement != KidMovement.NONE && !hasRole(Role.MOVE) -> {
                pointer.role = Role.MOVE
                if (movement == KidMovement.DRAG) {
                    stickCenter = Pair(x, y)
                } else {
                    // Do not walk yet, this may still turn out to be a tap
                    schedule(time + TAP_TIME) {
                        if (pointers[id] === pointer && !pointer.moved) {
                            pointer.moved = true
                            walkTowards(x, y)
                        }
                    }
                }
            }

            else -> mainButton?.let { pressWith(pointer, it, time) }
        }
    }

    fun move(id: Int, x: Float, y: Float, time: Long) {
        tick(time)
        val pointer = pointers[id] ?: return
        when (pointer.role) {
            Role.MOVE -> {
                if (!pointer.moved) {
                    val distance = hypot(x - pointer.startX, y - pointer.startY)
                    if (distance < stickRadius * TAP_SLOP) {
                        return
                    }
                    pointer.moved = true
                }
                if (movement == KidMovement.WALK) walkTowards(x, y) else dragTo(x, y)
            }

            Role.BUTTON -> {
                // Let the finger slide from one button to another
                val button = buttonAt(x, y)
                if (button != null && button != pointer.button) {
                    releaseWith(pointer)
                    pressWith(pointer, button, time)
                }
            }

            Role.SCREEN -> output.onScreenMove(x, y)

            Role.NONE -> {}
        }
    }

    fun up(id: Int, time: Long) {
        tick(time)
        up(id, time, isTap = true)
    }

    private fun up(id: Int, time: Long, isTap: Boolean) {
        val pointer = pointers.remove(id) ?: return
        when (pointer.role) {
            Role.MOVE -> {
                stickCenter = null
                setStick(0f, 0f)
                if (isTap && !pointer.moved && time - pointer.startTime <= TAP_TIME) {
                    mainButton?.let { tapButton(it, time) }
                }
            }

            Role.BUTTON -> releaseWith(pointer)

            Role.SCREEN -> output.onScreenUp()

            Role.NONE -> {}
        }
    }

    /** Releases everything, e.g. because the game is paused or Android took over the touch. */
    fun cancel() {
        tasks.clear()
        val hadTouch = pointers.values.any { it.role == Role.SCREEN }
        pointers.clear()
        isLocked = false
        holders.filterValues { it > 0 }.keys.toList().forEach {
            holders.remove(it)
            output.onButton(it, false)
        }
        if (hadTouch) {
            output.onScreenUp()
        }
        stickCenter = null
        setStick(0f, 0f)
    }

    private fun schedule(time: Long, action: () -> Unit) {
        tasks.add(Task(time, action))
    }

    private fun buttonAt(x: Float, y: Float): KidButton? {
        // Be generous with small fingers, unless that would take space from the touch screen
        val slop = if (bottomScreen?.contains(x, y) == true) 1f else BUTTON_SLOP
        return buttons
            .map { it to hypot(x - it.centerX, y - it.centerY) / it.radius }
            .filter { (_, distance) -> distance <= slop }
            .minByOrNull { (_, distance) -> distance }?.first?.button
    }

    private fun pressWith(pointer: Pointer, button: KidButton, time: Long) {
        pointer.role = Role.BUTTON
        pointer.button = button
        val canLock = holdLock && button == mainButton

        if (canLock && isLocked) {
            // The game only notices a new press if the button is released for a moment
            isLocked = false
            release(button)
            schedule(time + REPRESS_TIME) {
                if (isHolding(pointer, button)) {
                    pointer.isPressing = true
                    press(button)
                } else {
                    pulse(button, time + REPRESS_TIME)
                }
            }
        } else {
            pointer.isPressing = true
            press(button)
        }

        if (canLock) {
            schedule(time + LOCK_TIME) {
                if (isHolding(pointer, button) && !isLocked) {
                    isLocked = true
                    press(button)
                }
            }
        }
    }

    private fun releaseWith(pointer: Pointer) {
        if (pointer.isPressing) {
            pointer.isPressing = false
            pointer.button?.let { release(it) }
        }
    }

    private fun isHolding(pointer: Pointer, button: KidButton) =
        pointer.button == button && pointers.containsValue(pointer)

    private fun tapButton(button: KidButton, time: Long) {
        if (isLocked && button == mainButton) {
            isLocked = false
            release(button)
            schedule(time + REPRESS_TIME) { pulse(button, time + REPRESS_TIME) }
        } else {
            pulse(button, time)
        }
    }

    private fun pulse(button: KidButton, time: Long) {
        press(button)
        schedule(time + PULSE_TIME) { release(button) }
    }

    private fun press(button: KidButton) {
        val count = (holders[button] ?: 0) + 1
        holders[button] = count
        if (count == 1) {
            output.onButton(button, true)
        }
    }

    private fun release(button: KidButton) {
        val count = holders[button] ?: return
        if (count > 1) {
            holders[button] = count - 1
        } else {
            holders.remove(button)
            output.onButton(button, false)
        }
    }

    private fun dragTo(x: Float, y: Float) {
        var (centerX, centerY) = stickCenter ?: return
        val distance = hypot(x - centerX, y - centerY)
        if (distance > stickRadius) {
            // Pull the joystick along, so that turning around never takes a long swipe
            val excess = (distance - stickRadius) / distance
            centerX += (x - centerX) * excess
            centerY += (y - centerY) * excess
            stickCenter = Pair(centerX, centerY)
        }
        setStickFrom((x - centerX) / stickRadius, (y - centerY) / stickRadius, DRAG_DEADZONE)
    }

    private fun walkTowards(x: Float, y: Float) {
        val screen = topScreen ?: return
        // Characters usually stand slightly below the center of the screen
        val scale = screen.height * WALK_FULL_SPEED
        setStickFrom(
            (x - screen.centerX) / scale,
            (y - (screen.top + screen.height * WALK_ANCHOR)) / scale,
            WALK_DEADZONE
        )
    }

    private fun setStickFrom(x: Float, y: Float, deadzone: Float) {
        val length = hypot(x, y)
        when {
            length < deadzone -> setStick(0f, 0f)
            length > 1f -> setStick(x / length, y / length)
            else -> setStick(x, y)
        }
    }

    private fun setStick(x: Float, y: Float) {
        if (x != stickX || y != stickY) {
            stickX = x
            stickY = y
            output.onStick(x, y)
        }
    }

    companion object {
        const val TAP_TIME = 220L
        const val PULSE_TIME = 90L
        const val REPRESS_TIME = 60L
        const val LOCK_TIME = 1500L

        private const val TAP_SLOP = 0.2f
        private const val BUTTON_SLOP = 1.25f
        private const val DRAG_DEADZONE = 0.2f
        private const val WALK_DEADZONE = 0.25f
        private const val WALK_FULL_SPEED = 0.25f
        private const val WALK_ANCHOR = 0.55f
    }
}
