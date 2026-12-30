// Compile-only stub of a 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.world.level.levelgen.feature.stateproviders;

public class RuleBasedStateProvider implements BlockStateProvider {
    public com.mojang.serialization.MapCodec<? extends BlockStateProvider> codec() { throw new UnsupportedOperationException(); }
    public net.minecraft.world.level.block.state.BlockState getState(net.minecraft.world.level.LevelAccessor level, net.minecraft.util.RandomSource random, net.minecraft.core.BlockPos pos) { throw new UnsupportedOperationException(); }
    public RuleBasedStateProvider(net.minecraft.core.Holder<BlockStateProvider> p0, java.util.List<Rule> p1) { throw new UnsupportedOperationException(); }

    public static class Rule {}
}
