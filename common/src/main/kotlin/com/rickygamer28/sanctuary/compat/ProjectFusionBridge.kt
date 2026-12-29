package com.rickygamer28.sanctuary.compat

import com.cobblemon.mod.common.api.pokemon.evolution.Evolution
import com.cobblemon.mod.common.pokemon.Pokemon
import com.rickygamer28.sanctuary.CobblemonSanctuary
import java.lang.reflect.Method

/**
 * Cobblemon Project Fusion: a fusion is its body's species with the other Pokémon kept inside it, and a combined
 * form (the fused types, moves and evolutions). Its own API (FusionApi) is used for what has to know that: which
 * Pokémon is the body, and evolving (a head's evolution changes the head, not the body). Read by reflection, so
 * nothing is needed when the mod isn't there; if a version doesn't fit, the sanctuary does as it would without it.
 */
object ProjectFusionBridge {
    private const val API = "com.bigdadguys.projectfusion.api.FusionApi"

    private class Api(c: Class<*>) {
        val isFusion: Method = c.getMethod("isFusion", Pokemon::class.java)
        val body: Method = c.getMethod("body", Pokemon::class.java)
        val head: Method = c.getMethod("head", Pokemon::class.java)
        val evolutions: Method = c.getMethod("evolutions", Pokemon::class.java)
        val choice: Class<*> = Class.forName("$API\$EvolutionChoice", true, c.classLoader)
        val evolve: Method = c.getMethod("evolve", Pokemon::class.java, choice)
        val original: Method = choice.getMethod("original")
        val fusionEvolution: Method = choice.getMethod("fusionEvolution")
        val isBody: Method = choice.getMethod("body")
        val name: Method = choice.getMethod("name")
        val species: Method = choice.getMethod("species")
        val options: Class<*> = Class.forName("$API\$Options", true, c.classLoader)
        val fuse: Method = c.getMethod("fuse", Pokemon::class.java, Pokemon::class.java, options)
    }

    private val api: Api? by lazy {
        try {
            Api(Class.forName(API))
        } catch (_: ClassNotFoundException) {
            null
        } catch (e: Throwable) {
            CobblemonSanctuary.LOGGER.warn("Project Fusion is here, but not a version the sanctuary knows: {}", e.toString())
            null
        }
    }
    @Volatile private var broken = false

    val present: Boolean get() = api != null

    private inline fun <T> call(fallback: T, f: (Api) -> T): T {
        val a = api ?: return fallback
        if (broken) return fallback
        return try { f(a) } catch (e: java.lang.reflect.InvocationTargetException) {
            // Project Fusion itself said no for this one Pokémon: just this call fails
            CobblemonSanctuary.LOGGER.debug("Project Fusion: {}", e.targetException.toString())
            fallback
        } catch (e: Throwable) {
            broken = true
            CobblemonSanctuary.LOGGER.warn("Project Fusion's API didn't answer as expected (the sanctuary goes on without it): {}", e.toString())
            fallback
        }
    }

    fun isFusion(p: Pokemon): Boolean = call(false) { it.isFusion.invoke(null, p) as Boolean }

    /** The body as a Pokémon of its own (a copy), or null if this isn't a fusion. */
    fun body(p: Pokemon): Pokemon? = if (!isFusion(p)) null else call(null) { it.body.invoke(null, p) as? Pokemon }

    fun head(p: Pokemon): Pokemon? = if (!isFusion(p)) null else call(null) { it.head.invoke(null, p) as? Pokemon }

    /**
     * Evolves a fusion the way Project Fusion does, if [evo] is one of its evolutions (the body's or the head's).
     * true: evolved; false: it couldn't; null: not a fusion (or not one of its evolutions), so evolve it as usual.
     */
    fun evolve(p: Pokemon, evo: Evolution): Boolean? {
        if (!isFusion(p)) return null
        return call<Boolean?>(null) { a ->
            val choices = a.evolutions.invoke(null, p) as List<*>
            val c = choices.firstOrNull { it != null && (a.original.invoke(it) === evo || a.fusionEvolution.invoke(it) === evo) }
                ?: choices.firstOrNull { it != null && (a.original.invoke(it) as? Evolution)?.id == evo.id }
                ?: return@call null
            try { a.evolve.invoke(null, p, c) as Boolean } catch (e: java.lang.reflect.InvocationTargetException) {
                CobblemonSanctuary.LOGGER.warn("Project Fusion couldn't evolve {}: {}", p.species.name, e.targetException.toString())
                false
            }
        }
    }

    /** What a fusion's evolution turns it into, by name ("Charmeleon", or the new fusion's name); null: not a fusion's. */
    fun evolutionName(p: Pokemon, evo: Evolution): String? {
        if (!present || !evo.id.startsWith("projectfusion_") || !isFusion(p)) return null
        return call(null) { a ->
            val choices = a.evolutions.invoke(null, p) as List<*>
            val c = choices.firstOrNull { it != null && (a.fusionEvolution.invoke(it) === evo || a.original.invoke(it) === evo) } ?: return@call null
            (a.name.invoke(c) as? String)?.takeIf { it.isNotBlank() } ?: (a.species.invoke(c) as? com.cobblemon.mod.common.pokemon.Species)?.name
        }
    }

    /** For the self test: the evolutions Project Fusion offers ("body:<id>" or "head:<id>"). */
    fun evolutionNames(p: Pokemon): List<String> = call(emptyList()) { a ->
        (a.evolutions.invoke(null, p) as List<*>).filterNotNull().map {
            (if (a.isBody.invoke(it) as Boolean) "body:" else "head:") + ((a.original.invoke(it) as? Evolution)?.id ?: "?")
        }
    }

    /** Project Fusion's own "wild fusions" switch (its config), read once: wild visitors follow it. */
    fun wildFusionsOn(server: net.minecraft.server.MinecraftServer): Boolean {
        if (!present) return false
        wild?.let { return it }
        val on = runCatching {
            val f = server.serverDirectory.resolve("config").resolve("cobblemon_project_fusion.json").toFile()
            if (!f.isFile) true
            else com.google.gson.JsonParser.parseString(f.readText()).asJsonObject.getAsJsonObject("wildFusions")?.get("enabled")?.asBoolean ?: true
        }.getOrDefault(true)
        wild = on
        return on
    }
    @Volatile private var wild: Boolean? = null

    /** [body] and [head] fused, with Project Fusion's default choices (null: they couldn't be). */
    fun fuse(body: Pokemon, head: Pokemon): Pokemon? = call(null) { a ->
        a.fuse.invoke(null, body, head, a.options.getConstructor().newInstance()) as? Pokemon
    }
}
