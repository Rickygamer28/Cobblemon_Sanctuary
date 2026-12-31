package com.rickygamer28.sanctuary.compat

import com.cobblemon.mod.common.pokemon.Pokemon
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.rickygamer28.sanctuary.CobblemonSanctuary
import com.rickygamer28.sanctuary.Platform
import com.rickygamer28.sanctuary.SanctuaryConfig
import com.rickygamer28.sanctuary.data.Sanctuary
import net.minecraft.core.BlockPos
import net.minecraft.core.particles.BlockParticleOption
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.tags.TagKey
import net.minecraft.world.entity.Entity
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.properties.EnumProperty
import net.minecraft.world.level.block.state.properties.IntegerProperty
import net.minecraft.world.level.storage.loot.LootParams
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets
import net.minecraft.world.level.storage.loot.parameters.LootContextParams
import net.minecraft.world.phys.Vec3
import java.util.UUID

/**
 * Cobbleworkers and Cobblebase: their jobs (Cobbleworkers' datapack jobs, Cobblebase's species skills) for the
 * valley's residents. Residents don't live in pastures, so neither mod sees them; here a resident whose species,
 * types, moves or ability fit one of those jobs does it at the job spots of its habitat (a fishing spot, a dig site,
 * a harvest patch, a forage cache, and the spots that suit the same work) and brings what the job finds (by that
 * mod's own loot tables) to the Gathering Basket. Finds are kept small and slow, as the rest of the basket's are.
 */
object Workers {
    /** The kind of work, and the spots it's done at. */
    enum class Kind(val label: String, val done: String, val spots: Set<String>) {
        FISH("Fishing", "went fishing", setOf("fishing_spot", "pier", "rock_pool", "oasis", "waterfall")),
        DIG("Digging", "dug for treasure", setOf("dig_site", "ore_pile", "fossil_wall", "boulder", "sand_mound", "iron_rock", "scrap_pile", "crystal", "stone_circle")),
        HARVEST("Harvesting", "brought in the harvest", setOf("harvest_patch", "berry_tree", "flower_bed", "flower_ring", "beehive", "mushroom_ring", "tea_party")),
        FIND("Finding", "searched around", setOf("forage_cache", "stump", "hollow_log", "old_bones", "picnic", "hoard", "soul_lantern", "graveyard", "mossy_log", "rotten_log")),
    }

    /** One job a resident can do: which mod it's from, its name, its kind, how long between finds, and what it finds. */
    class Job(val mod: String, val id: String, val name: String, val kind: Kind, val cooldown: Long, val roll: (ServerLevel, Entity?, BlockPos) -> List<ItemStack>)

    val cobbleworkers: Boolean by lazy { runCatching { Platform.current.isModLoaded("cobbleworkers") }.getOrDefault(false) }
    val cobblebase: Boolean by lazy { runCatching { Platform.current.isModLoaded("cobblebase") }.getOrDefault(false) }
    val present: Boolean get() = cobbleworkers || cobblebase

    /** Which mods' names to show ("Cobbleworkers", "Cobblebase" or both). */
    val mods: String get() = listOfNotNull("Cobbleworkers".takeIf { cobbleworkers }, "Cobblebase".takeIf { cobblebase }).joinToString(" and ")

    /** Workers work in this valley (installed, on on the server and on here). */
    fun active(s: Sanctuary): Boolean = present && runCatching { SanctuaryConfig.workers.get() }.getOrDefault(true) && s.on("workers")

    // ------------------------------------------------------------------ what each resident can do

    @Volatile private var server: MinecraftServer? = null
    private class Cached(val key: String, val at: Long, val jobs: List<Job>)
    private val cache = HashMap<UUID, Cached>()

    /** The jobs [pk] can do (worked out again now and then: it may learn a move, evolve, or a datapack change). */
    fun jobs(level: ServerLevel, pk: Pokemon): List<Job> {
        if (!present) return emptyList()
        server = level.server
        val key = "${pk.species.resourceIdentifier}|${pk.aspects.sorted()}|${pk.ability.name}|${pk.level}|${pk.moveSet.getMoves().joinToString { it.name }}"
        val now = level.gameTime
        cache[pk.uuid]?.let { if (it.key == key && now - it.at < 20L * 600) return it.jobs }
        val out = ArrayList<Job>()
        if (cobbleworkers) out += runCatching { CobbleworkersJobs.jobsFor(level.server, pk) }.getOrElse { warn("Cobbleworkers", it); emptyList() }
        if (cobblebase) out += runCatching { CobblebaseJobs.jobsFor(pk) }.getOrElse { warn("Cobblebase", it); emptyList() }
        if (cache.size > 4000) cache.clear()
        cache[pk.uuid] = Cached(key, now, out)
        return out
    }

    private val warned = HashSet<String>()
    private fun warn(mod: String, e: Throwable) {
        if (warned.add(mod)) CobblemonSanctuary.LOGGER.warn("Couldn't read {}'s jobs for the valley's workers: {}", mod, e.toString())
    }

    /** Whether [pk] works here (it has a job, workers are on, and it wasn't told to rest). */
    fun works(level: ServerLevel, s: Sanctuary, pk: Pokemon): Boolean = active(s) && pk.uuid !in s.resting && jobs(level, pk).isNotEmpty()

    /** How much more a worker likes going to a spot where its work is done (1: no more than any). */
    fun spotWeight(level: ServerLevel, s: Sanctuary, pk: Pokemon, kindId: String): Double =
        if (works(level, s, pk) && jobs(level, pk).any { kindId in it.kind.spots }) 6.0 else 1.0

    /** When each worker last brought something back. */
    private val lastFind = HashMap<UUID, Long>()

    /**
     * A worker has come to a spot: if its work is done there, it works for a while and maybe brings something back.
     * Returns what it did ("went fishing"), or null if it had nothing to do here.
     */
    fun work(level: ServerLevel, s: Sanctuary, pk: Pokemon, entity: Entity, kindId: String, at: BlockPos, now: Long): Pair<String, ItemStack?>? {
        if (!works(level, s, pk)) return null
        val job = jobs(level, pk).filter { kindId in it.kind.spots }.randomOrNull() ?: return null
        effects(level, job.kind, at)
        s.stat("work")
        val rate = runCatching { SanctuaryConfig.workerRate.get() }.getOrDefault(1.0)
        // (at the least a few minutes between finds for each worker, however quick the job is with its mod)
        val wait = (maxOf(job.cooldown, 20L * 180) / rate.coerceAtLeast(0.05)).toLong()
        val last = lastFind[pk.uuid]
        if (rate <= 0.0 || "jobs" in s.basketOff || last != null && now - last < wait) return job.kind.done to null
        if (lastFind.size > 4000) lastFind.clear()
        lastFind[pk.uuid] = now
        val finds = runCatching { job.roll(level, entity, at) }.getOrElse { warn(job.mod, it); emptyList() }
            .filter { !it.isEmpty }.take(2).onEach { if (it.count > 3) it.count = 3 }
        var brought: ItemStack? = null
        for (f in finds) if (com.rickygamer28.sanctuary.life.Gathering.add(s, f) && brought == null) brought = f
        return job.kind.done to brought
    }

    private fun effects(level: ServerLevel, kind: Kind, at: BlockPos) {
        val x = at.x + 0.5; val y = at.y + 0.6; val z = at.z + 0.5
        when (kind) {
            Kind.FISH -> { level.sendParticles(ParticleTypes.SPLASH, x, y + 0.2, z, 14, 0.6, 0.1, 0.6, 0.1); level.sendParticles(ParticleTypes.FISHING, x, y, z, 6, 0.5, 0.0, 0.5, 0.02) }
            Kind.DIG -> level.sendParticles(BlockParticleOption(ParticleTypes.BLOCK, level.getBlockState(at.below()).takeIf { !it.isAir } ?: net.minecraft.world.level.block.Blocks.DIRT.defaultBlockState()),
                x, y, z, 18, 0.4, 0.2, 0.4, 0.05)
            Kind.HARVEST -> level.sendParticles(ParticleTypes.HAPPY_VILLAGER, x, y + 0.3, z, 10, 0.6, 0.4, 0.6, 0.0)
            Kind.FIND -> level.sendParticles(ParticleTypes.ENCHANT, x, y + 0.6, z, 16, 0.5, 0.4, 0.5, 0.4)
        }
    }

    /** For the Workers tab: each of a resident's jobs, by name ("Fishing (Cobbleworkers)"). */
    fun describe(level: ServerLevel, pk: Pokemon): List<String> = jobs(level, pk).map { it.name }.distinct()

    // ------------------------------------------------------------------ shared helpers

    internal fun rollTable(level: ServerLevel, id: String, entity: Entity?, at: BlockPos): List<ItemStack> {
        val rl = ResourceLocation.tryParse(id) ?: return emptyList()
        val table = level.server.reloadableRegistries().getLootTable(ResourceKey.create(Registries.LOOT_TABLE, rl))
        val params = LootParams.Builder(level).withParameter(LootContextParams.ORIGIN, Vec3.atCenterOf(at))
            .withOptionalParameter(LootContextParams.THIS_ENTITY, entity).create(LootContextParamSets.CHEST)
        return table.getRandomItems(params)
    }

    /** A block as its job harvests it ("#cobblemon:berries" at its "max" age…), or null. */
    internal fun target(sel: JsonObject): BlockState? {
        val name = sel.get("block")?.asString ?: return null
        val block: Block = if (name.startsWith("#")) {
            val tag = TagKey.create(Registries.BLOCK, ResourceLocation.tryParse(name.drop(1)) ?: return null)
            BuiltInRegistries.BLOCK.getTag(tag).map { it.toList() }.orElse(emptyList()).randomOrNull()?.value() ?: return null
        } else BuiltInRegistries.BLOCK.getOptional(ResourceLocation.tryParse(name) ?: return null).orElse(null) ?: return null
        var st = block.defaultBlockState()
        val props = sel.getAsJsonObject("properties") ?: return st
        for ((k, v) in props.entrySet()) {
            val p = st.block.stateDefinition.getProperty(k) ?: continue
            st = when {
                p is IntegerProperty && v.isJsonPrimitive && v.asJsonPrimitive.isString && v.asString == "max" -> st.setValue(p, p.possibleValues.max())
                p is IntegerProperty && v.isJsonPrimitive && v.asJsonPrimitive.isNumber -> v.asInt.takeIf { it in p.possibleValues }?.let { st.setValue(p, it) } ?: st
                p is EnumProperty<*> && v.isJsonPrimitive -> setEnum(st, p, v.asString)
                else -> st
            }
        }
        return st
    }

    @Suppress("UNCHECKED_CAST")
    private fun setEnum(st: BlockState, p: EnumProperty<*>, name: String): BlockState =
        withValue(st, p as net.minecraft.world.level.block.state.properties.Property<Comparable<Any>>, name)

    private fun <T : Comparable<T>> withValue(st: BlockState, p: net.minecraft.world.level.block.state.properties.Property<T>, name: String): BlockState =
        p.getValue(name).map { st.setValue(p, it) }.orElse(st)

    internal fun drops(level: ServerLevel, st: BlockState, at: BlockPos): List<ItemStack> {
        val out = Block.getDrops(st, level, at, null)
        if (out.isNotEmpty()) return out
        val item = st.block.asItem()
        return if (item != Items.AIR) listOf(ItemStack(item)) else emptyList()
    }
}

// ====================================================================== Cobbleworkers

/**
 * Cobbleworkers' jobs, read from the same datapack files it loads (data/<namespace>/jobs/), so a server's own jobs and
 * changes count too. Only the ones Cobbleworkers itself has (enabled) are used, and only those that find something.
 */
private object CobbleworkersJobs {
    private class Def(val id: String, val name: String, val req: JsonObject, val kind: Workers.Kind, val cooldown: Long,
                      val tables: List<String>, val breaks: JsonObject?)

    private var defs: List<Def>? = null
    private var readAt = 0L

    fun jobsFor(server: MinecraftServer, pk: Pokemon): List<Workers.Job> {
        val now = System.currentTimeMillis()
        if (defs == null || now - readAt > 10 * 60_000L) { defs = read(server); readAt = now }
        return defs.orEmpty().filter { matches(it.req, pk) }.map { d ->
            Workers.Job("Cobbleworkers", d.id, "${d.name} (Cobbleworkers)", d.kind, d.cooldown) { level, entity, at ->
                when {
                    d.breaks != null -> Workers.target(d.breaks)?.let { Workers.drops(level, it, at) }.orEmpty()
                    d.tables.isNotEmpty() -> Workers.rollTable(level, d.tables[level.random.nextInt(d.tables.size)], entity, at)
                    else -> emptyList()
                }
            }
        }
    }

    /** Whether Cobbleworkers has the job [id] (null: couldn't tell). */
    private fun registered(id: String): Boolean? = runCatching {
        val reg = Class.forName("accieo.cobbleworkers.job.JobRegistry")
        val inst = reg.getField("INSTANCE").get(null)
        val get = reg.getMethod("get", String::class.java)
        get.invoke(inst, id) != null || get.invoke(inst, id.substringAfter(':')) != null
    }.getOrNull()

    private fun read(server: MinecraftServer): List<Def> {
        val out = ArrayList<Def>()
        for ((rl, res) in server.resourceManager.listResources("jobs") { it.path.endsWith(".json") }) {
            val path = rl.path.removePrefix("jobs/").removeSuffix(".json")
            val id = "${rl.namespace}:$path"
            val json = runCatching { res.openAsReader().use { JsonParser.parseReader(it).asJsonObject } }.getOrNull() ?: continue
            // (another mod's "jobs" folder isn't Cobbleworkers': its jobs have components, and Cobbleworkers knows them)
            if (!json.has("components") || json.get("enabled")?.asBoolean == false) continue
            if (registered(id) == false) continue
            val comps = json.getAsJsonArray("components") ?: continue
            var tables = emptyList<String>()
            var breakBlock = false
            var target: JsonObject? = null
            for (c in comps) {
                val o = c.asJsonObject
                when (o.get("type")?.asString?.substringAfter(':')) {
                    "loot_generation" -> {
                        if (o.get("context")?.asString == "BLOCK_BREAK") breakBlock = true
                        o.getAsJsonArray("loot_tables")?.let { a -> tables = a.map { it.asString } }
                    }
                    "navigation" -> target = o.getAsJsonObject("target")
                }
            }
            val breaks = if (breakBlock) target else null
            if (breaks == null && tables.isEmpty()) continue
            val blockName = breaks?.get("block")?.asString.orEmpty()
            val kind = when {
                breaks != null && Regex("amethyst|tumblestone|ore|archaeolog|suspicious|gem|crystal").containsMatchIn(blockName) -> Workers.Kind.DIG
                breaks != null -> Workers.Kind.HARVEST
                tables.any { "fishing" in it || "dive" in it } -> Workers.Kind.FISH
                tables.any { "archaeolog" in it } || path.contains("archaeolog") -> Workers.Kind.DIG
                tables.any { "honey" in it } -> Workers.Kind.HARVEST
                else -> Workers.Kind.FIND
            }
            val name = path.substringAfterLast('/').split('_').joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
            out += Def(id, name, json.getAsJsonObject("requirements") ?: JsonObject(), kind, (json.get("cooldown")?.asLong ?: 0L).coerceAtLeast(0L) * 20L, tables, breaks)
        }
        return out
    }

    private fun list(o: JsonObject, k: String): List<String> =
        (o.get(k)?.takeIf { it.isJsonArray }?.asJsonArray?.map { it.asString.lowercase() }) ?: emptyList()

    private fun bare(s: String) = s.substringAfter(':').replace("_", "").replace(" ", "").lowercase()

    /** Its requirements, as Cobbleworkers reads them (each one given must hold; any of a list will do). */
    private fun matches(req: JsonObject, pk: Pokemon): Boolean {
        val species = list(req, "species")
        if (species.isNotEmpty() && species.none { bare(it) == bare(pk.species.resourceIdentifier.path) || bare(it) == bare(pk.species.name) }) return false
        val types = list(req, "types")
        if (types.isNotEmpty() && pk.types.none { it.name.lowercase() in types }) return false
        val abilities = list(req, "abilities")
        if (abilities.isNotEmpty() && bare(pk.ability.name) !in abilities.map { bare(it) }) return false
        val moves = list(req, "moves")
        if (moves.isNotEmpty() && pk.moveSet.getMoves().none { m -> bare(m.name) in moves.map { bare(it) } }) return false
        val aspects = list(req, "aspects")
        if (aspects.isNotEmpty() && pk.aspects.none { it.lowercase() in aspects }) return false
        // (marks aren't read here: a job that asks for one isn't done in the valley)
        if (list(req, "marks").isNotEmpty() || req.get("cosmetic") != null) return false
        req.get("level")?.let { if (it.isJsonPrimitive && pk.level < it.asInt) return false }
        req.get("shiny")?.let { if (it.isJsonPrimitive && pk.shiny != it.asBoolean) return false }
        req.get("friendship")?.let { if (it.isJsonPrimitive && pk.friendship < it.asInt) return false }
        return true
    }
}

// ====================================================================== Cobblebase

/** Cobblebase's species skills (its own registries, read through its classes), for the ones that find something. */
private object CobblebaseJobs {
    private fun inst(cls: String): Pair<Class<*>, Any> {
        val c = Class.forName(cls)
        return c to c.getField("INSTANCE").get(null)
    }

    private val base by lazy { inst("notlown.cobblebase.core.BaseManager") }
    private val species by lazy { inst("notlown.cobblebase.core.SpeciesSkillRegistry") }
    private val skills by lazy { inst("notlown.cobblebase.core.SkillRegistry") }
    private val loot by lazy { inst("notlown.cobblebase.core.LootHelper") }
    private val producer by lazy { runCatching { inst("notlown.cobblebase.core.executors.ProducerExecutor") }.getOrNull() }

    private fun call(o: Pair<Class<*>, Any>, name: String, vararg args: Any?): Any? =
        o.first.methods.first { it.name == name && it.parameterCount == args.size }.invoke(o.second, *args)

    private fun get(obj: Any, name: String): Any? = obj.javaClass.getMethod(name).invoke(obj)

    fun jobsFor(pk: Pokemon): List<Workers.Job> {
        val name = call(base, "resolveSpeciesName", pk) as? String ?: return emptyList()
        val entry = call(species, "getSkills", name) ?: return emptyList()
        val list = get(entry, "getSkills") as? List<*> ?: return emptyList()
        val out = ArrayList<Workers.Job>()
        for (e in list) {
            e ?: continue
            val skillId = get(e, "getSkillId") as? String ?: continue
            val prof = (get(e, "getProficiency") as? Int ?: 3).coerceIn(1, 5)
            val def = call(skills, "get", skillId) ?: continue
            val exec = get(def, "getExecutor") as? String ?: continue
            val label = get(def, "getName") as? String ?: skillId.substringAfter(':')
            val table = get(def, "getLootTable") as? String
            val cd = ((get(def, "getCooldownSeconds") as? Long) ?: 300L) * 20L
            val kind = when {
                exec == "fishing" || exec == "generic_loot" && (table.orEmpty().contains("div") || table.orEmpty().contains("fish")) -> Workers.Kind.FISH
                exec == "mining" || exec in setOf("finder_ore", "finder_treasure", "finder_smith", "finder_bui", "archeology") -> Workers.Kind.DIG
                exec == "harvester" || exec in setOf("finder_see", "finder_food") -> Workers.Kind.HARVEST
                exec.startsWith("finder") || exec == "producer" || exec == "pickup" || exec == "generic_loot" -> Workers.Kind.FIND
                else -> continue
            }
            out += Workers.Job("Cobblebase", skillId, "$label (Cobblebase)", kind, cd) { level, entity, at -> roll(level, entity, at, exec, table, prof, name) }
        }
        return out
    }

    private fun lootOf(level: ServerLevel, id: String, entity: Entity?, at: BlockPos): List<ItemStack> =
        (call(loot, "generateLoot", id, level, at, entity) as? List<*>)?.filterIsInstance<ItemStack>().orEmpty()

    private fun roll(level: ServerLevel, entity: Entity?, at: BlockPos, exec: String, table: String?, prof: Int, species: String): List<ItemStack> {
        val r = level.random
        return when {
            exec == "fishing" -> lootOf(level, table ?: "minecraft:gameplay/fishing", entity, at)
            exec == "generic_loot" || exec == "pickup" || exec == "archeology" -> table?.let { lootOf(level, it, entity, at) }.orEmpty()
            exec == "mining" -> {
                // (the same odds as Cobblebase's own Mining, by proficiency)
                val roll = r.nextInt(1000)
                val ultra = intArrayOf(5, 10, 20, 40, 70)[prof - 1]; val rare = intArrayOf(15, 40, 80, 130, 200)[prof - 1]; val unc = intArrayOf(80, 130, 200, 280, 330)[prof - 1]
                val tier = when { roll < ultra -> "ultra_rare"; roll < ultra + rare -> "rare"; roll < ultra + rare + unc -> "uncommon"; else -> "common" }
                lootOf(level, "cobblebase:mining_$tier", entity, at)
            }
            exec.startsWith("finder") -> {
                // (and its Finders' odds)
                val roll = r.nextInt(100)
                val ultra = intArrayOf(1, 2, 5, 10, 20)[prof - 1]; val rare = intArrayOf(4, 8, 15, 25, 35)[prof - 1]; val unc = intArrayOf(15, 25, 30, 35, 30)[prof - 1]
                val tier = when { roll < ultra -> "ultra_rare"; roll < ultra + rare -> "rare"; roll < ultra + rare + unc -> "uncommon"; else -> "common" }
                lootOf(level, "cobblebase:${exec}_$tier", entity, at)
            }
            exec == "producer" -> {
                val p = producer ?: return emptyList()
                val e = call(p, "getProduceEntry", species) ?: return emptyList()
                val item = BuiltInRegistries.ITEM.getOptional(ResourceLocation.tryParse(get(e, "getItemId") as? String ?: return emptyList()) ?: return emptyList()).orElse(null)
                if (item == null || item == Items.AIR) emptyList() else listOf(ItemStack(item, ((get(e, "getCount") as? Int) ?: 1).coerceIn(1, 3)))
            }
            exec == "harvester" -> {
                // what grows where it works: a berry from the tree, else something from the patch
                harvestAt(level, at) ?: listOf(ItemStack(Items.SWEET_BERRIES, 1 + r.nextInt(2)))
            }
            else -> emptyList()
        }
    }

    private fun harvestAt(level: ServerLevel, at: BlockPos): List<ItemStack>? {
        for (dx in -2..2) for (dz in -2..2) for (dy in -1..2) {
            val p = at.offset(dx, dy, dz)
            val st = level.getBlockState(p)
            val id = BuiltInRegistries.BLOCK.getKey(st.block)
            if (id.namespace == "cobblemon" && (id.path.endsWith("_berry") || id.path.endsWith("_apricorn"))) {
                val item = BuiltInRegistries.ITEM.getOptional(ResourceLocation.fromNamespaceAndPath("cobblemon", id.path)).orElse(null)
                if (item != null && item != Items.AIR) return listOf(ItemStack(item))
            }
            if (st.`is`(net.minecraft.world.level.block.Blocks.SWEET_BERRY_BUSH)) return listOf(ItemStack(Items.SWEET_BERRIES, 2))
        }
        return null
    }
}
