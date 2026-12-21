// Compile-only stub of a Fabric API 26.1 to 26.4 type for src/legacyapi; never packaged.
package net.fabricmc.fabric.api.object.builder.v1.block.type;

import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.sounds.BlockSoundSet;
import net.minecraft.world.level.block.state.properties.BlockSetType;

public class BlockSetTypeBuilder {
    public BlockSetTypeBuilder() { throw new UnsupportedOperationException(); }
    public static BlockSetTypeBuilder copyOf(BlockSetType type) { throw new UnsupportedOperationException(); }
    public BlockSetTypeBuilder openableByHand(boolean openable) { throw new UnsupportedOperationException(); }
    public BlockSetTypeBuilder doorCloseSound(SoundEvent sound) { throw new UnsupportedOperationException(); }
    public BlockSetTypeBuilder doorOpenSound(SoundEvent sound) { throw new UnsupportedOperationException(); }
    public BlockSetTypeBuilder trapdoorCloseSound(SoundEvent sound) { throw new UnsupportedOperationException(); }
    public BlockSetTypeBuilder trapdoorOpenSound(SoundEvent sound) { throw new UnsupportedOperationException(); }
    public BlockSetTypeBuilder pressurePlateClickOffSound(SoundEvent sound) { throw new UnsupportedOperationException(); }
    public BlockSetTypeBuilder pressurePlateClickOnSound(SoundEvent sound) { throw new UnsupportedOperationException(); }
    public BlockSetTypeBuilder buttonClickOffSound(SoundEvent sound) { throw new UnsupportedOperationException(); }
    public BlockSetTypeBuilder buttonClickOnSound(SoundEvent sound) { throw new UnsupportedOperationException(); }
    // 26.1 to 26.3.
    public BlockSetTypeBuilder soundType(SoundType soundType) { throw new UnsupportedOperationException(); }
    public BlockSetType register(Identifier id) { throw new UnsupportedOperationException(); }
    // 26.4 and newer.
    public BlockSetTypeBuilder blockSoundSet(ResourceKey<BlockSoundSet> soundSet) { throw new UnsupportedOperationException(); }
    public BlockSetType build() { throw new UnsupportedOperationException(); }
}
