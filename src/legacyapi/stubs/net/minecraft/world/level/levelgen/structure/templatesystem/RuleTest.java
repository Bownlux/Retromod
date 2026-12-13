// Compile-only stub of a 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.world.level.levelgen.structure.templatesystem;

public interface RuleTest {
    boolean test(net.minecraft.world.level.block.state.BlockState state, net.minecraft.core.BlockPos pos, net.minecraft.util.RandomSource random);
    com.mojang.serialization.MapCodec<? extends RuleTest> codec();
}
