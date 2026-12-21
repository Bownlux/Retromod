package net.minecraft.world.level.block;

import net.minecraft.core.BlockPos;
import net.minecraft.world.attribute.BedRule;
import net.minecraft.world.level.Level;

/** A 26.3 bed, whose own rule decides sleep, as a straw bed's does. */
public class AbstractBedBlock extends Block {
    private final BedRule rule;
    public AbstractBedBlock(String name, BedRule rule) { super(name); this.rule = rule; }
    public BedRule getBedRule(Level level, BlockPos pos) { return rule; }
}
