package net.dungeonhub.carryhelper.features.slayer

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import net.dungeonhub.carryhelper.auth.AuthenticationHandler
import net.dungeonhub.carryhelper.features.slayer.SlayerBoss.Companion.findSlayerType
import net.dungeonhub.carryhelper.service.MojangService
import net.dungeonhub.carryhelper.service.TicketService
import net.dungeonhub.carryhelper.util.MessageUtil.sendInfo
import net.dungeonhub.carryhelper.util.MessageUtil.sendDevInfo
import net.dungeonhub.carryhelper.util.MessageUtil.sendDevError
import net.dungeonhub.connection.QueueConnection
import net.dungeonhub.enums.IngameCarryType
import net.dungeonhub.model.carry_queue.IngameQueueCreationModel
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.Style
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.phys.EntityHitResult
import net.minecraft.world.phys.HitResult
import org.slf4j.LoggerFactory
import java.util.concurrent.Executors
import kotlin.time.Duration.Companion.seconds

object SlayerBossFeature {
    private val logger = LoggerFactory.getLogger(SlayerBossFeature::class.java)

    private var currentWorld: ClientLevel? = null
    private var slayerBosses = mutableSetOf<SlayerBoss>()

    private val supervisor = SupervisorJob()
    private val dispatcher = Executors.newFixedThreadPool(2).asCoroutineDispatcher()

    private val scheduler = CoroutineScope(supervisor + dispatcher)

    fun initialize() {
        scheduler.launch {
            while(isActive) {
                delay(1.seconds)
                // World entities and slayerBosses must only be accessed on the client thread
                Minecraft.getInstance().execute { refreshSlayerBosses() }
            }
        }
    }

    fun shutdown() {
        supervisor.cancel()
        dispatcher.close()
    }

    fun handleLeftClick(hitResult: HitResult) {
        if(hitResult.type == HitResult.Type.ENTITY) {
            handleHitEntity((hitResult as EntityHitResult).entity)
        }
    }

    // TODO is this still needed?
    fun handleHitEntity(entity: Entity) {
        val armorStands = getEntityArmorStands(entity)
        val bossType = findSlayerType(armorStands) ?: return

        val slayerBoss = SlayerBoss(entity, bossType, armorStands)

        val slayerSpawner = slayerBoss.spawner ?: return
    }

    fun onEntityDeath(entity: LivingEntity) {
        val relatedBoss = slayerBosses.firstOrNull { it.entity == entity } ?: return

        slayerBosses.remove(relatedBoss)
        // One last attempt in case the spawner tag appeared since the last refresh;
        // a previously found spawner is kept if the armor stands are already gone.
        relatedBoss.refresh(getEntityArmorStands(entity))
        onSlayerDeath(relatedBoss)
    }

    fun onSlayerDeath(slayerBoss: SlayerBoss) {
        logCompletedSlayerCarry(slayerBoss)
    }

    fun onSlayerSpawn(slayerBoss: SlayerBoss) {
        
    }

    fun getVisibleEntities(): List<Entity> {
        val currentWorld = currentWorld ?: return emptyList()

        return currentWorld.entitiesForRendering().filter { it !is ArmorStand }
    }

    fun getSlayerBosses(): Set<SlayerBoss> {
        return slayerBosses
    }

    fun onTick() {
        if(currentWorld != null && currentWorld != Minecraft.getInstance().level) {
            slayerBosses.clear()
            currentWorld = Minecraft.getInstance().level
            return
        } else if(currentWorld == null) {
            currentWorld = Minecraft.getInstance().level
        }

        val allVisibleEntities = getVisibleEntities()
        if(allVisibleEntities.isEmpty()) return

        val currentSlayerBosses = mutableSetOf<SlayerBoss>()

        for(entity in allVisibleEntities) {
            if(entity is LivingEntity && entity.isDeadOrDying) continue

            val armorStands = getEntityArmorStands(entity)

            val slayerBossType = findSlayerType(armorStands) ?: continue

            currentSlayerBosses.add(SlayerBoss(entity, slayerBossType, armorStands))
        }

        val area = EndermanSlayerArea.getArea()

        if(area != null) {
            currentSlayerBosses.forEach { it.area = area }
        }

        newSlayerBosses(currentSlayerBosses)
    }

    /**
     * Re-reads the armor stands of all tracked bosses, since the spawner name tag
     * may only appear some time after the boss itself was detected.
     */
    fun refreshSlayerBosses() {
        for(boss in slayerBosses) {
            boss.refresh(getEntityArmorStands(boss.entity))
        }
    }

    fun newSlayerBosses(newSlayerBosses: Set<SlayerBoss>) {
        for(boss in newSlayerBosses) {
            if(boss !in slayerBosses) {
                slayerBosses.add(boss)
                onSlayerSpawn(boss)
            }
        }
    }

    /**
     * Collects the armor stands belonging to the mob of [baseEntity].
     *
     * Related entities sit consecutively after the base entity (by ascending entity id),
     * ending in an armor stand whose custom name carries the mob's info. The stands
     * following that name tag (found via the previous consecutive-by-id logic) and all
     * armor stands within 1 block of it, ordered by distance, are included as well, since
     * they carry e.g. the spawner info. Entities and names may not be fully spawned or
     * populated yet, so this returns an empty set in that case and is meant to be called
     * repeatedly (callers retry on a later tick).
     */
    fun getEntityArmorStands(baseEntity: Entity): Set<ArmorStand> {
        val collected = mutableListOf<Entity>()
        var current: Entity = getNextEntity(baseEntity, 1) ?: return emptySet()

        // Take-while-inclusive walk over the stack: the terminating element
        // (the name-tag armor stand) is included in the collected list.
        while(true) {
            collected.add(current)

            if(current is ArmorStand && current.hasCustomName()) break
            if(current !is LivingEntity) break

            current = getNextEntity(current, 1) ?: break
        }

        val armorStand = collected.lastOrNull() as? ArmorStand

        // The name tag doesn't exist yet or its name hasn't been populated yet;
        // the caller retries on a later tick.
        if(armorStand == null || !armorStand.hasCustomName()) return emptySet()

        val foundArmorStands = mutableSetOf(armorStand)
        val world = armorStand.level()

        var nextId = armorStand.id
        while(true) {
            val next = world.getEntity(++nextId) ?: break

            if(next !is ArmorStand) break

            foundArmorStands.add(next)
        }

        world.getEntitiesOfClass(ArmorStand::class.java, armorStand.boundingBox.inflate(1.0))
            .filter { it.position().distanceToSqr(armorStand.position()) <= 1.0 }
            .sortedBy { it.position().distanceToSqr(armorStand.position()) }
            .forEach { foundArmorStands.add(it) }

        return foundArmorStands
    }

    private fun getNextEntity(entity: Entity, offset: Int): Entity? {
        return entity.level().getEntity(entity.id + offset)
    }

    fun resolveIngameCarryType(slayerBoss: SlayerBoss): IngameCarryType {
        if (slayerBoss.slayerBossType == SlayerBossType.Voidgloom3) {
            if (slayerBoss.area == EndermanSlayerArea.Sepulture) {
                return IngameCarryType.Voidgloom3Sepulture
            } else if (slayerBoss.area == EndermanSlayerArea.Bruiser) {
                return IngameCarryType.Voidgloom3Bruiser
            }
        } else if (slayerBoss.slayerBossType == SlayerBossType.Voidgloom4) {
            if (slayerBoss.area == EndermanSlayerArea.Sepulture) {
                return IngameCarryType.Voidgloom4Sepulture
            } else if (slayerBoss.area == EndermanSlayerArea.Bruiser) {
                return IngameCarryType.Voidgloom4Bruiser
            }
        }

        return slayerBoss.slayerBossType.ingameCarryType
    }

    fun logCompletedSlayerCarry(slayerBoss: SlayerBoss) {
        val spawner = slayerBoss.spawner

        val ingameCarryType = resolveIngameCarryType(slayerBoss)

        if(spawner == null) {
            logger.sendDevInfo("[CH] Slayer with no spawner has been tried to log!")
            return
        }

        logger.sendInfo("[CH] Slayer boss from $spawner was killed!")

        val claimedTickets = TicketService.getClaimedTickets() ?: return

        scheduler.launch {
            val carriedUser = MojangService.awaitPlayerUuid(spawner)

            if(carriedUser == null) {
                logger.sendDevError("[CH] Couldn't load user for slayer spawner: $spawner")
                return@launch
            }

            val ticketIds = claimedTickets.filter { carriedUser == it.user.minecraftId }.map { it.id }

            if(ticketIds.isEmpty()) {
                logger.sendDevInfo("[CH] Couldn't find a related ticket for killed slayer from $spawner!")
                return@launch
            }

            val createdQueues = QueueConnection.authenticated(AuthenticationHandler).logIngame(IngameQueueCreationModel(
                ingameCarryType,
                ticketIds
            ))

            if(createdQueues == null) {
                Minecraft.getInstance().execute {
                    Minecraft.getInstance().gui.hud.chat.addClientSystemMessage(
                        Component.literal("[CH] Unable to automatically log this carry! Please make sure that the ticket is still valid and was setup properly.").setStyle(Style.EMPTY.withColor(ChatFormatting.RED))
                    )
                }

                logger.sendDevInfo("[CH] Unable to log type ${slayerBoss.slayerBossType} for tickets $ticketIds with spawner $spawner and entity ${slayerBoss.entity}")
                return@launch
            }

            if(createdQueues.size != ticketIds.size) {
                Minecraft.getInstance().execute {
                    Minecraft.getInstance().gui.hud.chat.addClientSystemMessage(
                        Component.literal("[CH] Only ${createdQueues.size} of the following $ticketIds carries were logged! Please check the related tickets manually.").setStyle(Style.EMPTY.withColor(ChatFormatting.RED))
                    )
                }

                logger.sendDevInfo("[CH] For the ticket $ticketIds, only the following carry queues were added:${
                    createdQueues.map { "#${it.id}: ${it.amount} ${it.carryDifficulty.displayName} (${it.carryDifficulty.identifier} #${it.carryDifficulty.id}) related to ${it.relationId}" }
                }")
            } else {
                val message = Component.literal("[CH] Logged ${createdQueues.size} ${if(createdQueues.size == 1) "carry" else "carries"} for ${
                    createdQueues.map {
                        it.player.minecraftId?.let {
                            MojangService.awaitPlayerName(it)
                        } ?: "Unknown"
                    }.joinToString(", ") 
                } automatically!").setStyle(Style.EMPTY.withColor(ChatFormatting.GREEN))

                Minecraft.getInstance().execute {
                    Minecraft.getInstance().gui.hud.chat.addClientSystemMessage(message)
                }
            }
        }
    }
}