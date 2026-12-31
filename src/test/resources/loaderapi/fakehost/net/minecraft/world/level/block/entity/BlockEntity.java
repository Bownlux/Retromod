package net.minecraft.world.level.block.entity;

import net.minecraft.world.level.Level;

/** A block entity standing in a level, such as a furnace. */
public class BlockEntity {
    private final Level level;

    public BlockEntity(Level level) { this.level = level; }

    public Level getLevel() { return level; }
}
