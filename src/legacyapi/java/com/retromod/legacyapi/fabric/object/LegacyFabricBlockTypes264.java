/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.fabric.object;

import com.retromod.legacyapi.minecraft.world.level.block.LegacySoundType;
import com.retromod.legacyapi.minecraft.world.level.block.state.properties.LegacyBlockSetTypes;
import com.retromod.legacyapi.minecraft.world.level.block.state.properties.LegacyWoodTypeRegistry;
import net.fabricmc.fabric.api.object.builder.v1.block.type.BlockSetTypeBuilder;
import net.fabricmc.fabric.api.object.builder.v1.block.type.WoodTypeBuilder;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.level.block.sounds.BlockSoundSet;
import net.minecraft.world.level.block.state.properties.BlockSetType;
import net.minecraft.world.level.block.state.properties.WoodType;

/** Fabric API's old wood and block set type builders and registries on 26.4, which names block sounds by sound set key; it links only on 26.4 and newer. */
public final class LegacyFabricBlockTypes264 {

    private LegacyFabricBlockTypes264() {}

    /** {@code WoodTypeBuilder.soundGroup} and {@code soundType}: the sound type's sound set; a silent one keeps the default. */
    public static WoodTypeBuilder soundType(WoodTypeBuilder builder, LegacySoundType soundType) {
        ResourceKey<BlockSoundSet> key = keyOf(soundType);
        return key == null ? builder : builder.blockSoundSet(key);
    }

    /** {@code WoodTypeBuilder.hangingSignSoundGroup} and {@code hangingSignSoundType}. */
    public static WoodTypeBuilder hangingSignSoundType(WoodTypeBuilder builder, LegacySoundType soundType) {
        ResourceKey<BlockSoundSet> key = keyOf(soundType);
        return key == null ? builder : builder.hangingSignBlockSoundSet(key);
    }

    /** {@code BlockSetTypeBuilder.soundGroup} and {@code soundType}. */
    public static BlockSetTypeBuilder soundType(BlockSetTypeBuilder builder, LegacySoundType soundType) {
        ResourceKey<BlockSoundSet> key = keyOf(soundType);
        return key == null ? builder : builder.blockSoundSet(key);
    }

    /** {@code WoodTypeBuilder.register(id, setType)}: 26.4 keeps no wood registry, so the type joins the shared one. */
    public static WoodType register(WoodTypeBuilder builder, Identifier id, BlockSetType setType) {
        return LegacyWoodTypeRegistry.register(builder.build(id, setType));
    }

    /** {@code BlockSetTypeBuilder.register(id)}: the built type keeps its id as its name and joins the shared registry. */
    public static BlockSetType register(BlockSetTypeBuilder builder, Identifier id) {
        return LegacyBlockSetTypes.register(builder.build(), id.toString());
    }

    /** {@code BlockSetTypeBuilder.build(id)}: the built type keeps its id as its name. */
    public static BlockSetType build(BlockSetTypeBuilder builder, Identifier id) {
        return LegacyBlockSetTypes.named(builder.build(), id.toString());
    }

    /** {@code BlockSetTypeRegistry.registerWood(id)}: 26.4's plain wooden settings and sounds under the mod's name. */
    public static BlockSetType registerWood(Identifier id) {
        return register(BlockSetTypeBuilder.copyOf(BlockSetType.DEFAULT_WOOD), id);
    }

    /** {@code BlockSetTypeRegistry.register(id, soundType, eight sounds)}, which hands could open. */
    public static BlockSetType register(Identifier id, LegacySoundType soundType, SoundEvent doorClose, SoundEvent doorOpen,
            SoundEvent trapdoorClose, SoundEvent trapdoorOpen, SoundEvent pressurePlateClickOff,
            SoundEvent pressurePlateClickOn, SoundEvent buttonClickOff, SoundEvent buttonClickOn) {
        return register(id, true, soundType, doorClose, doorOpen, trapdoorClose, trapdoorOpen, pressurePlateClickOff,
                pressurePlateClickOn, buttonClickOff, buttonClickOn);
    }

    /** {@code BlockSetTypeRegistry.register(id, openableByHand, soundType, eight sounds)}. */
    public static BlockSetType register(Identifier id, boolean openableByHand, LegacySoundType soundType,
            SoundEvent doorClose, SoundEvent doorOpen, SoundEvent trapdoorClose, SoundEvent trapdoorOpen,
            SoundEvent pressurePlateClickOff, SoundEvent pressurePlateClickOn, SoundEvent buttonClickOff,
            SoundEvent buttonClickOn) {
        BlockSetTypeBuilder builder = new BlockSetTypeBuilder().openableByHand(openableByHand)
                .doorCloseSound(doorClose).doorOpenSound(doorOpen)
                .trapdoorCloseSound(trapdoorClose).trapdoorOpenSound(trapdoorOpen)
                .pressurePlateClickOffSound(pressurePlateClickOff).pressurePlateClickOnSound(pressurePlateClickOn)
                .buttonClickOffSound(buttonClickOff).buttonClickOnSound(buttonClickOn);
        return register(soundType(builder, soundType), id);
    }

    /** {@code WoodTypeRegistry.register(id, setType)}: wooden sounds, as the builder's defaults. */
    public static WoodType registerWoodType(Identifier id, BlockSetType setType) {
        return register(new WoodTypeBuilder(), id, setType);
    }

    /** {@code WoodTypeRegistry.register(id, setType, soundType, hangingSignSoundType, fenceGateClose, fenceGateOpen)}. */
    public static WoodType registerWoodType(Identifier id, BlockSetType setType, LegacySoundType soundType,
            LegacySoundType hangingSignSoundType, SoundEvent fenceGateClose, SoundEvent fenceGateOpen) {
        WoodTypeBuilder builder = new WoodTypeBuilder().fenceGateCloseSound(fenceGateClose).fenceGateOpenSound(fenceGateOpen);
        builder = hangingSignSoundType(soundType(builder, soundType), hangingSignSoundType);
        return register(builder, id, setType);
    }

    /** 1.19's {@code SignTypeRegistry.registerSignType(id)}: a wood type with the plain wooden door and button set. */
    public static WoodType registerSignType(Identifier id) {
        return registerWoodType(id, BlockSetType.DEFAULT_WOOD);
    }

    // A sound type a mod built from its own sounds has no sound set key; the builder's default stays.
    private static ResourceKey<BlockSoundSet> keyOf(LegacySoundType soundType) {
        return soundType == null ? null : LegacySoundType.keyOf(soundType);
    }
}
