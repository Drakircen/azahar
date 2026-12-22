// Copyright 2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.kids

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class KidTouchControllerTest {
    private val log = ArrayList<String>()
    private val held = HashSet<KidButton>()
    private var stick = Pair(0f, 0f)

    private val output = object : KidTouchController.Output {
        override fun onStick(x: Float, y: Float) {
            stick = Pair(x, y)
        }

        override fun onButton(button: KidButton, pressed: Boolean) {
            // The game must never see the same state twice in a row
            assertTrue(if (pressed) held.add(button) else held.remove(button))
            log.add((if (pressed) "+" else "-") + button)
        }

        override fun onScreenDown(x: Float, y: Float) {
            log.add("down $x $y")
        }

        override fun onScreenMove(x: Float, y: Float) {
            log.add("move $x $y")
        }

        override fun onScreenUp() {
            log.add("up")
        }
    }

    private val controller = KidTouchController(output)

    @Before
    fun setUp() {
        controller.topScreen = KidTouchController.Area(0f, 0f, 1000f, 600f)
        controller.bottomScreen = KidTouchController.Area(1000f, 0f, 1400f, 300f)
        controller.stickRadius = 100f
        controller.mainButton = KidButton.A
        controller.buttons = listOf(
            KidTouchController.Button(KidButton.A, 1200f, 500f, 80f),
            KidTouchController.Button(KidButton.B, 1000f, 500f, 80f)
        )
    }

    private fun assertNothingHeld() {
        assertTrue(held.isEmpty())
        assertEquals(Pair(0f, 0f), stick)
        KidButton.entries.forEach { assertFalse(controller.isPressed(it)) }
    }

    @Test
    fun `dragging moves the stick and lifting stops`() {
        controller.down(0, 300f, 300f, 0)
        assertEquals(Pair(300f, 300f), controller.stickCenter)
        controller.move(0, 350f, 300f, 50)
        assertEquals(Pair(0.5f, 0f), stick)
        controller.up(0, 1000)
        controller.tick(5000)
        assertNothingHeld()
        assertNull(controller.stickCenter)
        assertTrue(log.isEmpty())
    }

    @Test
    fun `the joystick follows long drags so that turning around is quick`() {
        controller.down(0, 300f, 300f, 0)
        controller.move(0, 600f, 300f, 50)
        assertEquals(1f, stick.first, 0.001f)
        assertEquals(500f, controller.stickCenter!!.first, 0.001f)
        controller.move(0, 420f, 300f, 100)
        assertEquals(-0.8f, stick.first, 0.001f)
    }

    @Test
    fun `a quick tap presses the main button briefly`() {
        controller.down(0, 300f, 300f, 0)
        controller.move(0, 303f, 301f, 50)
        controller.up(0, 100)
        assertEquals(listOf("+A"), log)
        controller.tick(controller.nextTick!!)
        assertEquals(listOf("+A", "-A"), log)
        assertNull(controller.nextTick)
        assertNothingHeld()
    }

    @Test
    fun `resting a finger does not press anything`() {
        controller.down(0, 300f, 300f, 0)
        controller.up(0, 600)
        assertTrue(log.isEmpty())
    }

    @Test
    fun `walking goes towards the finger once it is not a tap anymore`() {
        controller.movement = KidMovement.WALK
        controller.down(0, 900f, 330f, 0)
        assertEquals(Pair(0f, 0f), stick)
        controller.tick(KidTouchController.TAP_TIME)
        assertEquals(1f, stick.first, 0.001f)
        assertEquals(0f, stick.second, 0.001f)
        controller.move(0, 500f, 30f, 400)
        assertEquals(-1f, stick.second, 0.001f)
        // On top of the character
        controller.move(0, 505f, 335f, 500)
        assertEquals(Pair(0f, 0f), stick)
        controller.up(0, 600)
        controller.tick(5000)
        assertNothingHeld()
        assertTrue(log.isEmpty())
    }

    @Test
    fun `tapping while in walk mode does not walk`() {
        controller.movement = KidMovement.WALK
        controller.down(0, 900f, 330f, 0)
        controller.up(0, 100)
        assertEquals(Pair(0f, 0f), stick)
        controller.tick(5000)
        assertEquals(listOf("+A", "-A"), log)
        assertNothingHeld()
    }

    @Test
    fun `a second finger holds the main button while running`() {
        controller.down(0, 300f, 300f, 0)
        controller.move(0, 400f, 300f, 20)
        controller.down(1, 700f, 300f, 50)
        controller.tick(900)
        assertTrue(controller.isPressed(KidButton.A))
        assertEquals(1f, stick.first, 0.001f)
        controller.up(1, 1000)
        assertEquals(listOf("+A", "-A"), log)
        assertEquals(1f, stick.first, 0.001f)
    }

    @Test
    fun `buttons can be held together and slid between`() {
        controller.down(0, 1200f, 500f, 0)
        controller.down(1, 1000f, 500f, 10)
        assertEquals(setOf(KidButton.A, KidButton.B), held)
        controller.up(1, 100)
        controller.move(0, 1000f, 500f, 200)
        assertEquals(setOf(KidButton.B), held)
        controller.up(0, 300)
        assertNothingHeld()
    }

    @Test
    fun `two fingers on a button release it only once both are gone`() {
        controller.down(0, 1200f, 500f, 0)
        controller.down(1, 1210f, 510f, 10)
        controller.up(0, 100)
        assertTrue(controller.isPressed(KidButton.A))
        controller.up(1, 200)
        assertEquals(listOf("+A", "-A"), log)
    }

    @Test
    fun `the bottom screen acts as a touch screen for one finger`() {
        controller.down(0, 1100f, 100f, 0)
        controller.down(1, 1200f, 100f, 10)
        controller.move(1, 1210f, 100f, 20)
        controller.move(0, 1110f, 110f, 30)
        controller.up(1, 40)
        controller.up(0, 50)
        assertEquals(listOf("down 1100.0 100.0", "move 1110.0 110.0", "up"), log)
    }

    @Test
    fun `without movement the picture is one big button`() {
        controller.movement = KidMovement.NONE
        controller.down(0, 300f, 300f, 0)
        assertTrue(controller.isPressed(KidButton.A))
        controller.move(0, 500f, 300f, 50)
        assertEquals(Pair(0f, 0f), stick)
        controller.up(0, 1000)
        assertNothingHeld()
    }

    @Test
    fun `cancelling releases everything`() {
        controller.down(0, 300f, 300f, 0)
        controller.move(0, 400f, 300f, 20)
        controller.down(1, 1000f, 500f, 30)
        controller.down(2, 1100f, 100f, 40)
        controller.down(3, 600f, 300f, 50)
        controller.cancel()
        assertNothingHeld()
        assertEquals("up", log.last())
        assertNull(controller.nextTick)

        // The fingers are still on the glass
        controller.move(0, 500f, 300f, 60)
        controller.up(0, 70)
        controller.up(1, 80)
        controller.tick(5000)
        assertNothingHeld()
    }

    @Test
    fun `cancelling during a tap releases the button once`() {
        controller.down(0, 300f, 300f, 0)
        controller.up(0, 50)
        controller.cancel()
        controller.tick(5000)
        assertEquals(listOf("+A", "-A"), log)
    }

    @Test
    fun `holding the main button long enough keeps it held`() {
        controller.holdLock = true
        controller.down(0, 1200f, 500f, 0)
        controller.tick(KidTouchController.LOCK_TIME)
        assertTrue(controller.isLocked)
        controller.up(0, 2000)
        controller.tick(9000)
        assertEquals(listOf("+A"), log)

        // The next press lets go of it, but still counts as a press
        controller.down(0, 1200f, 500f, 10000)
        assertEquals(listOf("+A", "-A"), log)
        controller.tick(10100)
        assertEquals(listOf("+A", "-A", "+A"), log)
        controller.up(0, 10200)
        assertFalse(controller.isLocked)
        assertNothingHeld()
    }

    @Test
    fun `a tap too short to be noticed still unlocks cleanly`() {
        controller.holdLock = true
        controller.down(0, 1200f, 500f, 0)
        controller.tick(KidTouchController.LOCK_TIME)
        controller.up(0, 2000)

        controller.down(0, 1200f, 500f, 10000)
        controller.up(0, 10010)
        controller.tick(15000)
        assertEquals(listOf("+A", "-A", "+A", "-A"), log)
        assertNothingHeld()
        assertFalse(controller.isLocked)
    }

    @Test
    fun `tapping the picture also unlocks`() {
        controller.holdLock = true
        controller.down(0, 1200f, 500f, 0)
        controller.tick(KidTouchController.LOCK_TIME)
        controller.up(0, 2000)
        controller.down(1, 300f, 300f, 3000)
        controller.up(1, 3050)
        controller.tick(9000)
        assertEquals(listOf("+A", "-A", "+A", "-A"), log)
        assertNothingHeld()
    }

    @Test
    fun `short presses do not lock`() {
        controller.holdLock = true
        controller.down(0, 1200f, 500f, 0)
        controller.up(0, 1000)
        controller.down(0, 1200f, 500f, 1200)
        controller.up(0, 1700)
        controller.tick(9000)
        assertFalse(controller.isLocked)
        assertNothingHeld()
    }
}
