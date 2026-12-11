package net.minecraft.world.attribute;

import net.minecraft.world.level.Level;

public final class BedRule {
    public boolean canSleep(Level level) { return level.sleepTime; }
}
