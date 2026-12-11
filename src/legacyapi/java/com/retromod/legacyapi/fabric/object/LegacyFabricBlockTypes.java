/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.fabric.object;

import net.fabricmc.fabric.api.object.builder.v1.block.type.BlockSetTypeBuilder;
import net.fabricmc.fabric.api.object.builder.v1.block.type.WoodTypeBuilder;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.properties.BlockSetType;
import net.minecraft.world.level.block.state.properties.WoodType;

/** Fabric API's 1.19 and 1.20.1 block set, wood and sign type registries on 26.1 to 26.3's builders; it links only there. */
public final class LegacyFabricBlockTypes {

    private LegacyFabricBlockTypes() {}

    /** {@code BlockSetTypeRegistry.registerWood(id)}: oak's settings and sounds under the mod's name. */
    public static BlockSetType registerWood(Identifier id) {
        return BlockSetTypeBuilder.copyOf(BlockSetType.OAK).register(id);
    }

    /** {@code BlockSetTypeRegistry.register(id, soundType, eight sounds)}, which hands could open. */
    public static BlockSetType register(Identifier id, SoundType soundType, SoundEvent doorClose, SoundEvent doorOpen,
            SoundEvent trapdoorClose, SoundEvent trapdoorOpen, SoundEvent pressurePlateClickOff,
            SoundEvent pressurePlateClickOn, SoundEvent buttonClickOff, SoundEvent buttonClickOn) {
        return register(id, true, soundType, doorClose, doorOpen, trapdoorClose, trapdoorOpen, pressurePlateClickOff,
                pressurePlateClickOn, buttonClickOff, buttonClickOn);
    }

    /** {@code BlockSetTypeRegistry.register(id, openableByHand, soundType, eight sounds)}. */
    public static BlockSetType register(Identifier id, boolean openableByHand, SoundType soundType, SoundEvent doorClose,
            SoundEvent doorOpen, SoundEvent trapdoorClose, SoundEvent trapdoorOpen, SoundEvent pressurePlateClickOff,
            SoundEvent pressurePlateClickOn, SoundEvent buttonClickOff, SoundEvent buttonClickOn) {
        return new BlockSetTypeBuilder().openableByHand(openableByHand).soundType(soundType)
                .doorCloseSound(doorClose).doorOpenSound(doorOpen)
                .trapdoorCloseSound(trapdoorClose).trapdoorOpenSound(trapdoorOpen)
                .pressurePlateClickOffSound(pressurePlateClickOff).pressurePlateClickOnSound(pressurePlateClickOn)
                .buttonClickOffSound(buttonClickOff).buttonClickOnSound(buttonClickOn)
                .register(id);
    }

    /** {@code WoodTypeRegistry.register(id, setType)}: wooden sounds, as the builder's defaults. */
    public static WoodType registerWoodType(Identifier id, BlockSetType setType) {
        return new WoodTypeBuilder().register(id, setType);
    }

    /** {@code WoodTypeRegistry.register(id, setType, soundType, hangingSignSoundType, fenceGateClose, fenceGateOpen)}. */
    public static WoodType registerWoodType(Identifier id, BlockSetType setType, SoundType soundType,
            SoundType hangingSignSoundType, SoundEvent fenceGateClose, SoundEvent fenceGateOpen) {
        return new WoodTypeBuilder().soundType(soundType).hangingSignSoundType(hangingSignSoundType)
                .fenceGateCloseSound(fenceGateClose).fenceGateOpenSound(fenceGateOpen).register(id, setType);
    }

    /** 1.19's {@code SignTypeRegistry.registerSignType(id)}: a sign type was a wood type with oak's door and button set. */
    public static WoodType registerSignType(Identifier id) {
        return registerWoodType(id, BlockSetType.OAK);
    }
}
