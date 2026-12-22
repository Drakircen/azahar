// Copyright 2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.kids

import java.text.Normalizer

/**
 * Picks the initial controls of a game from its title, which works for every region and revision
 * of the game.
 */
object KidPresets {
    private val platformer = KidProfile(
        movement = KidMovement.DRAG,
        buttons = listOf(KidButton.A, KidButton.Y),
        layout = KidLayout.TOP_ONLY
    )
    private val racing = KidProfile(
        movement = KidMovement.DRAG,
        buttons = listOf(KidButton.A, KidButton.L),
        layout = KidLayout.TOP_ONLY,
        holdLock = true,
        showStart = false
    )
    private val roleplaying = KidProfile(
        movement = KidMovement.WALK,
        buttons = listOf(KidButton.A, KidButton.B),
        layout = KidLayout.TOP_LARGE,
        showStart = false
    )
    private val touch = KidProfile(
        movement = KidMovement.NONE,
        buttons = listOf(KidButton.A),
        layout = KidLayout.BOTTOM_LARGE,
        showStart = false
    )

    // The first match wins, so exceptions go before the series they belong to
    private val presets: List<Pair<List<String>, KidProfile>> = listOf(
        listOf("mario kart", "all stars racing", "racing transformed", "ridge racer") to racing,

        listOf("minis on the move", "mario vs donkey kong", "tipping stars", "picross") to touch,
        listOf(
            "pokemon shuffle",
            "pokemon art academy",
            "pokemon picross",
            "art academy",
            "brain",
            "nintendogs",
            "puzzle",
            "tetris"
        ) to touch,

        // These share the Mario name but aren't platformers
        listOf(
            "paper mario", "mario luigi", "mario and luigi", "mario party", "mario tennis",
            "mario golf", "mario sports", "olympic", "dr mario", "luigi s mansion"
        ) to KidProfile(),

        listOf("pokemon", "animal crossing", "fantasy life", "disney magical world") to
            roleplaying,

        // Each game has one extra action it cannot be played without
        listOf("ocarina of time", "majora s mask") to
            KidProfile(buttons = listOf(KidButton.A, KidButton.B, KidButton.L)),
        listOf("link between worlds", "tri force heroes", "zelda") to
            KidProfile(buttons = listOf(KidButton.A, KidButton.B, KidButton.Y)),

        listOf(
            "mario", "sonic", "kirby", "yoshi", "donkey kong", "luigi u", "rayman", "mega man",
            "epic mickey", "castle of illusion"
        ) to platformer
    )

    fun forTitle(title: String): KidProfile {
        val name = " ${normalize(title)} "
        return presets.firstOrNull { (keywords, _) -> keywords.any { " $it " in name } }?.second
            ?: KidProfile()
    }

    /** Lowercase words without accents or symbols: "Pokémon™ Ω" becomes "pokemon". */
    internal fun normalize(title: String): String =
        Normalizer.normalize(title.replace("™", " ").replace("®", " "), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .lowercase()
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()
}
