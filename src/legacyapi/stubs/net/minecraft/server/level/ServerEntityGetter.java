// Compile-only stub of a 1.21.2 to 26.3 host type for src/legacyapi; never packaged.
package net.minecraft.server.level;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.targeting.TargetingConditions;

public interface ServerEntityGetter {
    default <T extends LivingEntity> T getNearestEntity(java.util.List<? extends T> entities, TargetingConditions conditions,
            LivingEntity source, double x, double y, double z) { throw new UnsupportedOperationException(); }
    default <T extends LivingEntity> T getNearestEntity(Class<? extends T> type, TargetingConditions conditions,
            LivingEntity source, double x, double y, double z, net.minecraft.world.phys.AABB area) { throw new UnsupportedOperationException(); }
}
