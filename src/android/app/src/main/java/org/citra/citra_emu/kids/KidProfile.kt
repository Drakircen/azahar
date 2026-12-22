// Copyright 2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.kids

import kotlinx.serialization.Serializable

/** How touching the picture of the game moves the character. */
enum class KidMovement {
    /** A joystick appears under the finger. */
    DRAG,

    /** The character walks towards the finger. */
    WALK,

    /** Touching the picture does not move anything. */
    NONE
}

enum class KidLayout {
    /** Only the top screen, filling the tablet. A button flips to the bottom screen. */
    TOP_ONLY,

    /** Large top screen with the bottom screen beside it. */
    TOP_LARGE,

    /** Large bottom screen with the top screen beside it. */
    BOTTOM_LARGE
}

/** The [code]s match NativeLibrary.ButtonType. */
enum class KidButton(val code: Int) {
    A(700),
    B(701),
    X(702),
    Y(703),
    L(773),
    R(774),
    START(704)
}

/**
 * How a game is controlled by a kid.
 *
 * @param buttons   The big buttons. The first one is also pressed by tapping the picture.
 * @param holdLock  Holding the main button for a while keeps it held, e.g. to accelerate.
 * @param showStart Whether to show a small START button.
 */
@Serializable
data class KidProfile(
    val movement: KidMovement = KidMovement.DRAG,
    val buttons: List<KidButton> = listOf(KidButton.A, KidButton.B),
    val layout: KidLayout = KidLayout.TOP_LARGE,
    val holdLock: Boolean = false,
    val showStart: Boolean = true
) {
    /** Swaps the places of the buttons if the new main button was already one of the others. */
    fun withMainButton(button: KidButton): KidProfile {
        val old = buttons.firstOrNull()
        val others = buttons.drop(1).mapNotNull { if (it == button) old else it }
        return copy(buttons = listOf(button) + others)
    }

    companion object {
        const val MAX_OTHER_BUTTONS = 3
    }
}
