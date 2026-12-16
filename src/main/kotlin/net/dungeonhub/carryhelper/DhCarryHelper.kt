package net.dungeonhub.carryhelper

import com.mojang.brigadier.arguments.StringArgumentType
import com.teamresourceful.resourcefulconfig.api.client.ResourcefulConfigScreen
import com.teamresourceful.resourcefulconfig.api.loader.Configurator
import kotlinx.coroutines.*
import net.dungeonhub.carryhelper.auth.AuthenticationHandler
import net.dungeonhub.carryhelper.commands.TicketCommand
import net.dungeonhub.carryhelper.config.Config
import net.dungeonhub.carryhelper.features.dungeons.DungeonsFeature
import net.dungeonhub.carryhelper.features.highlight.UserHighlighter
import net.dungeonhub.carryhelper.features.kuudra.KuudraFeature
import net.dungeonhub.carryhelper.features.overlay.TicketOverlayFeature
import net.dungeonhub.carryhelper.features.slayer.EndermanSlayerArea
import net.dungeonhub.carryhelper.features.slayer.SlayerBossFeature
import net.dungeonhub.carryhelper.logging.LogCommand
import net.dungeonhub.carryhelper.service.MojangService
import net.dungeonhub.carryhelper.service.TicketService
import net.dungeonhub.carryhelper.util.MessageUtil.sendInfo
import net.dungeonhub.carryhelper.util.MessageUtil.sendMessage
import net.dungeonhub.carryhelper.util.ScoreboardUtil
import net.fabricmc.api.ClientModInitializer
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback
import net.fabricmc.fabric.api.client.command.v2.ClientCommands
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLevelEvents
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.client.Minecraft
import net.minecraft.network.chat.Component
import org.slf4j.LoggerFactory
import java.awt.Color
import java.util.concurrent.Executors
import kotlin.time.Duration.Companion.milliseconds

object DhCarryHelper : ClientModInitializer {
    const val MOD_ID = "dh-carry-helper"

    private val logger = LoggerFactory.getLogger(DhCarryHelper::class.java)

    lateinit var version: String

    val configurator = Configurator(MOD_ID)

    val config = Config.register(configurator)

    val isDev = FabricLoader.getInstance().isDevelopmentEnvironment

    private val supervisor = SupervisorJob()
    private val dispatcher = Executors.newFixedThreadPool(1).asCoroutineDispatcher()

    private val scheduler = CoroutineScope(supervisor + dispatcher)

    override fun onInitializeClient() {
        version = FabricLoader.getInstance().getModContainer(MOD_ID)
            .map { it.metadata.version.friendlyString }
            .orElse("unknown")!!

        ClientCommandRegistrationCallback.EVENT.register { dispatcher, _ ->
            dispatcher.register(
                ClientCommands.literal("carry-helper")
                    .then(
                        ClientCommands.literal("debug")
                            .then(
                                ClientCommands.literal("currentarea").executes {
                                    Minecraft.getInstance().sendMessage(Component.literal("[CH] Current area: ${EndermanSlayerArea.getArea()?.name ?: "None found"}"))
                                    ScoreboardUtil.getAreaLine()?.let { logger.sendInfo(it) }
                                    return@executes 1
                                }
                            )
                            .then(
                                ClientCommands.literal("neararmorstands").executes {
                                    val player = Minecraft.getInstance().player ?: return@executes 1

                                    val allVisibleEntities = SlayerBossFeature.getVisibleEntities().filter { it.distanceTo(player) < 20 }

                                    Minecraft.getInstance().sendMessage(Component.literal("[CH] Armor Stands of ${allVisibleEntities.size} near entities sent to your game log."))
                                    logger.info("[CH] Armor Stands of ${allVisibleEntities.size} near entities:")

                                    for(entity in allVisibleEntities) {
                                        logger.info("[CH]")
                                        logger.info("[CH] ${entity.name.string}(${entity.type.description.string}) distance: ${entity.distanceTo(player)}")

                                        val armorStands = SlayerBossFeature.getEntityArmorStands(entity)

                                        for(armorStand in armorStands) {
                                            logger.info("[CH] " + armorStand.name.string)
                                        }
                                    }

                                    return@executes 1
                                }
                            ).then(
                                ClientCommands.literal("nearslayers").executes {
                                    val slayerBosses = SlayerBossFeature.getSlayerBosses()

                                    Minecraft.getInstance().sendMessage(
                                        Component.literal("[CH] Near Slayer Bosses: ${slayerBosses.size} (full list in game log)")
                                    )

                                    logger.info("[CH] ${slayerBosses.size} near Slayer Bosses:")

                                    for(slayerBoss in slayerBosses) {
                                        logger.info("[CH]")
                                        logger.info("[CH] ${slayerBoss.slayerBossType} (in ${slayerBoss.area}) by ${slayerBoss.spawner} ${slayerBoss.entity.type.description.string}")

                                        val armorStands = SlayerBossFeature.getEntityArmorStands(slayerBoss.entity)

                                        for(armorStand in armorStands) {
                                            logger.info("[CH] " + armorStand.name.string)
                                        }
                                    }

                                    return@executes 1
                                }
                            ).then(
                                ClientCommands.literal("togglehighlight").then(
                                    ClientCommands.argument("name", StringArgumentType.word()).executes {
                                        val name = StringArgumentType.getString(it, "name")

                                        if(UserHighlighter.highlightedUsers.containsKey(name)) {
                                            UserHighlighter.highlightedUsers.remove(name)
                                        } else {
                                            UserHighlighter.highlightedUsers[name] = Color.RED.rgb
                                        }

                                        return@executes 1
                                    }
                                )
                            ).executes {
                                return@executes 0
                            }
                    )
                    .executes {
                        Minecraft.getInstance().schedule {
                            Minecraft.getInstance().gui.setScreen(ResourcefulConfigScreen.getFactory(MOD_ID).apply(null))
                        }
                        return@executes 1
                    }
            )
        }

        ClientCommandRegistrationCallback.EVENT.register { dispatcher, _ ->
            dispatcher.register(
                ClientCommands.literal("carrylog")
                    .executes(LogCommand::executeLogCommand)
            )
        }

        ClientCommandRegistrationCallback.EVENT.register { dispatcher, _ ->
            dispatcher.register(
                ClientCommands.literal("clog")
                    .executes(LogCommand::executeLogCommand)
            )
        }

        ClientCommandRegistrationCallback.EVENT.register { dispatcher, _ ->
            dispatcher.register(
                ClientCommands.literal("tickets")
                    .then(
                        ClientCommands.literal("refresh")
                            .executes(TicketCommand::executeRefresh)
                    )
                    .executes(TicketCommand::executeRefresh)
            )
        }

        ClientLevelEvents.AFTER_CLIENT_LEVEL_CHANGE.register { _, _ ->
            scheduler.launch {
                AuthenticationHandler.setup()
                while(!AuthenticationHandler.isValid()) {
                    delay(100.milliseconds)
                }
                TicketService.initialize()
            }
        }

        ClientLifecycleEvents.CLIENT_STOPPING.register {
            shutdown()
            TicketService.shutdown()
            AuthenticationHandler.shutdown()
            MojangService.shutdown()
            SlayerBossFeature.shutdown()
            KuudraFeature.shutdown()
            DungeonsFeature.shutdown()
            Config.shutdown()
        }

        ClientTickEvents.END_CLIENT_TICK.register {
            SlayerBossFeature.onTick()
        }

        SlayerBossFeature.initialize()
        KuudraFeature.initialize()
        TicketOverlayFeature.init()
        UserHighlighter.initialize()
    }

    private fun shutdown() {
        supervisor.cancel()
        dispatcher.close()
    }
}
