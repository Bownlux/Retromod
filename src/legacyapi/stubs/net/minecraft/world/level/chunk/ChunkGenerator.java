// Compile-only stub of a 26.3 host type for src/legacyapi; never packaged.
package net.minecraft.world.level.chunk;

public abstract class ChunkGenerator {
    public java.util.concurrent.CompletableFuture<ChunkAccess> createStructures(net.minecraft.core.HolderGetter.Provider registries,
            ChunkGeneratorStructureState state, net.minecraft.world.level.StructureManager structures, ChunkAccess chunk,
            net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager templates,
            net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension) { throw new UnsupportedOperationException(); }
}
