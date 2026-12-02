// Compile-only stub of a 26.3 host type for src/legacyapi; never packaged.
package net.minecraft.world.entity;

public class EntityType<T extends Entity> {
    // 1.21.11 and 26.1 shape.
    public static Entity loadEntityRecursive(net.minecraft.nbt.CompoundTag tag, net.minecraft.world.level.Level level, EntitySpawnReason reason,
            EntityProcessor processor) { throw new UnsupportedOperationException(); }
    // 26.2 and 26.3 shape.
    public static Entity loadEntityRecursive(net.minecraft.nbt.CompoundTag tag, net.minecraft.world.level.Level level, EntitySpawnRequest request,
            EntityProcessor processor) { throw new UnsupportedOperationException(); }
    public net.minecraft.core.Holder.Reference<EntityType<?>> builtInRegistryHolder() { throw new UnsupportedOperationException(); }
    public static void updateCustomEntityTag(net.minecraft.world.level.Level level, LivingEntity user, Entity entity,
            net.minecraft.world.item.component.TypedEntityData<EntityType<?>> data) { throw new UnsupportedOperationException(); }
    // 1.20.5 to 1.21.8 shape.
    public static void updateCustomEntityTag(net.minecraft.world.level.Level level, net.minecraft.world.entity.player.Player player, Entity entity,
            net.minecraft.world.item.component.CustomData data) { throw new UnsupportedOperationException(); }
}
