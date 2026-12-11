package net.minecraft.world.level;

import net.minecraft.core.BlockPos;
import net.minecraft.world.attribute.BedRule;
import net.minecraft.world.attribute.EnvironmentAttributeReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

public class Level {
    /** Whether the bed rule lets a player sleep now, as darkness does for vanilla's overworld rule. */
    public boolean sleepTime = true;

    public EnvironmentAttributeReader environmentAttributes() { return new EnvironmentAttributeReader() {}; }

    /** The block at every position, where a player sleeps. */
    public Block block = new Block("air");

    public BlockState getBlockState(BlockPos pos) { return block.defaultBlockState(); }

    /** The one rule this host knows: sleep when the level says it is time. */
    public static final BedRule BED_RULE = new BedRule();
}
