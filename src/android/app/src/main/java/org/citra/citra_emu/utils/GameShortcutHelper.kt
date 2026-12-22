// Copyright 2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.utils

import android.content.Context
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import androidx.core.graphics.createBitmap
import androidx.core.graphics.get
import androidx.core.graphics.scale
import java.io.IOException
import java.nio.IntBuffer
import org.citra.citra_emu.CitraApplication
import org.citra.citra_emu.model.Game

/**
 * Builds and pins the home screen icons that launch straight into a game.
 */
object GameShortcutHelper {
    // An adaptive icon is 108dp wide, of which the launcher shows the central 72dp. At 4px per dp
    // that is a 432px canvas with a 288px visible area.
    private const val CANVAS_SIZE = 432
    const val VISIBLE_SIZE = 288

    // The 48px icon of the game scaled by a whole number, small enough to survive a round mask.
    private const val GAME_ICON_SIZE = 48
    private const val GAME_ICON_SCALE = 5

    /** Some launchers, such as HyperOS and MIUI, silently ignore requests until allowed. */
    val needsLauncherPermission: Boolean
        get() = Build.MANUFACTURER.equals("Xiaomi", ignoreCase = true)

    private fun manager(context: Context): ShortcutManager? =
        context.getSystemService(ShortcutManager::class.java)

    fun isSupported(context: Context): Boolean =
        manager(context)?.isRequestPinShortcutSupported == true

    /** Stable per game, so that two games sharing a name do not replace each other. */
    fun shortcutId(game: Game): String = if (game.titleId != 0L) {
        String.format("game_%016X", game.titleId)
    } else {
        "file_${game.path}"
    }

    fun isPinned(context: Context, game: Game): Boolean {
        val id = shortcutId(game)
        return manager(context)?.pinnedShortcuts?.any { it.id == id } == true
    }

    /**
     * Asks the launcher to pin an icon for the given game. Returns false if that isn't possible.
     *
     * @param picture A custom picture to show instead of the icon of the game.
     */
    fun requestPin(
        context: Context,
        game: Game,
        name: String = game.title,
        picture: Bitmap? = null
    ): Boolean {
        val shortcutManager = manager(context) ?: return false
        if (!shortcutManager.isRequestPinShortcutSupported) {
            return false
        }

        return try {
            val shortcut = ShortcutInfo.Builder(context, shortcutId(game))
                .setShortLabel(name)
                .setLongLabel(name)
                .setIcon(Icon.createWithAdaptiveBitmap(createIcon(game, picture)))
                .setIntent(game.launchIntent.apply { putExtra("launchedFromShortcut", true) })
                .build()
            if (isPinned(context, game)) {
                shortcutManager.updateShortcuts(listOf(shortcut))
            }
            shortcutManager.requestPinShortcut(shortcut, null)
        } catch (e: IOException) {
            Log.error("[GameShortcutHelper] ${e.message}")
            false
        } catch (e: IllegalArgumentException) {
            Log.error("[GameShortcutHelper] Launcher rejected the shortcut: ${e.message}")
            false
        } catch (e: IllegalStateException) {
            Log.error("[GameShortcutHelper] Cannot pin a shortcut right now: ${e.message}")
            false
        }
    }

    private fun createIcon(game: Game, picture: Bitmap?): Bitmap {
        val content = picture?.scale(VISIBLE_SIZE, VISIBLE_SIZE) ?: gameIcon(game)
        val canvasBitmap = createBitmap(CANVAS_SIZE, CANVAS_SIZE)
        val canvas = Canvas(canvasBitmap)
        canvas.drawColor(if (content != null) edgeColor(content) else Color.DKGRAY)
        content?.let {
            val offset = (CANVAS_SIZE - it.width) / 2f
            canvas.drawBitmap(it, offset, offset, null)
        }
        return canvasBitmap
    }

    fun gameIcon(game: Game): Bitmap? {
        val pixels = game.icon ?: return null
        val icon = createBitmap(GAME_ICON_SIZE, GAME_ICON_SIZE, Bitmap.Config.RGB_565)
        icon.copyPixelsFromBuffer(IntBuffer.wrap(pixels))
        val size = GAME_ICON_SIZE * GAME_ICON_SCALE
        // Whole number scaling without filtering keeps the pixels crisp
        return icon.copy(Bitmap.Config.ARGB_8888, false).scale(size, size, false)
    }

    /** Average color of the border of the picture, so that the background blends in with it. */
    private fun edgeColor(bitmap: Bitmap): Int {
        var red = 0
        var green = 0
        var blue = 0
        var count = 0
        fun add(color: Int) {
            red += Color.red(color)
            green += Color.green(color)
            blue += Color.blue(color)
            count++
        }
        for (i in 0 until bitmap.width) {
            add(bitmap[i, 0])
            add(bitmap[i, bitmap.height - 1])
        }
        for (i in 0 until bitmap.height) {
            add(bitmap[0, i])
            add(bitmap[bitmap.width - 1, i])
        }
        return Color.rgb(red / count, green / count, blue / count)
    }

    /** Loads a picture chosen by the user as a square that fills the visible part of the icon. */
    fun loadPicture(uri: Uri, stretch: Boolean): Bitmap? {
        val resolver = CitraApplication.appContext.contentResolver
        val source = try {
            // Hardware bitmaps cannot be read back or drawn on a software canvas
            ImageDecoder.decodeBitmap(
                ImageDecoder.createSource(resolver, uri)
            ) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val smallest = minOf(info.size.width, info.size.height)
                decoder.setTargetSampleSize(maxOf(1, smallest / VISIBLE_SIZE))
            }
        } catch (e: IOException) {
            Log.error("[GameShortcutHelper] Could not read the picture: ${e.message}")
            return null
        }
        if (stretch) {
            return source.scale(VISIBLE_SIZE, VISIBLE_SIZE)
        }
        val side = minOf(source.width, source.height)
        return Bitmap.createBitmap(
            source,
            (source.width - side) / 2,
            (source.height - side) / 2,
            side,
            side
        ).scale(VISIBLE_SIZE, VISIBLE_SIZE)
    }
}
