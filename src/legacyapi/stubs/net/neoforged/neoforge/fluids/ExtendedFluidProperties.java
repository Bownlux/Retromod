// Compile-only stub of a NeoForge 26.4 host type for src/legacyapi; never packaged.
package net.neoforged.neoforge.fluids;

import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.level.pathfinder.PathType;
import net.neoforged.neoforge.common.SoundAction;

public final class ExtendedFluidProperties {
    public boolean canPushEntity() { throw new UnsupportedOperationException(); }
    public boolean canDrown() { throw new UnsupportedOperationException(); }
    public boolean canExtinguish() { throw new UnsupportedOperationException(); }
    public boolean supportsBoating() { throw new UnsupportedOperationException(); }
    public PathType getBlockPathType() { throw new UnsupportedOperationException(); }
    public PathType getAdjacentBlockPathType() { throw new UnsupportedOperationException(); }
    public boolean canHydrate() { throw new UnsupportedOperationException(); }
    public int getLightEmission() { throw new UnsupportedOperationException(); }
    public Rarity getRarity() { throw new UnsupportedOperationException(); }
    public SoundEvent getSound(SoundAction action) { throw new UnsupportedOperationException(); }
    public String getDescriptionId() { throw new UnsupportedOperationException(); }
}
