// Compile-only stub of a 26.3 host type for src/legacyapi; never packaged.
package net.minecraft.world.entity;

public class EntityType<T extends Entity> implements net.minecraft.world.flag.FeatureElement {
    // 26.3 and newer.
    public EntityType(EntityFactory<T> factory, MobCategory category, boolean serialize, boolean summon, boolean fireImmune,
            boolean canSpawnFarFromPlayer, net.minecraft.tags.TagKey<net.minecraft.world.level.block.Block> immuneTo,
            EntityDimensions dimensions, float spawnDimensionsScale, int clientTrackingRange, int updateInterval, String descriptionId,
            java.util.Optional<net.minecraft.resources.ResourceKey<net.minecraft.world.level.storage.loot.LootTable>> lootTable,
            net.minecraft.world.flag.FeatureFlagSet requiredFeatures, boolean allowedInPeaceful, boolean trackDeltas) {}
    public boolean isBlockDangerous(net.minecraft.world.level.block.state.BlockState state) { throw new UnsupportedOperationException(); }
    public interface EntityFactory<T extends Entity> {
        T create(EntityType<T> type, net.minecraft.world.level.Level level);
    }
    // 26.4 shapes.
    public T create(net.minecraft.server.level.ServerLevel level, PostSpawnProcessor<T> postSpawn, net.minecraft.core.BlockPos pos, EntitySpawnReason reason,
            boolean alignPosition, boolean invertY) { throw new UnsupportedOperationException(); }
    public T spawn(net.minecraft.server.level.ServerLevel level, PostSpawnProcessor<T> postSpawn, net.minecraft.core.BlockPos pos, EntitySpawnReason reason,
            boolean alignPosition, boolean invertY) { throw new UnsupportedOperationException(); }
    public static <T extends Entity> PostSpawnProcessor<T> createDefaultStackConfig(net.minecraft.world.level.Level level,
            net.minecraft.world.item.ItemStack stack, LivingEntity user) { throw new UnsupportedOperationException(); }
    public static <T extends Entity> PostSpawnProcessor<T> appendDefaultStackConfig(PostSpawnProcessor<T> before,
            net.minecraft.world.level.Level level, net.minecraft.world.item.ItemStack stack, LivingEntity user) { throw new UnsupportedOperationException(); }
    // 1.21.11 and 26.1 shape.
    public static Entity loadEntityRecursive(net.minecraft.nbt.CompoundTag tag, net.minecraft.world.level.Level level, EntitySpawnReason reason,
            EntityProcessor processor) { throw new UnsupportedOperationException(); }
    // 26.2 to 26.4 shape.
    public static java.util.Optional<Entity> create(net.minecraft.world.level.storage.ValueInput input, net.minecraft.world.level.Level level,
            EntitySpawnRequest request) { throw new UnsupportedOperationException(); }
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
