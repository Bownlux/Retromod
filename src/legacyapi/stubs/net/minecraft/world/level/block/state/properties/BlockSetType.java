// Compile-only stub of a 1.19.4 to 26.4 host type for src/legacyapi; its members are 26.4's; never packaged.
package net.minecraft.world.level.block.state.properties;

import net.minecraft.resources.ResourceKey;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.level.block.sounds.BlockSoundSet;

// A record on the host.
public final class BlockSetType {
    public static final BlockSetType DEFAULT_WOOD = null;
    // 26.3 and older; 26.4 calls it DEFAULT_WOOD.
    public static final BlockSetType OAK = null;
    public static final BlockSetType IRON = null;
    public static final BlockSetType COPPER = null;
    public static final BlockSetType GOLD = null;
    public static final BlockSetType STONE = null;
    public static final BlockSetType POLISHED_BLACKSTONE = null;
    public static final BlockSetType CHERRY = null;
    public static final BlockSetType CRIMSON = null;
    public static final BlockSetType WARPED = null;
    public static final BlockSetType BAMBOO = null;

    public BlockSetType(boolean canOpenByHand, boolean canOpenByWindCharge, boolean canButtonBeActivatedByArrows,
            PressurePlateSensitivity pressurePlateSensitivity, ResourceKey<BlockSoundSet> blockSoundSet,
            SoundEvent doorClose, SoundEvent doorOpen, SoundEvent trapdoorClose, SoundEvent trapdoorOpen,
            SoundEvent pressurePlateClickOff, SoundEvent pressurePlateClickOn, SoundEvent buttonClickOff,
            SoundEvent buttonClickOn) {
        throw new UnsupportedOperationException();
    }
    public boolean canOpenByHand() { throw new UnsupportedOperationException(); }
    public boolean canOpenByWindCharge() { throw new UnsupportedOperationException(); }
    public boolean canButtonBeActivatedByArrows() { throw new UnsupportedOperationException(); }
    public PressurePlateSensitivity pressurePlateSensitivity() { throw new UnsupportedOperationException(); }
    public ResourceKey<BlockSoundSet> blockSoundSet() { throw new UnsupportedOperationException(); }
    public SoundEvent doorClose() { throw new UnsupportedOperationException(); }
    public SoundEvent doorOpen() { throw new UnsupportedOperationException(); }
    public SoundEvent trapdoorClose() { throw new UnsupportedOperationException(); }
    public SoundEvent trapdoorOpen() { throw new UnsupportedOperationException(); }
    public SoundEvent pressurePlateClickOff() { throw new UnsupportedOperationException(); }
    public SoundEvent pressurePlateClickOn() { throw new UnsupportedOperationException(); }
    public SoundEvent buttonClickOff() { throw new UnsupportedOperationException(); }
    public SoundEvent buttonClickOn() { throw new UnsupportedOperationException(); }

    public enum PressurePlateSensitivity {
        EVERYTHING,
        MOBS
    }
}
