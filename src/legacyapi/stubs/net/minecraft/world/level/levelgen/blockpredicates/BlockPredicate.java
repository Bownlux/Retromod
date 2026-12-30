// Compile-only stub of a 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.world.level.levelgen.blockpredicates;

public interface BlockPredicate {
    static BlockPredicate matchesBlocks(net.minecraft.core.Vec3i offset, java.util.List<net.minecraft.world.level.block.Block> blocks) { throw new UnsupportedOperationException(); }
    // On 26.4 matchesFluids matches every state of the fluids and matchesSourceFluids only their source states.
    static BlockPredicate matchesFluids(net.minecraft.world.level.material.Fluid... fluids) { throw new UnsupportedOperationException(); }
    static BlockPredicate matchesSourceFluids(net.minecraft.world.level.material.Fluid... fluids) { throw new UnsupportedOperationException(); }
    static BlockPredicate matchesFluids(net.minecraft.core.Vec3i offset, java.util.List<net.minecraft.world.level.material.Fluid> fluids,
            net.minecraft.advancements.predicates.StatePropertiesPredicate state) { throw new UnsupportedOperationException(); }
    static BlockPredicate anyOf(BlockPredicate... predicates) { throw new UnsupportedOperationException(); }
    net.minecraft.advancements.predicates.StatePropertiesPredicate FLUID_SOURCE_BLOCK = null;
    net.minecraft.advancements.predicates.StatePropertiesPredicate ANY_FLUID_STATE = null;
}
