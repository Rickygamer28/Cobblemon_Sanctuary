package com.rickygamer28.sanctuary.world

import com.rickygamer28.sanctuary.data.Sanctuary
import net.minecraft.core.BlockPos

/**
 * The buildings on the maps (the Region page's, JourneyMap's and Xaero's): every town building that's up, the habitat
 * ones (the hot spring, the ruins, the Guardian's Rise) and the other mods' (the Fusion Lab…), and each legend's
 * shrine. Each has an icon (textures/map/<icon>.png), a colour and a short tag (Xaero's waypoint letters).
 */
object MapMarkers {
    class Mark(val icon: String, val name: String, val pos: BlockPos, val color: Int, val tag: String)

    private class Style(val title: String, val color: Int, val tag: String)

    private val STYLES = mapOf(
        "basket" to Style("Gathering Post", 0xB8894F, "GP"), "shrine" to Style("Heart Shrine", 0xE0507F, "HS"),
        "tower" to Style("Lookout Tower", 0x7A5C48, "LT"), "market" to Style("Berry Market", 0xD84339, "BM"),
        "hatchery" to Style("Hatchery", 0xE8A317, "H"), "rest" to Style("Rest House", 0xE25555, "RH"),
        "rise" to Style("Guardian's Rise", 0xD9A520, "GR"), "garden" to Style("Berry Garden", 0x5E9E37, "BG"),
        "spring" to Style("Hot Spring", 0xE8693A, "HS"), "ruins" to Style("Desert Ruins", 0xC9A55A, "DR"),
        "relic" to Style("Relic Shrine", 0x7048B8, "RS"), "lab" to Style("Fusion Lab", 0x169DB0, "FL"),
        "observatory" to Style("Observatory", 0x34449C, "O"), "yard" to Style("Workers' Yard", 0x8A6239, "WY"),
        "arena" to Style("Battle Arena", 0xC83030, "BA"), "outpost" to Style("Expedition Outpost", 0x3D8C40, "EO"),
        "stall" to Style("Merchant's Stall", 0xC99A12, "$"),
    )

    /** A building's own name ("Fusion Lab"). */
    fun title(kind: String): String = STYLES[kind]?.title ?: kind.replaceFirstChar { it.uppercase() }

    fun of(s: Sanctuary): List<Mark> {
        val out = ArrayList<Mark>()
        for ((key, packed) in s.landmarks) {
            if (!TownBuildings.isBuilding(key) || packed == Landmarks.NONE) continue
            val kind = key.removePrefix(TownBuildings.PREFIX)
            val st = STYLES[kind] ?: continue
            val title = if (kind == "rise") st.title + (guardianName(s)?.let { " ($it)" } ?: "") else st.title
            out += Mark(kind, title, BlockPos.of(packed).above(), st.color, st.tag)
        }
        // the habitats' own buildings (habitat pieces "f:<zone>:<name>"; each with an icon of its own)
        for ((key, piece) in s.habitatPieces) {
            if (!key.startsWith("f:")) continue
            val name = key.substringAfterLast(':')
            val t = HabitatHouses.TITLES[name] ?: continue
            val at = piece.spots.firstOrNull()?.let { BlockPos.of(it) } ?: BlockPos(piece.info[0], piece.blocks.firstOrNull()?.let { BlockPos.of(it).y } ?: s.center.y, piece.info[1])
            out += Mark("h_$name", t.title, at, t.color, t.tag)
        }
        // the legends' shrines (habitat pieces "m:<zone>:<species>")
        for ((key, piece) in s.habitatPieces) {
            if (!key.startsWith("m:")) continue
            val species = key.substringAfterLast(':')
            val at = piece.spots.firstOrNull()?.let { BlockPos.of(it) } ?: piece.blocks.firstOrNull()?.let { BlockPos.of(it) } ?: continue
            out += Mark("legend", "${speciesName(species)}'s shrine", at, com.rickygamer28.sanctuary.ui.typeColor(piece.zone), "L")
        }
        return out
    }

    private fun guardianName(s: Sanctuary): String? = runCatching {
        com.rickygamer28.sanctuary.life.Guardian.of(s, com.rickygamer28.sanctuary.life.Residents.runtime(s))?.getDisplayName(false)?.string
    }.getOrNull()

    private fun speciesName(id: String): String = runCatching {
        com.cobblemon.mod.common.api.pokemon.PokemonSpecies.getByName(id.substringAfter(':'))?.name
    }.getOrNull() ?: id.replaceFirstChar { it.uppercase() }
}
