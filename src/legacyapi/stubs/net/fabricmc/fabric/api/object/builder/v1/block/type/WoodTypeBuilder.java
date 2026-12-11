// Compile-only stub of a Fabric API 26.1 to 26.4 type for src/legacyapi; never packaged.
package net.fabricmc.fabric.api.object.builder.v1.block.type;

import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.sounds.BlockSoundSet;
import net.minecraft.world.level.block.state.properties.BlockSetType;
import net.minecraft.world.level.block.state.properties.WoodType;

public class WoodTypeBuilder {
    public WoodTypeBuilder() { throw new UnsupportedOperationException(); }
    public WoodTypeBuilder fenceGateCloseSound(SoundEvent sound) { throw new UnsupportedOperationException(); }
    public WoodTypeBuilder fenceGateOpenSound(SoundEvent sound) { throw new UnsupportedOperationException(); }
    public WoodType build(Identifier id, BlockSetType setType) { throw new UnsupportedOperationException(); }
    // 26.1 to 26.3.
    public WoodTypeBuilder soundType(SoundType soundType) { throw new UnsupportedOperationException(); }
    public WoodTypeBuilder hangingSignSoundType(SoundType soundType) { throw new UnsupportedOperationException(); }
    public WoodType register(Identifier id, BlockSetType setType) { throw new UnsupportedOperationException(); }
    // 26.4 and newer.
    public WoodTypeBuilder blockSoundSet(ResourceKey<BlockSoundSet> soundSet) { throw new UnsupportedOperationException(); }
    public WoodTypeBuilder hangingSignBlockSoundSet(ResourceKey<BlockSoundSet> soundSet) { throw new UnsupportedOperationException(); }
}
