// Copyright 2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.kids

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KidPresetsTest {
    @Test
    fun `titles are matched regardless of symbols and accents`() {
        assertEquals("pokemon x", KidPresets.normalize("Pokémon™ X"))
        assertEquals("mario luigi dream team", KidPresets.normalize("Mario & Luigi™: Dream Team"))
        assertEquals("luigi s mansion", KidPresets.normalize("  Luigi’s Mansion® "))
        assertEquals("", KidPresets.normalize("ポケットモンスター"))
    }

    @Test
    fun `platformers run and jump on the full screen`() {
        for (title in listOf(
            "SUPER MARIO 3D LAND",
            "New SUPER MARIO BROS. 2",
            "Sonic Generations",
            "Kirby: Triple Deluxe",
            "Yoshi's New Island",
            "Donkey Kong Country Returns 3D"
        )) {
            val profile = KidPresets.forTitle(title)
            assertEquals(title, listOf(KidButton.A, KidButton.Y), profile.buttons)
            assertEquals(title, KidMovement.DRAG, profile.movement)
            assertEquals(title, KidLayout.TOP_ONLY, profile.layout)
        }
    }

    @Test
    fun `racing games keep accelerating`() {
        val profile = KidPresets.forTitle("MARIO KART 7")
        assertTrue(profile.holdLock)
        assertEquals(KidButton.A, profile.buttons.first())
        assertTrue(KidPresets.forTitle("Sonic & All-Stars Racing Transformed").holdLock)
    }

    @Test
    fun `pokemon and animal crossing walk to the finger`() {
        for (title in listOf("Pokémon Omega Ruby", "Pokémon Moon", "Animal Crossing: New Leaf")) {
            assertEquals(title, KidMovement.WALK, KidPresets.forTitle(title).movement)
        }
    }

    @Test
    fun `zelda games get their extra button`() {
        assertTrue(
            KidButton.L in KidPresets.forTitle("The Legend of Zelda: Ocarina of Time 3D").buttons
        )
        assertTrue(
            KidButton.Y in KidPresets.forTitle("The Legend of Zelda: A Link Between Worlds").buttons
        )
    }

    @Test
    fun `exceptions win over their series`() {
        assertEquals(KidLayout.BOTTOM_LARGE, KidPresets.forTitle("Pokémon Shuffle").layout)
        assertEquals(KidLayout.TOP_LARGE, KidPresets.forTitle("Paper Mario: Sticker Star").layout)
        assertEquals(KidProfile(), KidPresets.forTitle("Luigi’s Mansion 2"))
    }

    @Test
    fun `unknown games and partial words use the default`() {
        assertEquals(KidProfile(), KidPresets.forTitle("Some Homebrew"))
        assertEquals(KidProfile(), KidPresets.forTitle("Supersonics"))
        assertEquals(KidProfile(), KidPresets.forTitle(""))
    }

    @Test
    fun `changing the main button keeps the other buttons`() {
        val profile = KidProfile(buttons = listOf(KidButton.A, KidButton.B, KidButton.Y))
        assertEquals(
            listOf(KidButton.Y, KidButton.B, KidButton.A),
            profile.withMainButton(KidButton.Y).buttons
        )
        assertEquals(
            listOf(KidButton.X, KidButton.B, KidButton.Y),
            profile.withMainButton(KidButton.X).buttons
        )
        assertEquals(profile, profile.withMainButton(KidButton.A))
    }
}
