// Copyright 2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.kids

import android.content.Context
import android.text.InputType
import android.view.LayoutInflater
import android.view.inputmethod.EditorInfo
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlin.random.Random
import org.citra.citra_emu.NativeLibrary
import org.citra.citra_emu.R
import org.citra.citra_emu.databinding.DialogSoftwareKeyboardBinding
import org.citra.citra_emu.features.settings.model.AbstractSetting
import org.citra.citra_emu.features.settings.model.BooleanSetting
import org.citra.citra_emu.features.settings.model.CitraSettings
import org.citra.citra_emu.features.settings.model.IntSetting
import org.citra.citra_emu.features.settings.utils.SettingsFile

/** The menu behind the lock in the corner, which asks a question that small kids can't answer. */
class KidParentMenu(
    private val context: Context,
    private val controls: KidControls,
    private val host: Host
) {
    interface Host {
        fun pauseGame()
        fun resumeGame()
        fun onPerformanceOverlayChanged()
        fun openFullMenu()
        fun turnOffKidMode()
        fun startGameOver()
        fun exitGame()
    }

    private class Entry(val text: String, val onClick: () -> Unit)

    private val settings get() = CitraSettings.activeSettings
    private var dialog: AlertDialog? = null

    /** Asks the question first. */
    fun open() {
        if (dialog != null) {
            return
        }
        host.pauseGame()

        val a = Random.nextInt(3, 10)
        val b = Random.nextInt(3, 10)
        val binding = DialogSoftwareKeyboardBinding.inflate(LayoutInflater.from(context))
        binding.editTextInput.inputType = InputType.TYPE_CLASS_NUMBER
        binding.editTextInput.imeOptions =
            EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI

        var isAnswered = false
        val answer = {
            if (binding.editTextInput.text.toString() == (a * b).toString()) {
                isAnswered = true
                dialog?.dismiss()
                showMenu()
            } else {
                dialog?.dismiss()
            }
        }
        binding.editTextInput.setOnEditorActionListener { _, _, _ ->
            answer()
            true
        }
        show(
            MaterialAlertDialogBuilder(context)
                .setTitle(R.string.kid_parents_only)
                .setMessage(context.getString(R.string.kid_question, a, b))
                .setView(binding.root)
                .setPositiveButton(android.R.string.ok) { _, _ -> answer() }
                .setNegativeButton(android.R.string.cancel, null)
        ) {
            if (!isAnswered) {
                host.resumeGame()
            }
        }
    }

    /** Closes the menu without any effect on the game. */
    fun dismiss() {
        dialog?.setOnDismissListener(null)
        dialog?.dismiss()
        dialog = null
    }

    private fun show(builder: MaterialAlertDialogBuilder, onDismiss: () -> Unit) {
        val newDialog = builder.create()
        newDialog.setOnDismissListener {
            if (dialog === newDialog) {
                dialog = null
            }
            onDismiss()
        }
        dialog = newDialog
        newDialog.show()
    }

    private fun showMenu() {
        val profile = controls.profile
        val entries = listOf(
            Entry(option(R.string.kid_movement, movementName(profile.movement))) {
                chooseMovement()
            },
            Entry(option(R.string.kid_main_button, profile.buttons.firstOrNull()?.name ?: "–")) {
                chooseMainButton()
            },
            Entry(
                option(
                    R.string.kid_other_buttons,
                    profile.buttons.drop(1).joinToString(" ") { it.name }.ifEmpty { "–" }
                )
            ) { chooseOtherButtons() },
            Entry(option(R.string.kid_layout, layoutName(profile.layout))) { chooseLayout() },
            Entry(option(R.string.kid_show_start, onOff(profile.showStart))) {
                updateProfile(profile.copy(showStart = !profile.showStart))
            },
            Entry(option(R.string.kid_hold_lock, onOff(profile.holdLock))) {
                updateProfile(profile.copy(holdLock = !profile.holdLock))
            },
            Entry(context.getString(R.string.kid_reset_controls)) {
                controls.resetProfile()
                showMenu()
            },
            Entry(option(R.string.kid_sharper_picture, onOff(isSharper))) {
                changeForGame(IntSetting.RESOLUTION_FACTOR, if (isSharper) 1 else 2)
            },
            Entry(option(R.string.kid_fix_flickering, onOff(isFlickerFixed))) {
                changeForGame(BooleanSetting.DISABLE_RIGHT_EYE_RENDER, isFlickerFixed)
            },
            Entry(
                option(
                    R.string.kid_show_speed,
                    onOff(settings.get(BooleanSetting.PERF_OVERLAY_ENABLE))
                )
            ) { togglePerformanceOverlay() },
            Entry(option(R.string.kid_fast_cores, onOff(KidMode.preferFastCores))) {
                KidMode.preferFastCores = !KidMode.preferFastCores
                showMenu()
            },
            Entry(context.getString(R.string.kid_start_over)) { confirmStartOver() },
            Entry(context.getString(R.string.kid_full_menu)) {
                host.resumeGame()
                host.openFullMenu()
            },
            Entry(context.getString(R.string.kid_turn_off)) {
                host.resumeGame()
                host.turnOffKidMode()
            },
            Entry(context.getString(R.string.emulation_close_game)) { host.exitGame() }
        )

        var isChosen = false
        show(
            MaterialAlertDialogBuilder(context)
                .setTitle(R.string.kid_menu)
                .setItems(entries.map { it.text }.toTypedArray()) { _, which ->
                    isChosen = true
                    // Let this dialog finish closing first, the entry may open another one
                    controls.post { entries[which].onClick() }
                }
                .setPositiveButton(R.string.kid_back_to_game, null)
        ) {
            if (!isChosen) {
                host.resumeGame()
            }
        }
    }

    private val isSharper get() = settings.get(IntSetting.RESOLUTION_FACTOR) > 1
    private val isFlickerFixed get() = !settings.get(BooleanSetting.DISABLE_RIGHT_EYE_RENDER)

    private fun option(@StringRes name: Int, value: String): String =
        context.getString(R.string.kid_option, context.getString(name), value)

    private fun onOff(isOn: Boolean): String =
        context.getString(if (isOn) R.string.kid_on else R.string.off)

    private fun movementName(movement: KidMovement): String = context.getString(
        when (movement) {
            KidMovement.DRAG -> R.string.kid_movement_drag
            KidMovement.WALK -> R.string.kid_movement_walk
            KidMovement.NONE -> R.string.none
        }
    )

    private fun layoutName(layout: KidLayout): String = context.getString(
        when (layout) {
            KidLayout.TOP_ONLY -> R.string.kid_layout_top_only
            KidLayout.TOP_LARGE -> R.string.kid_layout_top_large
            KidLayout.BOTTOM_LARGE -> R.string.kid_layout_bottom_large
        }
    )

    private fun updateProfile(profile: KidProfile) {
        controls.updateProfile(profile)
        showMenu()
    }

    private fun chooseMovement() = choose(
        R.string.kid_movement,
        KidMovement.entries,
        controls.profile.movement,
        ::movementName
    ) { updateProfile(controls.profile.copy(movement = it)) }

    private fun chooseLayout() = choose(
        R.string.kid_layout,
        KidLayout.entries,
        controls.profile.layout,
        ::layoutName
    ) { updateProfile(controls.profile.copy(layout = it)) }

    private fun chooseMainButton() = choose(
        R.string.kid_main_button,
        BIG_BUTTONS,
        controls.profile.buttons.firstOrNull(),
        { it.name }
    ) { updateProfile(controls.profile.withMainButton(it)) }

    private fun <T> choose(
        @StringRes title: Int,
        options: List<T>,
        current: T?,
        name: (T) -> String,
        onChosen: (T) -> Unit
    ) {
        var chosen: T? = null
        show(
            MaterialAlertDialogBuilder(context)
                .setTitle(title)
                .setSingleChoiceItems(
                    options.map(name).toTypedArray(),
                    options.indexOf(current)
                ) { dialog, which ->
                    chosen = options[which]
                    dialog.dismiss()
                }
                .setNegativeButton(android.R.string.cancel, null)
        ) {
            chosen?.let(onChosen) ?: showMenu()
        }
    }

    private fun chooseOtherButtons() {
        val main = controls.profile.buttons.firstOrNull()
        val options = BIG_BUTTONS.filter { it != main }
        val chosen = controls.profile.buttons.drop(1).toMutableList()
        var isConfirmed = false
        show(
            MaterialAlertDialogBuilder(context)
                .setTitle(R.string.kid_other_buttons_title)
                .setMultiChoiceItems(
                    options.map { it.name }.toTypedArray(),
                    options.map { it in chosen }.toBooleanArray()
                ) { _, which, isChecked ->
                    if (isChecked) chosen.add(options[which]) else chosen.remove(options[which])
                }
                .setPositiveButton(android.R.string.ok) { _, _ -> isConfirmed = true }
                .setNegativeButton(android.R.string.cancel, null)
        ) {
            if (isConfirmed) {
                val buttons = listOfNotNull(main) + chosen.take(KidProfile.MAX_OTHER_BUTTONS)
                updateProfile(controls.profile.copy(buttons = buttons))
            } else {
                showMenu()
            }
        }
    }

    private fun confirmStartOver() {
        var isConfirmed = false
        show(
            MaterialAlertDialogBuilder(context)
                .setTitle(R.string.kid_start_over)
                .setMessage(R.string.kid_start_over_message)
                .setPositiveButton(android.R.string.ok) { _, _ -> isConfirmed = true }
                .setNegativeButton(android.R.string.cancel, null)
        ) {
            if (isConfirmed) host.startGameOver() else showMenu()
        }
    }

    private fun <T> changeForGame(setting: AbstractSetting<T>, value: T) {
        settings.setBySettingsContext(setting, value)
        if (settings.isPerApp()) {
            SettingsFile.saveCustomFile(settings)
        } else {
            SettingsFile.saveSetting(setting, settings)
        }
        NativeLibrary.reloadSettings()
        showMenu()
    }

    private fun togglePerformanceOverlay() {
        val setting = BooleanSetting.PERF_OVERLAY_ENABLE
        settings.setByCurrentState(setting, !settings.get(setting))
        SettingsFile.saveSetting(setting, settings)
        host.onPerformanceOverlayChanged()
        showMenu()
    }

    private companion object {
        val BIG_BUTTONS = KidButton.entries.filter { it != KidButton.START }
    }
}
