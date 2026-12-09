// Compile-only stub of a 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.world.level.block.state.properties;

import net.minecraft.resources.ResourceKey;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.level.block.sounds.BlockSoundSet;

// A record on the host.
public final class WoodType {
    public static final WoodType OAK = null;
    public static final WoodType SPRUCE = null;
    public static final WoodType BIRCH = null;
    public static final WoodType ACACIA = null;
    public static final WoodType CHERRY = null;
    public static final WoodType JUNGLE = null;
    public static final WoodType DARK_OAK = null;
    public static final WoodType PALE_OAK = null;
    public static final WoodType POPLAR = null;
    public static final WoodType CRIMSON = null;
    public static final WoodType WARPED = null;
    public static final WoodType MANGROVE = null;
    public static final WoodType BAMBOO = null;

    public WoodType(String name, BlockSetType setType, ResourceKey<BlockSoundSet> blockSoundSet,
            ResourceKey<BlockSoundSet> hangingSignSoundSet, SoundEvent fenceGateClose, SoundEvent fenceGateOpen) {
        throw new UnsupportedOperationException();
    }
    public String name() { throw new UnsupportedOperationException(); }
    public ResourceKey<BlockSoundSet> blockSoundSet() { throw new UnsupportedOperationException(); }
    public ResourceKey<BlockSoundSet> hangingSignSoundSet() { throw new UnsupportedOperationException(); }
}
