package net.dungeonhub.carryhelper.features.highlight

import net.azureaaron.renderchest.api.CustomGlowCallback
import net.azureaaron.renderchest.api.GlowConstants
import net.dungeonhub.carryhelper.config.categories.TicketCategory
import net.dungeonhub.carryhelper.service.TicketService
import net.minecraft.world.entity.player.Player
import java.awt.Color
import java.util.concurrent.ConcurrentHashMap
import kotlin.jvm.optionals.getOrNull

object UserHighlighter {
    val highlightedUsers = ConcurrentHashMap<String, Int>()

    fun initialize() {
        CustomGlowCallback.EVENT.register { entity, _ ->
            when(entity) {
                is Player -> {
                    entity.gameProfile.id?.let { uuid ->
                        if (TicketCategory.highlightUsers) {
                            TicketService.getClaimedTickets()?.filter { it.user.minecraftId == uuid }?.let {
                                if(it.isNotEmpty()) Color.RED.rgb else null
                            }
                        } else null
                    } ?: entity.profile.name().getOrNull()?.let {
                        highlightedUsers[it]
                    } ?: GlowConstants.NO_GLOW
                }
                else -> GlowConstants.NO_GLOW
            }
        }
    }
}