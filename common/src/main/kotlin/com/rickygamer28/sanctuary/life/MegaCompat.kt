package com.rickygamer28.sanctuary.life

import com.cobblemon.mod.common.api.pokemon.PokemonProperties
import com.cobblemon.mod.common.api.pokemon.feature.FlagSpeciesFeature
import com.cobblemon.mod.common.api.pokemon.feature.StringSpeciesFeature
import com.cobblemon.mod.common.entity.pokemon.PokemonEntity
import com.cobblemon.mod.common.pokemon.Pokemon
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.rickygamer28.sanctuary.CobblemonSanctuary
import com.rickygamer28.sanctuary.SanctuaryConfig
import com.rickygamer28.sanctuary.data.Sanctuary
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import java.util.UUID

/**
 * Mega Evolution, Primal Reversion and other form changes during play-fights, with Cobblemon: Mega Showdown installed.
 *
 * Mega Showdown describes every Mega Stone in a data file (`data/<ns>/mega_showdown/mega/<stone>.json`) with the
 * species it works for and the aspects to apply ("mega_evolution=mega") and to revert ("mega_evolution=none"), and
 * its other form changes the same way: items held (the Red and Blue Orbs for Primal Groudon and Kyogre), items used
 * on a Pokémon (the Gracidea for Shaymin's Sky Forme) and forms taken in battle (Aegislash's Blade Forme, Darmanitan's
 * Zen Mode…). Those files are read here, so the sanctuary works with every Mega Showdown version and with custom ones.
 * A changed Pokémon keeps its original typing for its home (see TypeLogic), and goes back after a while.
 *
 * Addons that give a species Mega or Primal forms of their own without Mega Showdown files (Gravelmon's fakemon
 * megas, say) work too: those forms are found in the species' data and taken through their aspects.
 */
object MegaCompat {
    val megaShowdownLoaded: Boolean by lazy { com.rickygamer28.sanctuary.Platform.current.isModLoaded("mega_showdown") }

    /** What a change is: a Mega Evolution, a Primal Reversion, or another form change (and from which kind of file). */
    enum class Kind { MEGA, PRIMAL, FORM }

    private class Stone(val items: Set<String>, val species: Set<String>, val apply: List<String>, val revert: List<String>,
                        val required: List<List<String>>, val blacklist: List<List<String>>, val kind: Kind, val held: Boolean = false)

    /** Mega Showdown's folders of form changes, and whether the item has to be held for the form (then it's Mega Showdown's to keep). */
    private val FOLDERS = listOf("mega" to false, "held_form_change" to true, "form_change_interact" to false, "battle_form" to false)
    private const val SAVED_REVERT = "sanctuary_form_revert"
    /** When it goes back (game time), the form it was in before, and the data files' own way back (if restoring falls short). */
    private const val SAVED_UNTIL = "sanctuary_form_until"
    private const val SAVED_FORM = "sanctuary_form_before"
    private const val SAVED_FALLBACK = "sanctuary_form_fallback"
    /** "Put the forced aspects back as they were": the list follows, comma-separated. */
    private const val FORCED = "sanctuary=forced:"
    /** "Add this aspect" / "take this aspect away": how a species' own Mega or Primal form is taken and left. */
    private const val ADD = "sanctuary+aspect:"
    private const val REMOVE = "sanctuary-aspect:"

    /** The Mega and Primal forms a species has in its own data (an addon's), as changes; none for its normal form already changed. */
    private fun ownForms(pokemon: Pokemon): List<Stone> {
        if (pokemon.form != pokemon.species.standardForm) return emptyList()
        return pokemon.species.forms.mapNotNull { f ->
            val n = f.name.lowercase()
            val kind = when { n.startsWith("mega") -> Kind.MEGA; n == "primal" || n.startsWith("primal") -> Kind.PRIMAL; else -> return@mapNotNull null }
            val aspects = f.aspects.filter { it.isNotBlank() }.ifEmpty { return@mapNotNull null }
            Stone(emptySet(), emptySet(), aspects.map { ADD + it }, aspects.map { REMOVE + it }, emptyList(), emptyList(), kind)
        }
    }

    private class Active(val revertAt: Long, val revert: List<String>, val entity: PokemonEntity)

    private var stones: List<Stone>? = null
    private var loadedFor: MinecraftServer? = null
    private val active = HashMap<UUID, Active>()
    private val lastRoll = HashMap<UUID, Long>()
    /** Pokémon whose way back didn't take: tried again each second, a few times, before giving up on the record. */
    private val tries = HashMap<UUID, Int>()
    /** Each player's party as it was a second ago, to spot a Pokémon that has just joined it. */
    private val partySeen = HashMap<UUID, Set<UUID>>()
    /** Leftover Megas already taken out of it once (one that stays one is its own form: it isn't tried again). */
    private val staleTried = HashSet<UUID>()
    private val MEGA_ASPECTS = setOf("mega", "mega_x", "mega_y", "mega_z", "mega-x", "mega-y", "mega-z", "primal", "gmax", "gigantamax", "eternamax")
    /** Words in a form's name that make it a battle-only form ("Mega-Y", "Clone-Mega-Y", "Galar-Gmax"…). */
    private val BATTLE_WORDS = setOf("mega", "megax", "megay", "megaz", "primal", "gmax", "gigantamax", "eternamax")

    /** Is a form's name one of a battle-only form's (a Mega, Primal, Gigantamax, whatever comes before it)? */
    fun battleFormName(name: String): Boolean =
        name.lowercase().split('-', '_', ' ').any { it in BATTLE_WORDS }

    /** The server's own record of the Pokémon play-fights changed (see SanctuaryData.formChanges). */
    private fun record(): HashMap<UUID, net.minecraft.nbt.CompoundTag>? =
        CobblemonSanctuary.server?.let { runCatching { com.rickygamer28.sanctuary.data.SanctuaryData.get(it).formChanges }.getOrNull() }

    private fun dirty() { CobblemonSanctuary.server?.let { runCatching { com.rickygamer28.sanctuary.data.SanctuaryData.get(it).setDirty() } } }

    /** What's kept about a change, under [key]: on the Pokémon, or failing that in the server's record. */
    private fun saved(pokemon: Pokemon, key: String): String =
        runCatching { pokemon.persistentData.getString(key) }.getOrDefault("").ifEmpty { record()?.get(pokemon.uuid)?.getString(key).orEmpty() }

    private fun savedUntil(pokemon: Pokemon): Long =
        runCatching { pokemon.persistentData.getLong(SAVED_UNTIL) }.getOrDefault(0L).takeIf { it != 0L } ?: (record()?.get(pokemon.uuid)?.getLong(SAVED_UNTIL) ?: 0L)

    private fun strings(e: JsonElement?): List<String> = when {
        e == null || e.isJsonNull -> emptyList()
        e.isJsonArray -> e.asJsonArray.mapNotNull { if (it.isJsonPrimitive) it.asString else null }
        e.isJsonPrimitive -> listOf(e.asString)
        else -> emptyList()
    }

    private fun nested(e: JsonElement?): List<List<String>> = when {
        e == null || !e.isJsonArray -> emptyList()
        else -> (e as JsonArray).map { strings(it) }
    }

    private fun load(server: MinecraftServer): List<Stone> {
        if (loadedFor === server) stones?.let { return it }
        val list = ArrayList<Stone>()
        // items by their id without underscores: an addon's stone can be named "delta_blastoisite" for the file "deltablastoisite"
        val itemsByName = runCatching { BuiltInRegistries.ITEM.keySet().groupBy({ "${it.namespace}:${it.path.replace("_", "")}" }, { it.toString() }) }.getOrDefault(emptyMap())
        for ((folder, heldForm) in FOLDERS) runCatching {
            val found = server.resourceManager.listResources("mega_showdown/$folder") { it.path.endsWith(".json") }
            for ((id, res) in found) {
                runCatching {
                    val json = res.openAsReader().use { JsonParser.parseReader(it) }.asJsonObject
                    val file = id.path.substringAfterLast('/').removeSuffix(".json")
                    val conditions = json.get("aspect_conditions")
                    val cond: JsonObject? = when {
                        conditions == null -> null
                        conditions.isJsonArray -> conditions.asJsonArray.firstOrNull()?.asJsonObject
                        else -> conditions.asJsonObject
                    }
                    val apply = cond?.getAsJsonObject("apply")
                    val revert = cond?.getAsJsonObject("revert")
                    val mega = folder == "mega"
                    val applyAspects = strings(apply?.get("aspects")).ifEmpty { if (mega) listOf("mega_evolution=mega") else emptyList() }
                    val revertAspects = strings(revert?.get("aspects")).ifEmpty { if (mega) listOf("mega_evolution=none") else emptyList() }
                    // (a form change needs both ways, or the Pokémon couldn't go back)
                    if (applyAspects.isEmpty() || revertAspects.isEmpty()) return@runCatching
                    val kind = when {
                        applyAspects.any { it.lowercase().endsWith("=primal") } -> Kind.PRIMAL
                        mega -> Kind.MEGA
                        else -> Kind.FORM
                    }
                    val aspectCond = apply?.getAsJsonObject("aspect")
                    val items = linkedSetOf("${id.namespace}:$file", "mega_showdown:$file")
                    for (key in listOf("item", "item_id", "items")) items += strings(json.get(key))
                    for (ns in listOf(id.namespace, "mega_showdown")) itemsByName["$ns:${file.replace("_", "")}"]?.let { items += it }
                    val species = (strings(json.get("pokemons")) + strings(json.get("pokemon"))).map { it.lowercase().replace(" ", "").replace("-", "") }.toSet()
                    if (species.isNotEmpty()) list += Stone(items, species, applyAspects, revertAspects,
                        nested(aspectCond?.get("required_aspects")), nested(aspectCond?.get("blacklist_aspects")), kind, heldForm)
                }.onFailure { CobblemonSanctuary.LOGGER.debug("Skipping Mega Showdown file {}", id, it) }
            }
        }.onFailure { CobblemonSanctuary.LOGGER.warn("Couldn't read Mega Showdown's {} data", folder, it) }
        CobblemonSanctuary.LOGGER.info("Sanctuary: found {} Mega Stones, {} Primal Reversions and {} other form changes from Mega Showdown",
            list.count { it.kind == Kind.MEGA }, list.count { it.kind == Kind.PRIMAL }, list.count { it.kind == Kind.FORM })
        stones = list
        loadedFor = server
        return list
    }

    fun isMega(pokemon: Pokemon): Boolean =
        pokemon.aspects.any { it.lowercase() in MEGA_ASPECTS } || battleFormName(pokemon.form.name)

    /** Is the Pokémon in a form it took for a while in the sanctuary (a Mega, a Primal, Sky Forme…)? Its home stays its normal form's. */
    fun isChanged(pokemon: Pokemon): Boolean =
        pokemon.uuid in active || runCatching { pokemon.persistentData.contains(SAVED_REVERT) }.getOrDefault(false) || isMega(pokemon)

    /**
     * The Mega Evolution this Pokémon can do. In the sanctuary it doesn't need to hold its Mega Stone (unless the
     * config says so); if it holds one, that one is used (Charizard X or Y), otherwise one of its megas at random.
     */
    private fun stoneFor(server: MinecraftServer, pokemon: Pokemon, random: net.minecraft.util.RandomSource,
                         megas: Boolean = SanctuaryConfig.megaEnabled.get(), forms: Boolean = SanctuaryConfig.formsEnabled.get()): Stone? {
        val name = pokemon.species.name.lowercase().replace(" ", "").replace("-", "")
        val aspects = pokemon.aspects.map { it.lowercase() }.toSet()
        val skip = runCatching { SanctuaryConfig.formSkip.get().map { it.lowercase() } }.getOrDefault(listOf("shadow"))
        val heldId = pokemon.heldItem().takeIf { !it.isEmpty }?.let { BuiltInRegistries.ITEM.getKey(it.item).toString() }
        val heldName = heldId?.substringAfter(':')?.replace("_", "")
        fun holds(st: Stone) = heldId != null && (heldId in st.items || st.items.any { it.substringAfter(':').replace("_", "") == heldName })
        val options = load(server).filter { st ->
            name in st.species &&
                (if (st.kind == Kind.FORM) forms else megas) &&
                st.apply.none { a -> skip.any { w -> w.isNotBlank() && a.lowercase().contains(w) } } &&
                // a form its held item gives it is Mega Showdown's to keep: it isn't changed back and forth here
                !(st.held && holds(st)) &&
                (st.required.isEmpty() || st.required.any { group -> group.all { it.lowercase() in aspects } }) &&
                st.blacklist.none { group -> group.isNotEmpty() && group.all { it.lowercase() in aspects } }
        }
        if (options.isEmpty()) {
            if (!megas) return null
            // an addon's own Mega or Primal forms have no stone to hold: "needs the stone held" doesn't stop them
            val own = ownForms(pokemon)
            if (own.isEmpty()) return null
            return own[random.nextInt(own.size)]
        }
        options.firstOrNull { holds(it) }?.let { return it }
        // "needs the stone held" only stops the Megas that have a Mega Stone: Mega Rayquaza (Dragon Ascent), Primal
        // Reversions and other form changes (Aegislash, Shaymin…) have none, so they still happen
        val pool = if (SanctuaryConfig.megaNeedsStone.get()) options.filter { !hasStone(it) } else options
        if (pool.isEmpty()) return null
        return pool[random.nextInt(pool.size)]
    }

    /** A Mega Evolution with a Mega Stone that exists as an item (it could be held). */
    private fun hasStone(st: Stone): Boolean =
        st.kind == Kind.MEGA && st.items.any { id -> net.minecraft.resources.ResourceLocation.tryParse(id)?.let { BuiltInRegistries.ITEM.containsKey(it) } == true }

    /** An aspect added or taken away by hand (a species' own form), true if [p] was one. */
    private fun ownAspect(pokemon: Pokemon, p: String): Boolean {
        val add = p.startsWith(ADD)
        if (!add && !p.startsWith(REMOVE)) return false
        val aspect = p.substring(if (add) ADD.length else REMOVE.length)
        if (add == (aspect in pokemon.forcedAspects)) return true // already so
        runCatching {
            pokemon.forcedAspects = if (add) pokemon.forcedAspects + aspect else pokemon.forcedAspects - aspect
            pokemon.updateAspects()
            pokemon.updateForm()
        }.onFailure { CobblemonSanctuary.LOGGER.debug("Couldn't change aspect {}", p, it) }
        return true
    }

    private fun applyAll(entity: PokemonEntity, props: List<String>) = applyTo(entity.pokemon, entity, props)

    /**
     * Is "feature=value" already so? Every real form change also rewrites the Pokémon's moves and sends them to its
     * trainer; changes that change nothing are skipped, so a Pokémon is changed as few times as possible in a row.
     * (Cobblemon can crash while sending moves that are changed again in the same moment.)
     */
    private fun already(pokemon: Pokemon, p: String): Boolean {
        val key = p.substringBefore('=', "").trim()
        val value = p.substringAfter('=', "").trim()
        if (key.isEmpty() || key.contains(' ') || value.isEmpty() || value.contains(' ')) return false
        return when (val f = pokemon.features.firstOrNull { it.name.equals(key, true) }) {
            is StringSpeciesFeature -> f.value.equals(value, true)
            is FlagSpeciesFeature -> f.enabled == value.toBooleanStrictOrNull()
            else -> false
        }
    }

    /**
     * "feature=value" for a choice feature the Pokémon already has, set straight on it. Through Cobblemon's
     * properties a value has to be one of the feature's choices, and a feature's default often isn't one: Mega
     * Showdown's mega_evolution goes back to "none", which isn't among its choices, so "mega_evolution=none" did
     * nothing and Megas stayed Megas (in the valley and in the party).
     */
    private fun setChoice(pokemon: Pokemon, entity: PokemonEntity?, p: String): Boolean {
        val key = p.substringBefore('=', "").trim()
        val value = p.substringAfter('=', "").trim()
        if (key.isEmpty() || key.contains(' ') || value.isEmpty() || value.contains(' ')) return false
        val existing = pokemon.features.firstOrNull { it.name.equals(key, true) }
        // (a flag the Pokémon has, or a true/false value: Cobblemon's properties take those fine)
        if (existing is FlagSpeciesFeature || value.equals("true", true) || value.equals("false", true)) return false
        // (otherwise the way Mega Showdown itself does it: the feature set straight, whether it has one yet or not)
        runCatching {
            val f = StringSpeciesFeature((existing as? StringSpeciesFeature)?.name ?: key, value)
            if (entity != null && !entity.isRemoved && entity.pokemon === pokemon) f.apply(entity) else f.apply(pokemon)
        }.onFailure { CobblemonSanctuary.LOGGER.debug("Couldn't set {}", p, it) }
        // (and if that didn't take either, by hand)
        val now = pokemon.features.firstOrNull { it.name.equals(key, true) } as? StringSpeciesFeature
        if (now != null && !now.value.equals(value, true)) runCatching {
            now.value = value
            pokemon.markFeatureDirty(now)
        }
        runCatching { pokemon.updateAspects(); pokemon.updateForm() }
        return true
    }

    /** Applies form properties to the Pokémon (through its entity while it's out, so everyone sees it). */
    private fun applyTo(pokemon: Pokemon, entity: PokemonEntity?, props: List<String>) = QuietMoves.run(pokemon) { applyLoud(pokemon, entity, props) }

    private fun applyLoud(pokemon: Pokemon, entity: PokemonEntity?, props: List<String>) {
        for (p in props) {
            if (p.isBlank() || ownAspect(pokemon, p)) continue
            if (p.startsWith(FORCED)) {
                val forced = p.removePrefix(FORCED).split(',').filter { it.isNotBlank() }.toSet()
                if (forced == pokemon.forcedAspects.toSet()) continue // already so
                runCatching {
                    pokemon.forcedAspects = forced
                    pokemon.updateAspects()
                    pokemon.updateForm()
                }.onFailure { CobblemonSanctuary.LOGGER.debug("Couldn't restore forced aspects", it) }
                continue
            }
            if (already(pokemon, p)) continue
            if (setChoice(pokemon, entity, p)) continue
            runCatching {
                val props = PokemonProperties.parse(p)
                if (entity != null && !entity.isRemoved && entity.pokemon === pokemon) props.apply(entity) else props.apply(pokemon)
            }.onFailure { CobblemonSanctuary.LOGGER.debug("Couldn't apply {}", p, it) }
        }
    }

    /**
     * How to put this Pokémon back exactly as it is now: the value each feature the change touches has now (an Arceus
     * goes back to its own type, a Castform to the weather it was in, not to the data file's default), and its forced
     * aspects. Features it doesn't have yet go back the data file's way.
     */
    private fun wayBack(pokemon: Pokemon, stone: Stone): List<String> {
        val restored = ArrayList<String>()
        val keys = HashSet<String>()
        for (p in stone.apply) {
            if (p.startsWith(ADD) || p.startsWith(REMOVE)) continue
            val key = p.substringBefore('=', "").trim()
            if (key.isEmpty() || key.contains(' ')) continue
            when (val f = pokemon.features.firstOrNull { it.name.equals(key, true) }) {
                is StringSpeciesFeature -> { restored += "$key=${f.value}"; keys += key.lowercase() }
                is FlagSpeciesFeature -> { restored += "$key=${f.enabled}"; keys += key.lowercase() }
                else -> {}
            }
        }
        val fromFile = stone.revert.filter { it.substringBefore('=', "").trim().lowercase() !in keys }
        return fromFile + restored + (FORCED + pokemon.forcedAspects.joinToString(","))
    }

    /** Called when a resident attacks during a play-fight. */
    fun maybeMega(entity: PokemonEntity, s: Sanctuary? = null) {
        // (the server's settings, and what the valley's owner turned off)
        val megas = SanctuaryConfig.megaEnabled.get() && s?.on("mega") != false
        val forms = SanctuaryConfig.formsEnabled.get() && s?.on("forms") != false
        if (!(megas || forms)) return
        // (without Mega Showdown, only species with Mega or Primal forms of their own can change)
        if (!megaShowdownLoaded && (!megas || ownForms(entity.pokemon).isEmpty())) return
        val level = entity.level() as? ServerLevel ?: return
        val pokemon = entity.pokemon
        val now = level.gameTime
        if (isChanged(pokemon)) return
        // one roll per play-fight
        val last = lastRoll[pokemon.uuid]
        if (last != null && now - last < 20L * 60) return
        lastRoll[pokemon.uuid] = now
        if (level.random.nextDouble() >= SanctuaryConfig.megaChance.get()) return
        val stone = stoneFor(level.server, pokemon, level.random, megas, forms) ?: return
        val min = SanctuaryConfig.megaMinSeconds.get()
        val max = SanctuaryConfig.megaMaxSeconds.get().coerceAtLeast(min)
        val seconds = min + level.random.nextInt(max - min + 1)
        val before = pokemon.aspects.toSet()
        val formBefore = pokemon.form.name
        val back = wayBack(pokemon, stone)
        applyAll(entity, stone.apply)
        // nothing changed (it was in that form already): no show
        if (pokemon.aspects.toSet() == before && pokemon.form.name == formBefore) return
        val until = now + seconds * 20L
        active[pokemon.uuid] = Active(until, back, entity)
        // remembered on the Pokémon too (with when it ends), so it goes back even if it's sent away, comes out
        // again as a new entity, or the server stops or crashes in between
        runCatching {
            pokemon.persistentData.putString(SAVED_REVERT, back.joinToString("\n"))
            pokemon.persistentData.putLong(SAVED_UNTIL, until)
            pokemon.persistentData.putString(SAVED_FORM, formBefore)
            pokemon.persistentData.putString(SAVED_FALLBACK, stone.revert.joinToString("\n"))
        }
        runCatching {
            record()?.put(pokemon.uuid, net.minecraft.nbt.CompoundTag().also { t ->
                t.putString(SAVED_REVERT, back.joinToString("\n"))
                t.putLong(SAVED_UNTIL, until)
                t.putString(SAVED_FORM, formBefore)
                t.putString(SAVED_FALLBACK, stone.revert.joinToString("\n"))
            })
            dirty()
        }
        level.playSound(null, entity.blockPosition(), SoundEvents.BEACON_POWER_SELECT, SoundSource.NEUTRAL, 1f, 1.4f)
        level.sendParticles(ParticleTypes.END_ROD, entity.x, entity.y + entity.bbHeight * 0.6, entity.z, 40, 0.6, 0.8, 0.6, 0.08)
        level.sendParticles(ParticleTypes.FLASH, entity.x, entity.y + entity.bbHeight * 0.6, entity.z, 1, 0.0, 0.0, 0.0, 0.0)
        Effects.play(entity, Effects.CRY)
        val who = pokemon.getDisplayName(false).string
        val formName = pokemon.form.name.replace('_', ' ').replace('-', ' ').split(' ').joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } }
        s?.logEvent(when (stone.kind) {
            Kind.MEGA -> "$who Mega Evolved during a play-fight!"
            Kind.PRIMAL -> "$who underwent Primal Reversion during a play-fight!"
            Kind.FORM -> if (formName.isNotBlank() && formName != formBefore && !formName.equals("normal", true)) "$who changed into its $formName form during a play-fight!"
                else "$who changed form during a play-fight!"
        })
        s?.stat(if (stone.kind == Kind.FORM) "forms" else "megas")
    }

    /** Ends Mega Evolutions whose time is up. Called every second. */
    fun tick(now: Long) {
        if (active.isEmpty()) return
        val done = active.filter { (_, a) -> now >= a.revertAt || a.entity.isRemoved }
        for ((id, a) in done) {
            active.remove(id)
            val out = !a.entity.isRemoved
            putBack(a.entity.pokemon, if (out) a.entity else null, a.revert)
            if (out) (a.entity.level() as? ServerLevel)?.sendParticles(ParticleTypes.END_ROD, a.entity.x, a.entity.y + a.entity.bbHeight * 0.6, a.entity.z, 20, 0.5, 0.6, 0.5, 0.05)
        }
        if (lastRoll.size > 5000) lastRoll.clear()
    }

    /**
     * Every second, over the residents that are out: one in a changed form that isn't being timed (it came out
     * again as a new entity, or the server restarted) is timed again from what it remembers, or goes back now if its
     * time is up; one timed through an old entity is timed through the new one.
     */
    fun sweep(entities: Collection<PokemonEntity>, now: Long) {
        var budget = 3
        for (e in entities) {
            if (budget <= 0) return
            if (e.isRemoved) continue
            val pokemon = e.pokemon
            val a = active[pokemon.uuid]
            if (a != null) {
                if (a.entity !== e) active[pokemon.uuid] = Active(a.revertAt, a.revert, e)
                continue
            }
            val saved = saved(pokemon, SAVED_REVERT)
            if (saved.isEmpty()) {
                // a resident out in the valley as a Mega with nothing saying when it ends (left over from an older
                // version, or what it carried was lost): it can only be a leftover, so it ends now
                if (isMega(pokemon) && pokemon.uuid !in staleTried && !runCatching { e.isBattling }.getOrDefault(true)) {
                    staleTried += pokemon.uuid
                    unMega(pokemon, e); budget--
                }
                continue
            }
            val until = savedUntil(pokemon)
            if (until in (now + 1)..(now + 20L * 3600)) active[pokemon.uuid] = Active(until, saved.split('\n'), e)
            else { putBack(pokemon, e, saved.split('\n')); budget-- }
        }
    }

    /**
     * Puts the Pokémon back the way it was before its change, and makes sure of it: if it isn't in its old form
     * afterwards, the data files' own way back is tried, and a Mega or Primal that's still one is taken out of it.
     */
    private fun putBack(pokemon: Pokemon, entity: PokemonEntity?, revert: List<String>) {
        val data = runCatching { pokemon.persistentData }.getOrNull()
        val saved = saved(pokemon, SAVED_REVERT)
        applyTo(pokemon, entity, if (saved.isNotEmpty()) saved.split('\n') else revert)
        val formBefore = saved(pokemon, SAVED_FORM)
        if (formBefore.isNotEmpty() && !pokemon.form.name.equals(formBefore, true)) {
            val fallback = saved(pokemon, SAVED_FALLBACK)
            if (fallback.isNotEmpty()) applyTo(pokemon, entity, fallback.split('\n'))
        }
        if (formBefore.isNotEmpty() && !pokemon.form.name.equals(formBefore, true) && isMega(pokemon)) unMega(pokemon, entity)
        if (!pokemon.form.name.equals(formBefore, true) && formBefore.isNotEmpty()) {
            val n = (tries[pokemon.uuid] ?: 0) + 1
            // kept, and tried again next second (by the sweep or the party check), a few times
            if (n < 5) { tries[pokemon.uuid] = n; return }
            CobblemonSanctuary.LOGGER.warn("Sanctuary: {} didn't go back to its {} form (it's {})", pokemon.species.name, formBefore, pokemon.form.name)
        }
        tries.remove(pokemon.uuid)
        runCatching { for (k in listOf(SAVED_REVERT, SAVED_UNTIL, SAVED_FORM, SAVED_FALLBACK)) data?.remove(k) }
        if (record()?.remove(pokemon.uuid) != null) dirty()
    }

    /** Takes a Mega, Primal or Gigantamax out of it, whichever way it was made (Mega Showdown's features, or an aspect added by hand). */
    private fun unMega(pokemon: Pokemon, entity: PokemonEntity?) {
        val forced = pokemon.forcedAspects.filter { it.lowercase() !in MEGA_ASPECTS }.toSet()
        val props = ArrayList<String>()
        if (megaShowdownLoaded) {
            if (pokemon.features.any { it.name == "mega_evolution" }) props += "mega_evolution=none"
            if (pokemon.features.any { it.name == "reversion_state" }) props += "reversion_state=standard"
            if (pokemon.features.any { it.name == "dynamax_form" }) props += "dynamax_form=none"
        }
        props += FORCED + forced.joinToString(",")
        applyTo(pokemon, entity, props)
    }

    /** Before a resident goes back to its PC (despawn, server stop): it shouldn't stay changed. */
    fun onDespawn(entity: PokemonEntity) {
        val a = active.remove(entity.pokemon.uuid)
        val saved = saved(entity.pokemon, SAVED_REVERT).isNotEmpty()
        if (a != null || saved) putBack(entity.pokemon, null, a?.revert ?: emptyList())
    }

    /**
     * A resident coming out: if it's still changed from before (it was sent away, or the server stopped or crashed
     * while it was), it comes out normal.
     */
    fun cleanStale(pokemon: Pokemon) {
        val saved = saved(pokemon, SAVED_REVERT)
        val a = active.remove(pokemon.uuid)
        // (only ones the sanctuary changed: a Mega its trainer made or got some other way is left as it is)
        if (saved.isNotEmpty() || a != null) putBack(pokemon, null, a?.revert ?: saved.split('\n'))
    }

    /**
     * Every second, whatever the sanctuaries are doing (no player needs to be there): forms whose time is up end, and
     * a Pokémon the sanctuary changed that's now in a player's party (taken out of its PC while changed, or left
     * changed by a crash and taken out before it came out again) goes back at once. Otherwise it stayed a Mega in
     * the party, which Mega Showdown doesn't take for one in battle.
     */
    fun serverSecond(server: MinecraftServer) {
        tick(server.overworld().gameTime)
        val data = runCatching { com.rickygamer28.sanctuary.data.SanctuaryData.get(server) }.getOrNull()
        val online = HashSet<UUID>()
        for (player in server.playerList.players) {
            online += player.uuid
            val party = runCatching { com.cobblemon.mod.common.Cobblemon.storage.getParty(player) }.getOrNull() ?: continue
            val list = party.toList()
            for (pokemon in list) revertNow(pokemon)
            // a sanctuary resident that has just joined the party still a Mega (with nothing saved to undo it, from an
            // older version): out of its Mega, unless the trainer is battling
            val seen = partySeen[player.uuid]
            val fighting = runCatching { com.cobblemon.mod.common.Cobblemon.battleRegistry.getBattleByParticipatingPlayer(player) != null }.getOrDefault(true)
            if (!fighting && data != null) for (pokemon in list) {
                if (seen != null && pokemon.uuid in seen) continue
                if (!isMega(pokemon) || saved(pokemon, SAVED_REVERT).isNotEmpty()) continue
                val test = runCatching { pokemon.persistentData.getBoolean("sanctuary_test") }.getOrDefault(false)
                if (pokemon.uuid !in staleTried && (test || data.sanctuaries.values.any { pokemon.uuid in it.residents })) {
                    staleTried += pokemon.uuid
                    runCatching { unMega(pokemon, null) }
                    if (isMega(pokemon)) CobblemonSanctuary.LOGGER.warn("Sanctuary: {} in {}'s party is still in its {} form (aspects {}, features {})",
                        pokemon.species.name, player.gameProfile.name, pokemon.form.name, pokemon.aspects, pokemon.features.joinToString { it.name })
                }
            }
            // (looked at again once the battle is over)
            if (!fighting) partySeen[player.uuid] = list.map { it.uuid }.toSet()
        }
        partySeen.keys.retainAll(online)
    }

    /** Puts [pokemon] back now if the sanctuary changed it (and it isn't one of its residents out and about). */
    fun revertNow(pokemon: Pokemon) {
        val saved = saved(pokemon, SAVED_REVERT)
        val a = active[pokemon.uuid]
        if (saved.isEmpty() && a == null) return
        active.remove(pokemon.uuid)
        val entity = a?.entity?.takeIf { !it.isRemoved && it.pokemon === pokemon }
        putBack(pokemon, entity, a?.revert ?: saved.split('\n'))
    }

    /** For the self test: the changes found, by the data pack they come from. */
    fun summary(server: MinecraftServer): String {
        val list = load(server)
        val from = list.groupingBy { it.items.first().substringBefore(':') }.eachCount()
        return "${list.count { it.kind == Kind.MEGA }} megas, ${list.count { it.kind == Kind.PRIMAL }} primals, ${list.count { it.kind == Kind.FORM }} other changes; by pack $from"
    }

    /** For the self test: the species a pack's changes are for, and the change a Pokémon would take here (null: none). */
    fun speciesOf(server: MinecraftServer, pack: String): List<String> =
        load(server).filter { it.items.first().startsWith("$pack:") }.flatMap { it.species }.distinct()

    fun changeFor(server: MinecraftServer, pokemon: Pokemon): String? =
        stoneFor(server, pokemon, net.minecraft.util.RandomSource.create(1), megas = true, forms = true)?.let { "${it.kind} ${it.apply}" }

    /** For the self-test: a Pokémon changed as a play-fight would (an aspect added), then found in a party: is it put back? */
    fun selfTest(pokemon: Pokemon): String {
        val before = pokemon.aspects.toSet()
        val formBefore = pokemon.form.name
        applyTo(pokemon, null, listOf(ADD + "mega"))
        val changed = pokemon.aspects.toSet()
        pokemon.persistentData.putString(SAVED_REVERT, listOf(REMOVE + "mega", FORCED + pokemon.forcedAspects.filter { it != "mega" }.joinToString(",")).joinToString("\n"))
        pokemon.persistentData.putString(SAVED_FORM, formBefore)
        revertNow(pokemon)
        return "changed ${changed != before} (${changed - before}), back ${pokemon.aspects.toSet() == before}, saved left ${pokemon.persistentData.contains(SAVED_REVERT)}, battles watched $battleHooked"
    }

    private var battleHooked = false

    /** A battle starting: any of its Pokémon the sanctuary changed goes back first, so Mega Showdown sees it as it really is. */
    fun hookBattles() {
        if (battleHooked) return
        battleHooked = true
        runCatching {
            com.cobblemon.mod.common.api.events.CobblemonEvents.BATTLE_STARTED_PRE.subscribe(com.cobblemon.mod.common.api.Priority.HIGHEST) { e ->
                runCatching { for (actor in e.battle.actors) for (bp in actor.pokemonList) revertNow(bp.originalPokemon) }
                    .onFailure { CobblemonSanctuary.LOGGER.debug("Couldn't check a battle's Pokémon for sanctuary forms", it) }
            }
        }.onFailure { CobblemonSanctuary.LOGGER.warn("Sanctuary: couldn't watch battles for sanctuary forms", it) }
    }

    fun revertAll() {
        for ((_, a) in active) putBack(a.entity.pokemon, null, a.revert)
        active.clear()
    }
}
