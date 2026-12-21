// Compile-only stub of a Fabric API 26.1 to 26.4 host type for src/legacyapi; never packaged.
package net.fabricmc.fabric.api.entity.event.v1;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

public final class ServerEntityCombatEvents {
    private ServerEntityCombatEvents() {}

    public interface AfterKilledOtherEntity {
        void afterKilledOtherEntity(ServerLevel level, Entity entity, LivingEntity killedEntity, DamageSource source);
    }
}
