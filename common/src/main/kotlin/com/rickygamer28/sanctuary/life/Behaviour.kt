package com.rickygamer28.sanctuary.life

import com.cobblemon.mod.common.entity.pokemon.PokemonEntity
import com.rickygamer28.sanctuary.SanctuaryConfig
import com.rickygamer28.sanctuary.data.Sanctuary
import com.rickygamer28.sanctuary.world.ZoneLayout
import com.rickygamer28.sanctuary.world.TypeLogic
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.ai.memory.MemoryModuleType

/** Keeps residents living in their biomes: staying home, roaming, commuting, flocking and meeting each other. */
object Behaviour {

    /** Used by Cobblemon's wander AI (through the tethering) to decide whether a spot is allowed. */
    /** Is the top of the column at (x, z) water? */
    fun isWater(level: ServerLevel, x: Int, z: Int): Boolean {
        val y = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, x, z) - 1
        return level.getFluidState(BlockPos(x, y, z)).`is`(net.minecraft.tags.FluidTags.WATER)
    }

    /**
     * Somewhere in the water of [zone] for a swim-only resident living there (not in the lake): its pond, a pond or
     * bog pocket in it, or any water found in it. With the pocket it's in, if any; null if there's no water there.
     */
    /**
     * How much water a swimmer needs: 0 any (a pond will do), 1 a big one (only a river's wide water), 2 a giant
     * (a Wailord: only the lake).
     */
    fun waterNeed(pokemon: com.cobblemon.mod.common.pokemon.Pokemon): Int {
        val (w, h) = com.rickygamer28.sanctuary.world.Dens.maxSizeOf(pokemon)
        return when { w > 4.5f || h > 4.5f -> 2; w > 2.2f || h > 2.5f -> 1; else -> 0 }
    }

    fun waterSpotIn(level: ServerLevel, s: Sanctuary, zone: String, random: net.minecraft.util.RandomSource, need: Int = 0): Pair<Pair<Int, Int>, ZoneLayout.Pocket?>? {
        // a giant fits nowhere but the lake
        if (need >= 2) return null
        // a river through the habitat: mostly its stretch here, now and then a swim on along it into the next habitat
        if (zone in com.rickygamer28.sanctuary.world.Rivers.zones(s)) {
            // (mostly the river: a few tries before a pond)
            repeat(4) {
                val roam = random.nextInt(6) == 0
                val spot = if (roam) com.rickygamer28.sanctuary.world.Rivers.spotAlong(s, zone, random, 40, 110)
                    else if (need >= 1 || random.nextInt(6) != 0) com.rickygamer28.sanctuary.world.Rivers.spotIn(s, zone, random) else null
                // (a big one: only where the river's wide)
                if (spot != null && need >= 1 && (com.rickygamer28.sanctuary.world.Rivers.at(s, spot.first, spot.second)?.half ?: 0.0) < 3.0) return@repeat
                if (spot != null && level.hasChunk(spot.first shr 4, spot.second shr 4) && isWater(level, spot.first, spot.second)) return spot to null
            }
        }
        // ponds and pools are too small for a big one
        if (need >= 1) return null
        val pond = com.rickygamer28.sanctuary.world.HabitatUpgrades.pondWater(s, zone)
        if (pond.isNotEmpty() && random.nextInt(3) != 0) {
            val p = BlockPos.of(pond[random.nextInt(pond.size)])
            if (level.hasChunk(p.x shr 4, p.z shr 4) && isWater(level, p.x, p.z)) return (p.x to p.z) to null
        }
        val pools = ZoneLayout.pockets(s).filter { it.host == zone && (it.zone == "water" || it.zone == "poison") && it.live(s) }
        if (pools.isNotEmpty()) repeat(4) {
            val p = pools[random.nextInt(pools.size)]
            val ang = random.nextDouble() * 2 * Math.PI
            val d = Math.sqrt(random.nextDouble()) * p.r * 0.6
            val x = (p.x + Math.cos(ang) * d).toInt()
            val z = (p.z + Math.sin(ang) * d).toInt()
            if (level.hasChunk(x shr 4, z shr 4) && isWater(level, x, z)) return (x to z) to p
        }
        repeat(16) {
            val (x, z) = ZoneLayout.randomPoint(s, zone, random, front = false) ?: return@repeat
            if (level.hasChunk(x shr 4, z shr 4) && isWater(level, x, z)) return (x to z) to null
        }
        if (pond.isNotEmpty()) {
            val p = BlockPos.of(pond[random.nextInt(pond.size)])
            if (level.hasChunk(p.x shr 4, p.z shr 4) && isWater(level, p.x, p.z)) return (p.x to p.z) to null
        }
        return null
    }

    private fun wet(level: net.minecraft.world.level.Level, pos: BlockPos) =
        level.getFluidState(pos).`is`(net.minecraft.tags.FluidTags.WATER) || level.getFluidState(pos.below()).`is`(net.minecraft.tags.FluidTags.WATER)

    fun canRoam(s: Sanctuary, rt: SanctuaryRuntime, r: LiveResident, pos: BlockPos): Boolean {
        if (r.swimmer) return wet(r.entity.level(), pos) && ZoneLayout.locate(s, pos.x, pos.z) != null
        val hit = ZoneLayout.locate(s, pos.x, pos.z) ?: return false
        val now = r.entity.level().gameTime
        val home = r.home
        if (now < rt.gatherUntil) return hit.zone == ZoneLayout.HUB || hit.zone == home
        if (home == null || r.migrating) return true
        if (r.visitZone != null && now < r.visitUntil) return hit.zone == home || hit.zone == ZoneLayout.HUB || hit.zone == r.visitZone
        // living in the caves: anywhere in them, and out in their own habitat like the others
        if (r.cave && com.rickygamer28.sanctuary.world.Caves.inside(s, pos)) return true
        // living in a pocket: around the pocket
        val pocket = r.pocket
        if (pocket != null) return ZoneLayout.distance(pos.x, pos.z, pocket.x, pocket.z) <= pocket.r + 9
        if (hit.zone == home) return true
        // a little way over the border, so Pokémon from both sides mix there
        if (hit.neighbour == home && hit.edgeDistance < SanctuaryConfig.borderReach.get()) return true
        val second = r.second
        // dual types like to hang around the shared border with their second biome
        if (second != null && hit.zone == second && hit.neighbour == home && hit.edgeDistance < 12) return true
        // Normal dual types: the hub and the inner edge of their other biome
        if (home == ZoneLayout.HUB && second != null && hit.zone == second && hit.dist < s.size.hubRadius + 14) return true
        if (second == ZoneLayout.HUB && hit.zone == ZoneLayout.HUB) return true
        return false
    }

    fun tickSecond(level: ServerLevel, s: Sanctuary, rt: SanctuaryRuntime, now: Long) {
        val random = level.random
        val residents = rt.live.values.toList()
        // where the players are (once a second, not once per resident)
        val seers = level.players().map { it.x to it.z }
        fun seen(x: Double, z: Double) = seers.any { (px, pz) -> (x - px) * (x - px) + (z - pz) * (z - pz) < 48.0 * 48.0 }

        for (r in residents) {
            val e = r.entity
            if (e.isRemoved) continue
            // (someone's riding it: it goes where they take it)
            if (e.isVehicle) continue
            if (r.leaving) { Leaving.tick(level, s, rt, r, now); continue }
            if (Greeting.follow(level, s, rt, r, now)) continue
            if (r.swimmer) { swim(level, s, rt, r, now); continue }
            if (PropVisits.tickActivity(level, s, rt, r, now)) continue
            if (now < r.busyUntil) continue
            if (Routines.tick(level, s, rt, r, now)) continue

            // Cobblemon lets some Pokémon hunt each other; in the sanctuary that becomes play-fighting
            val target = e.brain.getMemory(MemoryModuleType.ATTACK_TARGET).orElse(null)
            if (target is PokemonEntity) {
                e.brain.eraseMemory(MemoryModuleType.ATTACK_TARGET)
                val other = rt.live[target.pokemon.uuid]
                if (other != null && now >= other.busyUntil && !com.rickygamer28.sanctuary.compat.ShadowedHearts.keepsApart(s, r.pokemon) && !com.rickygamer28.sanctuary.compat.ShadowedHearts.keepsApart(s, other.pokemon)) { Scenes.start(level, s, rt, r, other, Scenes.Kind.PLAY_FIGHT, now); continue }
            }

            // on a long walk: the next leg
            if (Residents.continueLongWalk(e)) continue

            // follow waypoints (commutes go through the hub)
            if (r.waypoints.isNotEmpty()) {
                val wp = r.waypoints.first()
                if (e.blockPosition().distManhattan(wp) < 6 || random.nextInt(40) == 0) {
                    r.waypoints.removeFirst()
                    r.waypoints.firstOrNull()?.let { Residents.walkTo(e, it, 0.45f, 2) }
                } else if (!e.brain.hasMemoryValue(MemoryModuleType.WALK_TARGET)) {
                    Residents.walkTo(e, wp, 0.45f, 2)
                }
                continue
            }

            // visits end
            if (r.visitZone != null && now >= r.visitUntil) {
                val was = r.visitZone!!
                r.visitZone = null
                goHome(level, s, r, viaHub = r.pocket == null && r.home != null && !ZoneLayout.areNeighbours(s, r.home!!, was))
                continue
            }
            if (r.migrating && now >= r.migrateUntil) {
                r.migrating = false
                goHome(level, s, r, viaHub = false)
                continue
            }

            // stray outside where it belongs: walk back
            if (!canRoam(s, rt, r, e.blockPosition())) {
                if (now - r.lastLeash > 100 || !e.brain.hasMemoryValue(MemoryModuleType.WALK_TARGET)) {
                    r.lastLeash = now
                    if (now < rt.gatherUntil) walkToZone(level, s, r, ZoneLayout.HUB) else goHome(level, s, r, viaHub = false)
                }
                continue
            }

            if (Residents.isSleeping(e)) continue
            if (PropVisits.shyness(level, s, rt, r, now)) continue
            // away from the players, residents pick somewhere new to walk half as often (finding a way there is the
            // costly part); everything they do together (play-fights, meetings, flocks, routines) goes on as usual
            if (!seen(e.x, e.z) && random.nextInt(2) == 0) continue

            // wander off for a while: into a neighbouring habitat or out over the meadows and routes
            if (wander(level, s, r, now)) continue

            // explore the whole biome now and then, not just the area around the spawn point (often towards its edges)
            // a companion that follows its friend doesn't wander off on its own
            if (Bonds.follows(r)) continue
            if (random.nextInt((45 / r.personality.explore).toInt().coerceAtLeast(12)) == 0 && !e.brain.hasMemoryValue(MemoryModuleType.WALK_TARGET)) {
                val visit = r.visitZone
                when {
                    visit != null -> walkToZone(level, s, r, visit)
                    r.cave -> walkInCave(level, s, r)
                    r.pocket != null -> walkInPocket(level, r)
                    SanctuaryConfig.borderReach.get() > 0 && random.nextInt(3) == 0 ->
                        ZoneLayout.borderPoint(s, r.home ?: ZoneLayout.HUB, random)?.let { Residents.walkTo(e, Residents.surface(level, it.first, it.second), 0.4f, 2) }
                    else -> walkToZone(level, s, r, r.home ?: ZoneLayout.HUB)
                }
                continue
            }

            // dual types whose biomes don't touch commute through the hub
            val home = r.home
            val second = r.second
            if (home != null && second != null && second in s.unlocked && !ZoneLayout.areNeighbours(s, home, second) && random.nextInt(900) == 0) {
                r.visitZone = second
                r.visitUntil = now + 20L * (60 + random.nextInt(60))
                commute(level, s, r, second)
                s.logEvent("${r.name} went to visit the ${Residents.zoneName(second)}.")
                continue
            }
        }

        flocks(level, s, rt, now)
        avoidRivals(s, rt, now)
        Scenes.findMeetings(level, s, rt, now)
    }

    /** Water-only residents: swim around the lakes, and never stay stranded on land. */
    private fun swim(level: ServerLevel, s: Sanctuary, rt: SanctuaryRuntime, r: LiveResident, now: Long) {
        val e = r.entity
        r.visitZone = null
        r.waypoints.clear()
        if (e.isInWater || wet(level, e.blockPosition())) {
            r.strandedSince = 0L
            if (level.random.nextInt(40) == 0 && !e.brain.hasMemoryValue(net.minecraft.world.entity.ai.memory.MemoryModuleType.WALK_TARGET)) swimSomewhere(level, s, r)
            return
        }
        if (r.strandedSince == 0L) r.strandedSince = now
        // on land: head for the water; if it can't get there soon, it goes back to resting (and comes out in the water)
        val watched = level.players().any { it.distanceToSqr(e) < 32.0 * 32.0 }
        val tooLong = now - r.strandedSince > 20L * (if (watched) 60 else 8)
        if (tooLong) Residents.despawn(rt, r) else if ((now - r.strandedSince) % 60L < 20L) swimSomewhere(level, s, r, near = true)
    }

    private fun swimSomewhere(level: ServerLevel, s: Sanctuary, r: LiveResident, near: Boolean = false) {
        val random = level.random
        repeat(12) {
            val p = r.pocket
            val pt = when {
                near -> (r.entity.blockX + random.nextInt(25) - 12) to (r.entity.blockZ + random.nextInt(25) - 12)
                p != null -> (p.x + random.nextInt(p.r * 2 + 1) - p.r) to (p.z + random.nextInt(p.r * 2 + 1) - p.r)
                // a swimmer of another type keeps to its own habitat's water (the lake only while there's none)
                !TypeLogic.livesInLake(r.pokemon, r.home) && "water" !in s.unlocked || !TypeLogic.livesInLake(r.pokemon, r.home) && random.nextInt(8) != 0 ->
                    waterSpotIn(level, s, r.home!!, random, waterNeed(r.pokemon))?.first ?: ZoneLayout.randomPoint(s, "water", random) ?: return@repeat
                // the lake's swimmers: mostly the lake, now and then a way up one of the rivers (not the giants)
                random.nextInt(7) == 0 && waterNeed(r.pokemon) < 2 -> com.rickygamer28.sanctuary.world.Rivers.spotUpstream(s, random) ?: ZoneLayout.randomPoint(s, "water", random) ?: return@repeat
                else -> ZoneLayout.randomPoint(s, "water", random) ?: return@repeat
            }
            if (!level.hasChunk(pt.first shr 4, pt.second shr 4) || !isWater(level, pt.first, pt.second)) return@repeat
            Residents.walkTo(r.entity, Residents.surface(level, pt.first, pt.second).below(), 0.5f, 2)
            return
        }
    }

    /**
     * Now and then a resident wanders off: over into a neighbouring habitat, or out along the meadows and routes,
     * and comes home after a minute or two. About [SanctuaryConfig.wanderShare] of them are out at any time.
     */
    private fun wander(level: ServerLevel, s: Sanctuary, r: LiveResident, now: Long): Boolean {
        val share = SanctuaryConfig.wanderShare.get()
        val home = r.home ?: return false
        if (share <= 0 || r.cave || r.visitZone != null || r.migrating || r.followParents != null || Routines.isNight(level)) return false
        // out for ~90 s on average; leave often enough that about `share` of them are out
        val perSecond = share / (1 - share) / 90.0 * r.personality.explore
        if (level.random.nextDouble() >= perSecond) return false
        val neighbours = s.unlocked.filter { it != home && it != ZoneLayout.HUB && it in s.habitats && ZoneLayout.areNeighbours(s, home, it) }
        val dest = if (neighbours.isNotEmpty() && (home == ZoneLayout.HUB || level.random.nextInt(100) < 55)) neighbours.random() else ZoneLayout.HUB
        if (dest == home) return false
        // somewhere in it close to where the resident is now, so it walks over rather than across the whole region
        val here = r.entity.blockX to r.entity.blockZ
        val pt = (0 until 6).mapNotNull { ZoneLayout.randomPoint(s, dest, level.random) }
            .minByOrNull { ZoneLayout.distance(it.first, it.second, here.first, here.second) } ?: return false
        r.visitZone = dest
        r.visitUntil = now + 20L * (60 + level.random.nextInt(60))
        Residents.walkTo(r.entity, Residents.surface(level, pt.first, pt.second), 0.4f, 2)
        return true
    }

    /** Somewhere in the resident's pocket. */
    private fun walkInPocket(level: ServerLevel, r: LiveResident) {
        val p = r.pocket ?: return
        val ang = level.random.nextDouble() * 2 * Math.PI
        val d = Math.sqrt(level.random.nextDouble()) * (p.r + 4)
        val x = (p.x + Math.cos(ang) * d).toInt()
        val z = (p.z + Math.sin(ang) * d).toInt()
        if (!level.hasChunk(x shr 4, z shr 4)) return
        Residents.walkTo(r.entity, Residents.surface(level, x, z), 0.4f, 2)
    }

    /**
     * Somewhere on the cave floor: mostly in its own mountain's part of the caves, now and then off along the
     * tunnels to another part, and sometimes out into its habitat for a look around.
     */
    private fun walkInCave(level: ServerLevel, s: Sanctuary, r: LiveResident) {
        val roll = level.random.nextInt(10)
        if (roll == 0 && r.home != null) { walkToZone(level, s, r, r.home!!); return }
        val p = com.rickygamer28.sanctuary.world.Caves.randomFloor(s, level.random, if (roll == 1) null else r.home) ?: return
        if (!level.hasChunk(p.x shr 4, p.z shr 4)) return
        Residents.walkTo(r.entity, p, 0.4f, 2)
    }

    fun goHome(level: ServerLevel, s: Sanctuary, r: LiveResident, viaHub: Boolean) {
        if (r.cave) { walkInCave(level, s, r); return }
        if (r.pocket != null) { walkInPocket(level, r); return }
        val home = r.home ?: return
        if (viaHub) commute(level, s, r, home) else walkToZone(level, s, r, home)
    }

    fun walkToZone(level: ServerLevel, s: Sanctuary, r: LiveResident, zone: String, speed: Float = 0.4f) {
        val pt = ZoneLayout.randomPoint(s, zone, level.random) ?: return
        val pos = Residents.surface(level, pt.first, pt.second)
        val target = if (r.migrating && r.entity.canFly()) pos.above(10) else pos
        Residents.walkTo(r.entity, target, speed, 2)
    }

    /** Walk through the hub to another biome. */
    fun commute(level: ServerLevel, s: Sanctuary, r: LiveResident, zone: String) {
        r.waypoints.clear()
        ZoneLayout.randomPoint(s, ZoneLayout.HUB, level.random)?.let { r.waypoints += Residents.surface(level, it.first, it.second) }
        ZoneLayout.randomPoint(s, zone, level.random)?.let { r.waypoints += Residents.surface(level, it.first, it.second) }
        r.waypoints.firstOrNull()?.let { Residents.walkTo(r.entity, it, 0.45f, 2) }
    }

    /** Flying types sometimes take off together and fly out over other biomes, then come home. */
    private fun flocks(level: ServerLevel, s: Sanctuary, rt: SanctuaryRuntime, now: Long) {
        val random = level.random
        if (Routines.isNight(level)) return // flocks rest at night
        val byZone = rt.live.values.filter {
            it.flyer && !it.migrating && !it.swimmer && !it.napping && it.napSpot == null && it.snackSpot == null && it.propSpot == null &&
                it.dozeUntil == 0L && now >= it.busyUntil && it.home != null
        }.groupBy { it.home!! }
        for ((zone, flock) in byZone) {
            if (random.nextInt(if (flock.size >= 2) 400 else 1200) != 0) continue
            val destinations = s.unlocked.filter { it != zone }
            if (destinations.isEmpty()) continue
            val dest = destinations.random()
            val pt = ZoneLayout.randomPoint(s, dest, random) ?: continue
            val centre = Residents.surface(level, pt.first, pt.second).above(12)
            val until = now + 20L * (40 + random.nextInt(40))
            for (r in flock) {
                r.migrating = true
                r.migrateUntil = until
                if (r.entity.canFly()) runCatching { r.entity.setFlying(true) }
                Residents.walkTo(r.entity, centre.offset(random.nextInt(7) - 3, random.nextInt(3), random.nextInt(7) - 3), 0.6f, 3)
            }
            val names = flock.take(3).joinToString(", ") { it.name } + if (flock.size > 3) " and friends" else ""
            s.logEvent("$names flew out over the ${Residents.zoneName(dest)}.")
        }
        // keep migrating flocks circling over their destination
        for (r in rt.live.values) {
            if (!r.migrating || now >= r.migrateUntil) continue
            if (!r.entity.brain.hasMemoryValue(MemoryModuleType.WALK_TARGET) && random.nextInt(4) == 0) {
                val p = r.entity.blockPosition()
                Residents.walkTo(r.entity, p.offset(random.nextInt(17) - 8, random.nextInt(5) - 2, random.nextInt(17) - 8), 0.5f, 3)
            }
        }
    }

    /** Pokémon that really dislike each other keep their distance. */
    private fun avoidRivals(s: Sanctuary, rt: SanctuaryRuntime, now: Long) {
        val list = rt.live.values.filter { now >= it.busyUntil && !it.napping && !it.swimmer }
        for (i in list.indices) for (j in i + 1 until list.size) {
            val a = list[i]
            val b = list[j]
            if (a.entity.distanceToSqr(b.entity) > 36.0) continue
            if (s.relation(a.pokemonId, b.pokemonId) > -60) continue
            val mover = if (a.entity.random.nextBoolean()) a else b
            val other = if (mover === a) b else a
            val away = mover.entity.position().subtract(other.entity.position()).normalize().scale(8.0)
            Residents.walkTo(mover.entity, BlockPos.containing(mover.entity.position().add(away)), 0.5f, 2)
        }
    }

    @Suppress("unused")
    private fun friendshipRate() = SanctuaryConfig.friendshipRate.get()
}
