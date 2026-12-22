// Copyright 2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.kids

import org.citra.citra_emu.NativeLibrary
import org.citra.citra_emu.activities.EmulationActivity
import org.citra.citra_emu.model.Game

/** Keeps the overlay and the emulator in line with the profile of the running game. */
class KidControls(
    private val activity: EmulationActivity,
    private val overlay: KidOverlay,
    private val game: Game
) {
    var profile: KidProfile = KidMode.getProfile(game)
        private set

    private var isFlipped = false

    init {
        overlay.onFlipScreens = {
            isFlipped = !isFlipped
            swapScreens()
        }
    }

    /** To be called once the game is running. */
    fun start() {
        overlay.setProfile(profile)
        swapScreens()
    }

    fun release() = overlay.releaseAll()

    fun setOnUnlock(onUnlock: () -> Unit) {
        overlay.onUnlock = onUnlock
    }

    /** Runs the action on the UI thread later, unless the game screen is gone by then. */
    fun post(action: () -> Unit) {
        overlay.post(action)
    }

    fun updateProfile(newProfile: KidProfile) {
        profile = newProfile
        KidMode.setProfile(game, newProfile)
        applyProfile()
    }

    /** Goes back to the preset of the game. */
    fun resetProfile() {
        KidMode.resetProfile(game)
        profile = KidMode.getProfile(game)
        applyProfile()
    }

    private fun applyProfile() {
        KidMode.applyLayout(game, profile.layout)
        isFlipped = false
        NativeLibrary.reloadSettings()
        overlay.setProfile(profile)
        swapScreens()
    }

    private fun swapScreens() {
        overlay.releaseAll()
        // Also makes the emulator pick up a new layout
        activity.setScreensSwapped(KidMode.isSwapped(profile.layout) != isFlipped)
        overlay.onScreensChanged()
    }
}
