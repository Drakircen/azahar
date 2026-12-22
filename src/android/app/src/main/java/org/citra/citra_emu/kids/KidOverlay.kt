// Copyright 2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.kids

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import kotlin.math.hypot
import org.citra.citra_emu.NativeLibrary
import org.citra.citra_emu.utils.EmulationMenuSettings

/**
 * The on-screen controls of the kid mode: a few big buttons, with everything else on the screen
 * reacting to touch as described in [KidTouchController].
 */
class KidOverlay(context: Context, attrs: AttributeSet?) :
    View(context, attrs),
    KidTouchController.Output {
    /** Called once the lock in the corner has been held for long enough. */
    var onUnlock: (() -> Unit)? = null

    /** Called when the button that switches between the screens is pressed. */
    var onFlipScreens: (() -> Unit)? = null

    private val controller = KidTouchController(this)
    private var profile = KidProfile()

    private data class Circle(val x: Float, val y: Float, val radius: Float) {
        fun contains(touchX: Float, touchY: Float) = hypot(touchX - x, touchY - y) <= radius * 1.2f
    }

    private var lock = Circle(0f, 0f, 0f)
    private var flip: Circle? = null

    private var lockPointer = NO_POINTER
    private var lockTime = 0L
    private var flipPointer = NO_POINTER
    private var hasLayout = false

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }
    private val path = Path()
    private val arc = RectF()

    private val ticker = Runnable {
        controller.tick(SystemClock.uptimeMillis())
        scheduleTick()
        invalidate()
    }
    private val screenUpdater = Runnable { onScreensChanged() }
    private val unlock = Runnable {
        lockPointer = NO_POINTER
        releaseAll()
        onUnlock?.invoke()
    }

    fun setProfile(newProfile: KidProfile) {
        releaseAll()
        profile = newProfile
        controller.movement = newProfile.movement
        controller.holdLock = newProfile.holdLock
        controller.mainButton = newProfile.buttons.firstOrNull()
        placeControls()
        onScreensChanged()
        invalidate()
    }

    /** Lets go of all buttons, so that nothing stays pressed while the game cannot be touched. */
    fun releaseAll() {
        removeCallbacks(ticker)
        removeCallbacks(unlock)
        lockPointer = NO_POINTER
        flipPointer = NO_POINTER
        controller.cancel()
        invalidate()
    }

    /** Has to be called whenever the emulator changes the arrangement of the screens. */
    fun onScreensChanged() {
        removeCallbacks(screenUpdater)
        if (!updateScreens()) {
            postDelayed(screenUpdater, SCREEN_UPDATE_DELAY)
        }
    }

    /** Looks up where the emulator has drawn the screens. Returns false if it cannot tell now. */
    private fun updateScreens(): Boolean {
        val layout = NativeLibrary.getScreenLayout() ?: return false
        fun area(offset: Int) = if (layout[offset] == 0) {
            null
        } else {
            KidTouchController.Area(
                layout[offset + 1].toFloat(),
                layout[offset + 2].toFloat(),
                layout[offset + 3].toFloat(),
                layout[offset + 4].toFloat()
            )
        }
        controller.topScreen = area(0)
        controller.bottomScreen = area(5)
        hasLayout = true
        return true
    }

    private fun placeControls() {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w == 0f || h == 0f) {
            return
        }
        controller.stickRadius = h * 0.12f
        if (!hasLayout) {
            // Good enough until the emulator can tell
            controller.topScreen = KidTouchController.Area(0f, 0f, w, h)
        }

        val spots = listOf(
            Triple(w - h * 0.18f, h * 0.80f, h * 0.13f),
            Triple(w - h * 0.44f, h * 0.87f, h * 0.10f),
            Triple(w - h * 0.14f, h * 0.56f, h * 0.085f),
            Triple(w - h * 0.36f, h * 0.65f, h * 0.075f)
        )
        val small = h * 0.05f
        val margin = h * 0.07f
        val buttons = profile.buttons.filter { it != KidButton.START }.zip(spots)
            .map { (button, spot) ->
                KidTouchController.Button(button, spot.first, spot.second, spot.third)
            }.toMutableList()
        lock = Circle(margin, margin, small)
        var nextX = margin + small * 3f
        if (profile.showStart) {
            buttons.add(KidTouchController.Button(KidButton.START, nextX, margin, small))
            nextX += small * 3f
        }
        flip = if (profile.layout == KidLayout.TOP_ONLY) Circle(nextX, margin, small) else null
        controller.buttons = buttons
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        if (changed) {
            hasLayout = false
            placeControls()
            // Keep drags near the edges from triggering the back gesture
            systemGestureExclusionRects = listOf(Rect(0, 0, width, height))
        }
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(screenUpdater)
        releaseAll()
        super.onDetachedFromWindow()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        // Deliver touches as they arrive instead of batching them to the next frame
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            requestUnbufferedDispatch(event)
            updateScreens()
        }

        val time = event.eventTime
        val index = event.actionIndex
        val id = event.getPointerId(index)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN ->
                onPointerDown(id, event.getX(index), event.getY(index), time)

            MotionEvent.ACTION_MOVE -> for (i in 0 until event.pointerCount) {
                onPointerMove(event.getPointerId(i), event.getX(i), event.getY(i), time)
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP ->
                onPointerUp(id, event.getX(index), event.getY(index), time)

            MotionEvent.ACTION_CANCEL -> releaseAll()
        }
        scheduleTick()
        return true
    }

    private fun onPointerDown(id: Int, x: Float, y: Float, time: Long) {
        if (lock.contains(x, y)) {
            if (lockPointer == NO_POINTER) {
                lockPointer = id
                lockTime = SystemClock.uptimeMillis()
                postDelayed(unlock, UNLOCK_TIME)
                invalidate()
            }
            return
        }
        if (flip?.contains(x, y) == true) {
            flipPointer = id
            invalidate()
            return
        }
        controller.down(id, x, y, time)
        invalidate()
    }

    private fun onPointerMove(id: Int, x: Float, y: Float, time: Long) {
        when (id) {
            lockPointer -> if (!lock.contains(x, y)) stopUnlocking()

            flipPointer -> {}

            else -> {
                val center = controller.stickCenter
                val stickX = controller.stickX
                val stickY = controller.stickY
                controller.move(id, x, y, time)
                if (center != controller.stickCenter || stickX != controller.stickX ||
                    stickY != controller.stickY
                ) {
                    invalidate()
                }
            }
        }
    }

    private fun onPointerUp(id: Int, x: Float, y: Float, time: Long) {
        when (id) {
            lockPointer -> stopUnlocking()

            flipPointer -> {
                flipPointer = NO_POINTER
                if (flip?.contains(x, y) == true) {
                    onFlipScreens?.invoke()
                }
            }

            else -> controller.up(id, time)
        }
        invalidate()
    }

    private fun stopUnlocking() {
        lockPointer = NO_POINTER
        removeCallbacks(unlock)
        invalidate()
    }

    private fun scheduleTick() {
        removeCallbacks(ticker)
        controller.nextTick?.let {
            postDelayed(ticker, maxOf(0L, it - SystemClock.uptimeMillis()))
        }
    }

    // The native side has no input devices unless a game is running

    override fun onStick(x: Float, y: Float) {
        if (!NativeLibrary.isRunning()) return
        NativeLibrary.onGamePadMoveEvent(
            NativeLibrary.TOUCHSCREEN_DEVICE,
            NativeLibrary.ButtonType.STICK_LEFT,
            x,
            y
        )
    }

    override fun onButton(button: KidButton, pressed: Boolean) {
        if (!NativeLibrary.isRunning()) return
        NativeLibrary.onGamePadEvent(
            NativeLibrary.TOUCHSCREEN_DEVICE,
            button.code,
            if (pressed) {
                NativeLibrary.ButtonState.PRESSED
            } else {
                NativeLibrary.ButtonState.RELEASED
            }
        )
        if (pressed && EmulationMenuSettings.hapticFeedback) {
            performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        }
    }

    override fun onScreenDown(x: Float, y: Float) {
        if (NativeLibrary.isRunning()) NativeLibrary.onTouchEvent(x, y, true)
    }

    override fun onScreenMove(x: Float, y: Float) {
        if (NativeLibrary.isRunning()) NativeLibrary.onTouchMoved(x, y)
    }

    override fun onScreenUp() {
        if (NativeLibrary.isRunning()) NativeLibrary.onTouchEvent(0f, 0f, false)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        stroke.strokeWidth = height * 0.006f
        controller.buttons.forEach { drawButton(canvas, it) }
        drawStick(canvas)
        flip?.let { drawFlip(canvas, it) }
        drawLock(canvas)
    }

    private fun drawButton(canvas: Canvas, spot: KidTouchController.Button) {
        val isPressed = controller.isPressed(spot.button)
        val radius = if (isPressed) spot.radius * 0.93f else spot.radius
        fill.color = color(spot.button)
        fill.alpha = if (isPressed) 230 else 130
        canvas.drawCircle(spot.centerX, spot.centerY, radius, fill)
        stroke.color = Color.WHITE
        stroke.alpha = if (isPressed) 255 else 170
        canvas.drawCircle(spot.centerX, spot.centerY, radius, stroke)

        val label = if (spot.button == KidButton.START) "START" else spot.button.name
        text.alpha = 230
        text.textSize = radius * if (label.length > 1) 0.5f else 1.1f
        canvas.drawText(
            label,
            spot.centerX,
            spot.centerY - (text.ascent() + text.descent()) / 2,
            text
        )
    }

    private fun color(button: KidButton): Int = when (button) {
        KidButton.A -> Color.rgb(226, 58, 58)
        KidButton.B -> Color.rgb(240, 180, 30)
        KidButton.X -> Color.rgb(50, 120, 230)
        KidButton.Y -> Color.rgb(50, 170, 80)
        else -> Color.rgb(110, 110, 125)
    }

    private fun drawStick(canvas: Canvas) {
        val (x, y) = controller.stickCenter ?: return
        val radius = controller.stickRadius
        stroke.color = Color.WHITE
        stroke.alpha = 110
        canvas.drawCircle(x, y, radius, stroke)
        fill.color = Color.WHITE
        fill.alpha = 110
        canvas.drawCircle(
            x + controller.stickX * radius,
            y + controller.stickY * radius,
            radius * 0.45f,
            fill
        )
    }

    /** Two stacked screens, of which the bottom one is highlighted. */
    private fun drawFlip(canvas: Canvas, circle: Circle) {
        fill.color = Color.rgb(110, 110, 125)
        fill.alpha = if (flipPointer == NO_POINTER) 130 else 230
        canvas.drawCircle(circle.x, circle.y, circle.radius, fill)
        stroke.color = Color.WHITE
        stroke.alpha = 200
        val w = circle.radius * 0.45f
        val h = circle.radius * 0.5f
        val gap = circle.radius * 0.07f
        canvas.drawRect(circle.x - w, circle.y - gap - h, circle.x + w, circle.y - gap, stroke)
        fill.color = Color.WHITE
        fill.alpha = 200
        canvas.drawRect(circle.x - w, circle.y + gap, circle.x + w, circle.y + gap + h, fill)
    }

    private fun drawLock(canvas: Canvas) {
        val isHeld = lockPointer != NO_POINTER
        val alpha = if (isHeld) 220 else 70
        val r = lock.radius
        fill.color = Color.WHITE
        fill.alpha = alpha
        stroke.color = Color.WHITE
        stroke.alpha = alpha
        canvas.drawRect(
            lock.x - r * 0.4f,
            lock.y - r * 0.05f,
            lock.x + r * 0.4f,
            lock.y + r * 0.5f,
            fill
        )
        path.reset()
        path.addArc(
            lock.x - r * 0.26f,
            lock.y - r * 0.5f,
            lock.x + r * 0.26f,
            lock.y + r * 0.2f,
            180f,
            180f
        )
        canvas.drawPath(path, stroke)
        if (isHeld) {
            val progress = (SystemClock.uptimeMillis() - lockTime).toFloat() / UNLOCK_TIME
            arc.set(lock.x - r, lock.y - r, lock.x + r, lock.y + r)
            canvas.drawArc(arc, -90f, 360f * progress.coerceIn(0f, 1f), false, stroke)
            postInvalidateOnAnimation()
        }
    }

    private companion object {
        const val NO_POINTER = -1
        const val UNLOCK_TIME = 3000L
        const val SCREEN_UPDATE_DELAY = 50L
    }
}
