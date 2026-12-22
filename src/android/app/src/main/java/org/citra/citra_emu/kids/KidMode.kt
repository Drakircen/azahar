// Copyright 2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.kids

import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.citra.citra_emu.CitraApplication
import org.citra.citra_emu.display.ScreenLayout
import org.citra.citra_emu.features.settings.model.CitraSettings
import org.citra.citra_emu.features.settings.model.IntSetting
import org.citra.citra_emu.features.settings.utils.SettingsFile
import org.citra.citra_emu.model.Game
import org.citra.citra_emu.utils.Log

/**
 * Settings of the kid mode, which replaces the on-screen controller with a few big buttons and
 * hides the emulator from the player.
 */
object KidMode {
    private const val KEY_ENABLED = "KidMode_Enabled"
    private const val KEY_FAST_CORES = "KidMode_PreferFastCores"
    private const val KEY_PROFILE = "KidMode_Profile_"
    private const val KEY_SAVED_LAYOUT = "KidMode_SavedLayout_"
    private const val NO_LAYOUT = -1

    private val json = Json { ignoreUnknownKeys = true }

    private val preferences: SharedPreferences
        get() = PreferenceManager.getDefaultSharedPreferences(CitraApplication.appContext)

    var isEnabled: Boolean
        get() = preferences.getBoolean(KEY_ENABLED, true)
        set(value) = preferences.edit { putBoolean(KEY_ENABLED, value) }

    var preferFastCores: Boolean
        get() = preferences.getBoolean(KEY_FAST_CORES, false)
        set(value) = preferences.edit { putBoolean(KEY_FAST_CORES, value) }

    private fun gameKey(game: Game): String =
        if (game.titleId != 0L) String.format("%016X", game.titleId) else game.title

    private fun profileKey(game: Game): String = KEY_PROFILE + gameKey(game)

    fun getProfile(game: Game): KidProfile {
        val stored = preferences.getString(profileKey(game), null)
            ?: return KidPresets.forTitle(game.title)
        return try {
            json.decodeFromString<KidProfile>(stored)
        } catch (e: IllegalArgumentException) {
            Log.error("[KidMode] Ignoring a broken profile: ${e.message}")
            KidPresets.forTitle(game.title)
        }
    }

    fun setProfile(game: Game, profile: KidProfile) =
        preferences.edit { putString(profileKey(game), json.encodeToString(profile)) }

    fun resetProfile(game: Game) = preferences.edit { remove(profileKey(game)) }

    /** Whether the bottom screen takes the place of the top screen in this layout. */
    fun isSwapped(layout: KidLayout): Boolean = layout == KidLayout.BOTTOM_LARGE

    /** Brings the screen layout of the game in line with whether the kid mode is enabled. */
    fun updateLayout(game: Game) {
        if (isEnabled) {
            applyLayout(game, getProfile(game).layout)
        } else {
            restoreLayout(game)
        }
    }

    /**
     * Makes the emulator use the screen layout of the profile, for this game only. The settings of
     * the game have to be loaded already.
     */
    fun applyLayout(game: Game, layout: KidLayout) {
        val settings = CitraSettings.activeSettings
        if (!settings.isPerApp()) {
            return // Homebrew has no settings of its own, so it keeps the global layout
        }

        val savedLayoutKey = KEY_SAVED_LAYOUT + gameKey(game)
        if (!preferences.contains(savedLayoutKey)) {
            val savedLayout = if (settings.hasOverride(IntSetting.SCREEN_LAYOUT)) {
                settings.get(IntSetting.SCREEN_LAYOUT)
            } else {
                NO_LAYOUT
            }
            preferences.edit { putInt(savedLayoutKey, savedLayout) }
        }

        val screenLayout = if (layout == KidLayout.TOP_ONLY) {
            ScreenLayout.SINGLE_SCREEN
        } else {
            ScreenLayout.LARGE_SCREEN
        }
        if (!settings.hasOverride(IntSetting.SCREEN_LAYOUT) ||
            settings.get(IntSetting.SCREEN_LAYOUT) != screenLayout.int
        ) {
            settings.setOverride(IntSetting.SCREEN_LAYOUT, screenLayout.int)
            SettingsFile.saveCustomFile(settings)
        }
    }

    /** Undoes [applyLayout]. */
    private fun restoreLayout(game: Game) {
        val settings = CitraSettings.activeSettings
        val savedLayoutKey = KEY_SAVED_LAYOUT + gameKey(game)
        if (!settings.isPerApp() || !preferences.contains(savedLayoutKey)) {
            return
        }
        val savedLayout = preferences.getInt(savedLayoutKey, NO_LAYOUT)
        settings.setOverride(
            IntSetting.SCREEN_LAYOUT,
            if (savedLayout == NO_LAYOUT) null else savedLayout
        )
        SettingsFile.saveCustomFile(settings)
        preferences.edit { remove(savedLayoutKey) }
    }
}
