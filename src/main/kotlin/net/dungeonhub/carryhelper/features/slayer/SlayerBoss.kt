package net.dungeonhub.carryhelper.features.slayer

import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.decoration.ArmorStand

class SlayerBoss(
    val entity: Entity,
    val slayerBossType: SlayerBossType,
    armorStands: Set<ArmorStand>
) {
    var hasHelped = false
    var area: EndermanSlayerArea? = null

    var armorStands: Set<ArmorStand> = armorStands
        private set

    /**
     * The last known spawner of this boss. The armor stand carrying the spawner's name doesn't
     * always exist yet when the boss is first detected, so this gets refreshed periodically
     * via [refresh]. Once found, it is never reset back to null.
     */
    var spawner: String? = findSpawner(armorStands)
        private set

    fun refresh(newArmorStands: Set<ArmorStand>) {
        if (newArmorStands.isNotEmpty()) {
            armorStands = newArmorStands
        }

        findSpawner(armorStands)?.let { spawner = it }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SlayerBoss) return false
        return entity == other.entity
    }

    override fun hashCode(): Int {
        return entity.hashCode()
    }

    companion object {
        private const val SPAWNER_SUFFIX = "'s SLAYER BOSS"

        fun findSpawner(armorStands: Set<ArmorStand>): String? {
            return armorStands.firstNotNullOfOrNull { armorStand ->
                val name = armorStand.name.string
                if (name.endsWith(SPAWNER_SUFFIX)) name.substringBefore(SPAWNER_SUFFIX).trim() else null
            }
        }

        fun findSlayerType(foundArmorStands: Set<ArmorStand>): SlayerBossType? {
            for(armorStand in foundArmorStands) {
                val name = armorStand.name.string

                return findSlayerType(name) ?: continue
            }

            return null
        }

        fun findSlayerType(name: String): SlayerBossType? {
            // The format is e.g.:
            // ༕ ☠ Revenant Horror I 500❤
            // ? ☠ Voidgloom Seraph III 165.5M❤
            // ? ☠ Voidgloom Seraph IV 165.5M❤
            // ༕ ☠ Voidgloom Seraph IV 89 Hits
            if(!name.contains("❤") && !name.contains(" Hit")) {
                return null
            }

            return SlayerBossType.entries.firstOrNull {
                name.contains("${it.slayerName} ")
            }
        }
    }
}