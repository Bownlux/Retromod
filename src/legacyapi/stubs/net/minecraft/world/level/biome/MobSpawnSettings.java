// Compile-only stub of a 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.world.level.biome;

public class MobSpawnSettings {
    public static final net.minecraft.world.level.biome.MobSpawnSettings EMPTY = null;

    public static class Builder {
        public net.minecraft.world.level.biome.MobSpawnSettings.Builder addSpawn(net.minecraft.world.entity.EntityType<?> p0, net.minecraft.world.entity.MobCategory p1, int p2, net.minecraft.util.valueproviders.IntProvider p3) { throw new UnsupportedOperationException(); }
    }

    public static class SpawnerData {
        public SpawnerData(net.minecraft.world.entity.EntityType<?> p0, net.minecraft.util.valueproviders.IntProvider p1) { throw new UnsupportedOperationException(); }
        public net.minecraft.util.valueproviders.IntProvider count() { throw new UnsupportedOperationException(); }
        public net.minecraft.world.entity.EntityType<?> type() { throw new UnsupportedOperationException(); }
    }
}
