package com.rickygamer28.sanctuary

import net.neoforged.neoforge.common.ModConfigSpec

/** Server-side settings (config/cobblemon_sanctuary-server.toml inside the world's serverconfig folder). */
object SanctuaryConfig {
    private val builder = ModConfigSpec.Builder()

    val spawnCapSmall: ModConfigSpec.IntValue = builder
        .comment("How many residents can be out at once in a Small sanctuary (the rest rest in their homes and swap in as you walk around).")
        .defineInRange("residentsOutSmall", 100, 4, 2000)
    val spawnCapMedium: ModConfigSpec.IntValue = builder
        .comment("How many residents can be out at once in a Medium sanctuary.")
        .defineInRange("residentsOutMedium", 180, 4, 2000)
    val spawnCapLarge: ModConfigSpec.IntValue = builder
        .comment("How many residents can be out at once in a Large sanctuary.")
        .defineInRange("residentsOutLarge", 260, 4, 2000)
    val spawnCapHuge: ModConfigSpec.IntValue = builder
        .comment("How many residents can be out at once in a Huge sanctuary.")
        .defineInRange("residentsOutHuge", 320, 4, 2000)

    val spawnRange: ModConfigSpec.IntValue = builder
        .comment("Residents come out in the parts of the valley within this many blocks of a player.")
        .defineInRange("residentRange", 128, 32, 512)

    val allowSmall: ModConfigSpec.BooleanValue = builder.comment("Allow the Small size (radius 128).").define("allowSmall", true)
    val allowMedium: ModConfigSpec.BooleanValue = builder.comment("Allow the Medium size (radius 224).").define("allowMedium", true)
    val allowLarge: ModConfigSpec.BooleanValue = builder.comment("Allow the Large size (radius 320).").define("allowLarge", true)
    val allowHuge: ModConfigSpec.BooleanValue = builder.comment("Allow the Huge size (radius 448).").define("allowHuge", true)

    val mediumResidents: ModConfigSpec.IntValue = builder
        .comment("Residents needed to unlock the Medium size.")
        .defineInRange("mediumResidents", 100, 0, 10000)

    val largeResidents: ModConfigSpec.IntValue = builder
        .comment("Residents needed to unlock the Large size.")
        .defineInRange("largeResidents", 300, 0, 10000)

    val hugeResidents: ModConfigSpec.IntValue = builder
        .comment("Residents needed to unlock the Huge size.")
        .defineInRange("hugeResidents", 600, 0, 100000)

    val generationSpeed: ModConfigSpec.IntValue = builder
        .comment("Most terrain columns dressed per tick while a sanctuary is growing.")
        .defineInRange("maxColumnsPerTick", 4096, 8, 65536)

    val generationMillis: ModConfigSpec.IntValue = builder
        .comment("Milliseconds per tick the sanctuary may spend building biomes (higher = faster building, more server load).")
        .defineInRange("generationMillis", 12, 1, 40)

    val buildFast: ModConfigSpec.BooleanValue = builder
        .comment("Build as fast as possible (Pokémon may move a bit jumpy while the valley is being built). false = build more gently so Pokémon always move smoothly.")
        .define("buildFast", true)

    val generationMillisMax: ModConfigSpec.IntValue = builder
        .comment("When the server has time to spare, building may use up to this many milliseconds per tick (it drops back to generationMillis when the server gets busy). Set it to generationMillis to turn this off.")
        .defineInRange("generationMillisMax", 35, 1, 45)

    val quietBuild: ModConfigSpec.BooleanValue = builder
        .comment("While a valley is being built, send it to players a finished chunk at a time instead of block by block (much less for their game to redraw, so building goes faster, especially in single player). false = players watch every block go in.")
        .define("quietBuild", true)

    val buildFasterWhenEmpty: ModConfigSpec.BooleanValue = builder
        .comment("While no player is in the sanctuary dimension, building may also use the server's spare time beyond generationMillisMax (up to 45 ms a tick, never pushing a tick past 50 ms), since there's nobody there to see Pokémon move jumpily.")
        .define("buildFasterWhenEmpty", true)

    val townPercent: ModConfigSpec.IntValue = builder
        .comment("Size of the town in the middle of the valley, as a percentage of its radius (the rest is habitats, meadows and routes). Reshape after changing it.")
        .defineInRange("townPercent", 14, 8, 40)

    val blockWildSpawns: ModConfigSpec.BooleanValue = builder
        .comment("Stop wild Pokémon from spawning inside sanctuaries, so only residents live there.")
        .define("blockWildSpawns", true)

    val expeditionLootToBasket: ModConfigSpec.BooleanValue = builder
        .comment("Cobblemon Expeditions: loot from residents' expeditions goes straight into the Gathering Basket.")
        .define("expeditionLootToBasket", false)

    val expeditionHomeBonus: ModConfigSpec.IntValue = builder
        .comment("Cobblemon Expeditions: how much stronger (in percent) a resident is on an expedition that suits the habitat it lives in.")
        .defineInRange("expeditionHomeBonus", 15, 0, 100)

    val blockTrainerSpawns: ModConfigSpec.BooleanValue = builder
        .comment("Stop NPC trainers from other mods (like Radical Cobblemon Trainers) from spawning inside sanctuaries.")
        .define("blockTrainerSpawns", true)

    val trainerVisits: ModConfigSpec.BooleanValue = builder
        .comment("Radical Cobblemon Trainers: now and then a trainer suited to you visits the town while you're there, ready for a battle (even with blockTrainerSpawns on).")
        .define("trainerVisits", true)
    val trainerVisitsPerDay: ModConfigSpec.DoubleValue = builder
        .comment("Radical Cobblemon Trainers: about how many trainers visit per in-game day while a member is in the town.")
        .defineInRange("trainerVisitsPerDay", 1.0, 0.1, 10.0)
    val trainerVisitMinutes: ModConfigSpec.IntValue = builder
        .comment("Radical Cobblemon Trainers: how many minutes a visiting trainer stays (longer if you're battling).")
        .defineInRange("trainerVisitMinutes", 8, 1, 60)

    val familiesCobbreeding: ModConfigSpec.BooleanValue = builder
        .comment("Cobbreeding: sanctuary babies inherit the way Cobbreeding's do (IVs, Power items, Destiny Knot, Everstone, ability, egg moves, Poké Ball, its shiny methods). Who can have a family stays the sanctuary's say, legendaries included.")
        .define("familiesCobbreeding", true)

    val basketPastureLoot: ModConfigSpec.BooleanValue = builder
        .comment("Cobblemon Pasture Loot: its item filter and its override rules (custom drops, removed items, a rate of 0) also decide what residents bring to the Gathering Basket.")
        .define("basketPastureLoot", true)

    val fillRivers: ModConfigSpec.BooleanValue = builder
        .comment("Fill rivers and ponds so biomes continue across them.")
        .define("fillRivers", true)

    val fillWaterDepth: ModConfigSpec.IntValue = builder
        .comment("Deepest water (rivers, lakes, ocean) that gets filled in so the biomes continue as land. The Water biome keeps its water.")
        .defineInRange("maxFillDepth", 64, 1, 128)

    val buildWall: ModConfigSpec.BooleanValue = builder
        .comment("Build a wall with gates around the sanctuary's edge.")
        .define("buildWall", true)

    val reshapeTerrain: ModConfigSpec.BooleanValue = builder
        .comment("Reshape the terrain to fit each biome (volcano, lakes, dunes, mesas, peaks, flat hub).")
        .define("reshapeTerrain", true)

    val rivers: ModConfigSpec.BooleanValue = builder
        .comment("Rivers: two rivers wind through the habitats into the lake, with bridges where the routes cross them (needs reshapeTerrain and an awake lake).")
        .define("rivers", true)

    val clearTrees: ModConfigSpec.BooleanValue = builder
        .comment("Clear natural trees inside the sanctuary so the biomes can grow their own plants. Player builds are never touched.")
        .define("clearTrees", true)

    val growthFullAt: ModConfigSpec.IntValue = builder
        .comment("Pokémon of one type needed for its biome to reach full size.")
        .defineInRange("growthFullAt", 20, 1, 1000)

    val friendshipRate: ModConfigSpec.DoubleValue = builder
        .comment("Multiplier for how fast friendships form (1.0 = default).")
        .defineInRange("friendshipRate", 1.0, 0.0, 10.0)

    val rivalryRate: ModConfigSpec.DoubleValue = builder
        .comment("Multiplier for how fast rivalries form (1.0 = default).")
        .defineInRange("rivalryRate", 1.0, 0.0, 10.0)

    val personalDislikeChance: ModConfigSpec.DoubleValue = builder
        .comment("Chance that two Pokémon simply don't get along when they first meet.")
        .defineInRange("personalDislikeChance", 0.08, 0.0, 1.0)

    val meetingChance: ModConfigSpec.DoubleValue = builder
        .comment("Chance per second that two nearby idle residents start interacting.")
        .defineInRange("meetingChance", 0.15, 0.0, 1.0)

    val megaChance: ModConfigSpec.DoubleValue = builder
        .comment("Chance that a resident with a Mega Evolution Mega Evolves during a play-fight (needs Mega Showdown).")
        .defineInRange("megaChance", 0.35, 0.0, 1.0)

    val megaMinSeconds: ModConfigSpec.IntValue = builder
        .comment("Shortest time (seconds) a resident stays Mega Evolved or in another form after a play-fight.")
        .defineInRange("megaMinSeconds", 20, 1, 3600)
    val megaMaxSeconds: ModConfigSpec.IntValue = builder
        .comment("Longest time (seconds) a resident stays Mega Evolved or in another form (a random time between the two).")
        .defineInRange("megaMaxSeconds", 180, 1, 3600)
    val formDefaults: ModConfigSpec.BooleanValue = builder
        .comment("Internal: the 1.33 form times (20 to 180 seconds, were 30 to 300) have been applied to this world's settings.")
        .define("formDefaults", false)

    val basketEnabled: ModConfigSpec.BooleanValue = builder
        .comment("Residents bring their Cobblemon drops, berries and apricorns to a Gathering Basket placed in the valley.")
        .define("basketEnabled", true)
    val basketMinutes: ModConfigSpec.IntValue = builder
        .comment("Minutes between gathering trips (a few residents bring something each time).")
        .defineInRange("basketMinutes", 5, 1, 1440)
    val basketItemCap: ModConfigSpec.IntValue = builder
        .comment("Residents stop bringing an item once the basket holds this many of it.")
        .defineInRange("basketItemCap", 32, 1, 3456)
    val requestsEnabled: ModConfigSpec.BooleanValue = builder
        .comment("Residents ask players for small things (a berry, a visit, a bed in their habitat); doing them grows the Valley Heart.")
        .define("requestsEnabled", true)
    val requestMax: ModConfigSpec.IntValue = builder
        .comment("How many requests can be open at once in a sanctuary.")
        .defineInRange("requestMax", 3, 1, 10)
    val requestMinutes: ModConfigSpec.IntValue = builder
        .comment("Minutes between new requests (while fewer than requestMax are open).")
        .defineInRange("requestMinutes", 8, 1, 1440)
    val evolveInSanctuary: ModConfigSpec.BooleanValue = builder
        .comment("Residents fond of their trainer evolve on their own once they meet their evolution's conditions (level, friendship, time of day). An Everstone or the trainer's 'Stay as it is' stops it.")
        .define("evolveInSanctuary", true)
    val evolveFriendship: ModConfigSpec.IntValue = builder
        .comment("How fond of its trainer a resident must be to evolve in the sanctuary (0-255).")
        .defineInRange("evolveFriendship", 160, 0, 255)
    val visitorsEnabled: ModConfigSpec.BooleanValue = builder
        .comment("Wild Pokémon visit the sanctuary for a day now and then; befriend one and it can stay. (Legendaries never visit.)")
        .define("visitorsEnabled", true)
    val visitorsPerDay: ModConfigSpec.DoubleValue = builder
        .comment("About how many visitors come per in-game day before the Valley Heart (it brings more).")
        .defineInRange("visitorsPerDay", 1.0, 0.05, 10.0)
    val atmosphere: ModConfigSpec.BooleanValue = builder
        .comment("Habitat atmosphere: snowfall on the peak, ash over the volcano, fireflies in the swamp at night, petals in the flower garden… (only particles; the sanctuary never has real weather).")
        .define("atmosphere", true)
    val jobRate: ModConfigSpec.DoubleValue = builder
        .comment("How often residents' jobs turn up something for the basket (1.0 = default, 0 = jobs only change the valley).")
        .defineInRange("jobRate", 1.0, 0.0, 10.0)
    val greetings: ModConfigSpec.BooleanValue = builder
        .comment("Residents that are fond of their trainer come over to say hello.")
        .define("greetings", true)
    val greetFriendship: ModConfigSpec.IntValue = builder
        .comment("Friendship a resident needs to come and greet its trainer.")
        .defineInRange("greetFriendship", 120, 0, 255)

    val autoLimitCrowd: ModConfigSpec.BooleanValue = builder
        .comment("No longer used.")
        .define("autoLimitCrowd", true)

    val caves: ModConfigSpec.BooleanValue = builder
        .comment("Dig big caves (halls and wide tunnels) into the mountain habitats: the Cave & mountain range, and (in valleys planned or reshaped since 1.9.1) the snowy peak, the dragon's den and the volcano, all joined by tunnels.")
        .define("caves", true)
    val caveShare: ModConfigSpec.DoubleValue = builder
        .comment("Share of the mountain habitats' residents (that can't fly or swim) that live down in their part of the caves.")
        .defineInRange("caveShare", 0.4, 0.0, 1.0)

    val pocketShare: ModConfigSpec.DoubleValue = builder
        .comment("Share of residents that live in a little pocket of their habitat out in another area (a pond in the forest, an outcrop in the meadow…).")
        .defineInRange("pocketShare", 0.3, 0.0, 1.0)
    val wanderShare: ModConfigSpec.DoubleValue = builder
        .comment("Roughly how many residents are out wandering a neighbouring habitat or the meadows at any time (they go home after a while).")
        .defineInRange("wanderShare", 0.25, 0.0, 0.9)
    val borderReach: ModConfigSpec.IntValue = builder
        .comment("How many blocks residents may roam across their habitat's border, so Pokémon from both sides mix there (0 = stay inside).")
        .defineInRange("borderReach", 14, 0, 64)

    val awayLife: ModConfigSpec.BooleanValue = builder
        .comment("Residents keep meeting, making friends and rivals and laying eggs while nobody is in the sanctuary.")
        .define("awayLife", true)
    val awayLifeRate: ModConfigSpec.DoubleValue = builder
        .comment("How busy life is while you're away: about (residents / 12 × this) meetings per minute.")
        .defineInRange("awayLifeRate", 1.0, 0.0, 10.0)

    val megaEnabled: ModConfigSpec.BooleanValue = builder
        .comment("Let residents that have a Mega Evolution Mega Evolve during play-fights (needs Mega Showdown).")
        .define("megaEnabled", true)
    val megaNeedsStone: ModConfigSpec.BooleanValue = builder
        .comment("Only residents holding their Mega Stone can Mega Evolve in the sanctuary. Megas without a stone (Rayquaza), Primal Reversions and other form changes still happen.")
        .define("megaNeedsStone", false)
    val hiddenSpecies: ModConfigSpec.ConfigValue<List<String>> = builder
        .comment("Pokémon that never come out in the sanctuary (they stay in the PC): for ones whose model crashes the game",
            "(an addon's model asking for an animation its files don't have, say). Species names, e.g. \"arkhaos\".")
        .defineListAllowEmpty("hiddenSpecies", listOf<String>(), { "" }, { it is String })
    val formsEnabled: ModConfigSpec.BooleanValue = builder
        .comment("Let residents change form for a while during play-fights, as Mega Showdown's items would (Shaymin's Sky Forme,",
            "Aegislash's Blade Forme, Darmanitan's Zen Mode…). Primal Groudon and Kyogre follow megaEnabled. With megaNeedsStone,",
            "they need the item too (the Gracidea, the Red or Blue Orb…). Uses the mega chance and times above.")
        .define("formsEnabled", true)
    val formSkip: ModConfigSpec.ConfigValue<List<String>> = builder
        .comment("Form changes that don't happen in play-fights: any whose aspects contain one of these words",
            "(by default Lost Lore's Shadow forms, which are a corruption rather than a power-up).")
        .defineListAllowEmpty("formSkip", listOf("shadow"), { "" }, { it is String })

    // ---- families and eggs
    val eggsEnabled: ModConfigSpec.BooleanValue = builder
        .comment("Close friends can start a family and lay eggs in the sanctuary. Eggs never hatch on their own.")
        .define("eggsEnabled", true)
    val bondsDefaults: ModConfigSpec.BooleanValue = builder
        .comment("Internal: the 1.28 family threshold (55, was 70) has been applied to this world's settings.")
        .define("bondsDefaults", false)

    val familyFriendship: ModConfigSpec.IntValue = builder
        .comment("How close two residents must be (relationship, 0..100) before they can have an egg.")
        .defineInRange("familyFriendship", 55, 0, 100)
    val eggChance: ModConfigSpec.DoubleValue = builder
        .comment("Chance that a nuzzle between two close friends ends with an egg.")
        .defineInRange("eggChance", 0.2, 0.0, 1.0)
    val eggCooldownMinutes: ModConfigSpec.IntValue = builder
        .comment("Minutes before the same pair can have another egg.")
        .defineInRange("eggCooldownMinutes", 30, 0, 100000)
    val maxEggs: ModConfigSpec.IntValue = builder
        .comment("Most eggs that can wait in the nests of one sanctuary.")
        .defineInRange("maxEggs", 40, 1, 500)
    val eggStepsPerCycle: ModConfigSpec.IntValue = builder
        .comment("Blocks to walk per egg cycle when carrying an egg (most Pokémon have 20 cycles).")
        .defineInRange("eggStepsPerCycle", 32, 1, 1000)
    val incubatorSecondsPerCycle: ModConfigSpec.IntValue = builder
        .comment("Seconds per egg cycle in an Incubator.")
        .defineInRange("incubatorSecondsPerCycle", 12, 1, 3600)

    // Cobblemon Project Fusion (only used when it's installed)
    val fusionEggChance: ModConfigSpec.DoubleValue = builder
        .comment("Project Fusion: in a valley whose owner turned on Fusion eggs, the chance an egg hatches as a fusion of both parents' lines (the father's as its soul). 0 = never, in any valley.")
        .defineInRange("fusionEggChance", 0.25, 0.0, 1.0)
    val fusionVisitorChance: ModConfigSpec.DoubleValue = builder
        .comment("Project Fusion: the chance a wild visitor arrives as a fusion (when Project Fusion's own wild fusions are on). 0 = never.")
        .defineInRange("fusionVisitorChance", 0.15, 0.0, 1.0)
    val fusionBasketFinds: ModConfigSpec.BooleanValue = builder
        .comment("Project Fusion: fusions living in the valley sometimes leave Nucleotides (now and then a DNA Helix) in the Gathering Basket.")
        .define("fusionBasketFinds", true)

    // Other mods (each only used when it's installed)
    val shadowHearts: ModConfigSpec.BooleanValue = builder
        .comment("Shadowed Hearts: Shadow residents' hearts open slowly in the valley (and faster with care and near the Relic Shrine).")
        .define("shadowHearts", true)
    val raidCrystals: ModConfigSpec.BooleanValue = builder
        .comment("Raid Dens: now and then a raid crystal of a habitat's type comes up in it, for a day.")
        .define("raidCrystals", true)
    val raidCrystalChance: ModConfigSpec.IntValue = builder
        .comment("Raid Dens: the chance a raid crystal comes up each in-game day a player is in the valley, in percent.")
        .defineInRange("raidCrystalChance", 25, 0, 100)
    val raidRecovery: ModConfigSpec.BooleanValue = builder
        .comment("Raid Dens: Pokémon back from a raid recover in the valley (healed, and fonder of their trainer faster) for a day.")
        .define("raidRecovery", true)
    val basketSelling: ModConfigSpec.BooleanValue = builder
        .comment("CobbleDollars: the Gathering Basket has a Sell button (at the CobbleDollars bank's prices).")
        .define("basketSelling", true)
    val contestPrize: ModConfigSpec.IntValue = builder
        .comment("CobbleDollars: what a contest winner's trainer wins. 0 = nothing.")
        .defineInRange("contestPrize", 100, 0, 100000)
    val maxEntryFee: ModConfigSpec.IntValue = builder
        .comment("CobbleDollars: the most a sanctuary's owner may charge visitors to come in. 0 = no entry fees.")
        .defineInRange("maxEntryFee", 1000, 0, 1000000)
    val townMerchant: ModConfigSpec.BooleanValue = builder
        .comment("CobbleDollars: a Cobble Merchant keeps a stall in the town.")
        .define("townMerchant", true)
    val sizeContests: ModConfigSpec.BooleanValue = builder
        .comment("Size mods (Size Variations, Scale Variants): some contests are for the biggest and smallest resident.")
        .define("sizeContests", true)
    val sizeInheritance: ModConfigSpec.BooleanValue = builder
        .comment("Size mods: babies born in the valley take after their parents' size.")
        .define("sizeInheritance", true)
    val ftbTeamMembers: ModConfigSpec.BooleanValue = builder
        .comment("FTB Teams: an owner can let their FTB team live in their sanctuary (members join and leave with the team).")
        .define("ftbTeamMembers", true)
    val furniture: ModConfigSpec.BooleanValue = builder
        .comment("CobbleFurnies: the valley's benches, tables, lamps and the town's buildings use CobbleFurnies furniture.")
        .define("furniture", true)
    val workers: ModConfigSpec.BooleanValue = builder
        .comment("Cobbleworkers / Cobblebase: residents with one of their jobs or skills work at job spots in their habitat and bring what they find to the Gathering Basket.")
        .define("workers", true)
    val workerRate: ModConfigSpec.DoubleValue = builder
        .comment("How often workers bring something back (1 = about once every few minutes each; 0 = they still work, but find nothing).")
        .defineInRange("workerRate", 1.0, 0.0, 10.0)
    val moonEvents: ModConfigSpec.BooleanValue = builder
        .comment("Enhanced Celestials: its moons rise over the sanctuaries too, and stir their world events (a Blood Moon wakes the volcano, a Blue Moon brings the fireflies out).")
        .define("moonEvents", true)
    val moonShinyEggs: ModConfigSpec.BooleanValue = builder
        .comment("Enhanced Celestials: eggs laid under a Blue Moon are more often shiny (twice as often; three times under a Super Blue Moon).")
        .define("moonShinyEggs", true)
    val shinyDays: ModConfigSpec.BooleanValue = builder
        .comment("Cobblemon Shiny Days: on a Shiny Day, the residents it's for sparkle, and their eggs in the valley are a little more often shiny.")
        .define("shinyDays", true)

    // ---- legendaries living in the valley
    val legendFinds: ModConfigSpec.BooleanValue = builder
        .comment("A legendary or mythical resident now and then brings a rare find of its habitat's kind to the Gathering Basket.")
        .define("legendFinds", true)
    val legendShrines: ModConfigSpec.BooleanValue = builder
        .comment("A legendary or mythical resident gets a small shrine in its home habitat (with the Valley Heart's habitat decorations).")
        .define("legendShrines", true)

    // ---- growing up in the sanctuary
    val friendshipGrowthMinutes: ModConfigSpec.IntValue = builder
        .comment("Every this many minutes, every Pokémon living in the sanctuary grows a little fonder of its trainer (0 = off).")
        .defineInRange("friendshipGrowthMinutes", 5, 0, 1440)
    val friendshipGrowthPoints: ModConfigSpec.IntValue = builder
        .comment("Friendship points gained each time (Pokémon friendship goes up to 255; friendship evolutions need 160).")
        .defineInRange("friendshipGrowthPoints", 2, 0, 255)
    val playFightXp: ModConfigSpec.BooleanValue = builder
        .comment("Residents gain a little experience from play-fights.")
        .define("playFightXp", true)
    val playFightXpRate: ModConfigSpec.DoubleValue = builder
        .comment("Experience per play-fight is about (5 + level) × this.")
        .defineInRange("playFightXpRate", 1.0, 0.0, 100.0)
    val playFightXpMaxLevel: ModConfigSpec.IntValue = builder
        .comment("Residents stop gaining experience from play-fights at this level.")
        .defineInRange("playFightXpMaxLevel", 100, 1, 100)
    val loadChunksToBuild: ModConfigSpec.BooleanValue = builder
        .comment("The valley builder loads the chunks it's building in (so the whole valley is built in one go, whatever players' render distance).")
        .define("loadChunksToBuild", true)
    val customTypeBiomes: ModConfigSpec.BooleanValue = builder
        .comment("Types added by other mods (Gravelmon's, Lost Lore's…) get a habitat of their own once they have enough Pokémon (off: they always live in a habitat that suits them).")
        .define("customTypeBiomes", true)
    val customHabitatMin: ModConfigSpec.IntValue = builder
        .comment("How many Pokémon of a custom type it takes for it to get a habitat of its own.")
        .defineInRange("customHabitatMin", 15, 1, 1000)
    val customHabitatShare: ModConfigSpec.DoubleValue = builder
        .comment("…and at least this share of a typical habitat's Pokémon (0.4: 40% as many as the middle habitat has), so a",
            "custom type only takes a place in the ring when it's really big next to the others.")
        .defineInRange("customHabitatShare", 0.4, 0.0, 5.0)
    val customSubMin: ModConfigSpec.IntValue = builder
        .comment("How many Pokémon of a custom type it takes for a sub-biome: a district of its own inside the habitat it lives",
            "in, growing with its Pokémon until it becomes a habitat of its own.")
        .defineInRange("customSubMin", 10, 1, 1000)
    val customPocketMin: ModConfigSpec.IntValue = builder
        .comment("How many Pokémon of a custom type it takes for a small pocket of its own, inside the habitat it lives in",
            "(until it has enough for a whole habitat).")
        .defineInRange("customPocketMin", 5, 1, 1000)
    val customTypeHomes = builder
        .comment("Where Pokémon of custom types live (until they get a habitat of their own), as \"type=habitat\": habitats are normal, water, ice, rock, ground, fire, dragon, ghost, poison, grass, fairy, electric. The sanctuary's owner can change it on the Region tab.")
        .defineListAllowEmpty("customTypeHomes", listOf<String>(), { "" }, { it is String })
    val dens: ModConfigSpec.BooleanValue = builder
        .comment("Build dens in every biome that residents walk into to rest and come out of.")
        .define("dens", true)
    val rotationMinutes: ModConfigSpec.IntValue = builder
        .comment("Besides the shift change at dusk and dawn, which residents are out changes every this many minutes (0 = only at dusk and dawn).")
        .defineInRange("rotationMinutes", 40, 0, 1440)
    val allowBigCrowds: ModConfigSpec.BooleanValue = builder
        .comment("Let sanctuary owners choose 'More' or 'Everyone' for how many Pokémon are out at once (heavier on performance).")
        .define("allowBigCrowds", true)
    val crowdMoreMultiplier: ModConfigSpec.DoubleValue = builder
        .comment("'More': this many times the normal number of Pokémon out at once.")
        .defineInRange("crowdMoreMultiplier", 1.75, 1.0, 10.0)
    val crowdEveryoneMax: ModConfigSpec.IntValue = builder
        .comment("'Everyone': every resident comes out, up to this many at once.")
        .defineInRange("crowdEveryoneMax", 800, 1, 5000)
    val despawnHiddenDistance: ModConfigSpec.IntValue = builder
        .comment("Residents are only sent back to rest (to make room for others) when no player is within this many blocks.")
        .defineInRange("despawnHiddenDistance", 48, 0, 256)
    val personalities: ModConfigSpec.BooleanValue = builder
        .comment("Residents behave according to their nature (playful, bold, gentle, laid-back, shy or curious).")
        .define("personalities", true)

    val maxSanctuariesPerPlayer: ModConfigSpec.IntValue = builder
        .comment("How many sanctuaries one player can own or belong to.")
        .defineInRange("maxSanctuariesPerPlayer", 1, 1, 16)

    val spec: ModConfigSpec = builder.build()
}
