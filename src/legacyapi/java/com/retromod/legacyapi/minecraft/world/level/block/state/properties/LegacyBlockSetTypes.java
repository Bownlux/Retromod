/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.world.level.block.state.properties;

import com.mojang.serialization.Codec;
import com.retromod.legacyapi.forge.LegacySharedSlots;
import com.retromod.legacyapi.minecraft.world.level.block.LegacySoundType;
import net.minecraft.resources.ResourceKey;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.level.block.sounds.BlockSoundSet;
import net.minecraft.world.level.block.state.properties.BlockSetType;
import net.minecraft.world.level.block.state.properties.BlockSetType.PressurePlateSensitivity;

import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/** 26.3's BlockSetType constructors, name, sound type and registry on 26.4's nameless record; it links only on 26.4 and newer. */
public final class LegacyBlockSetTypes {

    // 26.3's own types by name, in its order. 26.4 merged the plain wooden ones into DEFAULT_WOOD, which answers as oak.
    private static final Map<String, BlockSetType> VANILLA = vanilla();
    // The other plain wooden names 26.3 had; a saved one still reads back, as the merged set.
    private static final List<String> MERGED_WOODS = List.of("spruce", "birch", "acacia", "jungle", "dark_oak", "pale_oak",
            "poplar", "mangrove");
    // The types mods registered, shared by every mod's copy of this class as 26.3's one registry was.
    private static final Map<String, BlockSetType> REGISTERED = shared();
    // What each type this copy built was called and sounded like, by identity: 26.4's records compare by value,
    // so two mods' plain wooden sets are equal. Weak, so a type a mod drops is not kept alive.
    private static final Map<Built, Origin> BUILT = new HashMap<>();
    private static final ReferenceQueue<BlockSetType> CLEARED = new ReferenceQueue<>();
    private static final Codec<BlockSetType> CODEC = Codec.stringResolver(LegacyBlockSetTypes::name, LegacyBlockSetTypes::byName);
    private static final String MINECRAFT_NAMESPACE = "minecraft:";

    private LegacyBlockSetTypes() {}

    /** {@code new BlockSetType(name)}: 26.3 filled in oak's settings and sounds, which 26.4 keeps as DEFAULT_WOOD. */
    public static BlockSetType create(String name) {
        BlockSetType wood = BlockSetType.DEFAULT_WOOD;
        // A new record equal to DEFAULT_WOOD, so the name can belong to this object alone.
        BlockSetType type = new BlockSetType(wood.canOpenByHand(), wood.canOpenByWindCharge(),
                wood.canButtonBeActivatedByArrows(), wood.pressurePlateSensitivity(), wood.blockSoundSet(), wood.doorClose(),
                wood.doorOpen(), wood.trapdoorClose(), wood.trapdoorOpen(), wood.pressurePlateClickOff(),
                wood.pressurePlateClickOn(), wood.buttonClickOff(), wood.buttonClickOn());
        return remember(type, name, LegacySoundType.WOOD);
    }

    /** 26.3's {@code new BlockSetType(name, three opening settings, sensitivity, soundType, eight sounds)}. */
    public static BlockSetType create(String name, boolean canOpenByHand, boolean canOpenByWindCharge,
            boolean canButtonBeActivatedByArrows, PressurePlateSensitivity sensitivity, LegacySoundType soundType,
            SoundEvent doorClose, SoundEvent doorOpen, SoundEvent trapdoorClose, SoundEvent trapdoorOpen,
            SoundEvent pressurePlateClickOff, SoundEvent pressurePlateClickOn, SoundEvent buttonClickOff,
            SoundEvent buttonClickOn) {
        BlockSetType type = new BlockSetType(canOpenByHand, canOpenByWindCharge, canButtonBeActivatedByArrows, sensitivity,
                soundSetOf(soundType), doorClose, doorOpen, trapdoorClose, trapdoorOpen, pressurePlateClickOff,
                pressurePlateClickOn, buttonClickOff, buttonClickOn);
        return remember(type, name, soundType);
    }

    /** 1.20.1's {@code new BlockSetType(name, canOpenByHand, soundType, eight sounds)}; the later settings follow hand opening. */
    public static BlockSetType create(String name, boolean canOpenByHand, LegacySoundType soundType, SoundEvent doorClose,
            SoundEvent doorOpen, SoundEvent trapdoorClose, SoundEvent trapdoorOpen, SoundEvent pressurePlateClickOff,
            SoundEvent pressurePlateClickOn, SoundEvent buttonClickOff, SoundEvent buttonClickOn) {
        // A wooden set (all three) or an iron one (none), with the oak pressure plate's sensitivity.
        return create(name, canOpenByHand, canOpenByHand, canOpenByHand, PressurePlateSensitivity.EVERYTHING, soundType,
                doorClose, doorOpen, trapdoorClose, trapdoorOpen, pressurePlateClickOff, pressurePlateClickOn, buttonClickOff,
                buttonClickOn);
    }

    /** {@code BlockSetType.register(type)}: 26.4 keeps no registry, so the type joins the shared one and comes back unchanged. */
    public static BlockSetType register(BlockSetType type) {
        REGISTERED.put(name(type), type);
        return type;
    }

    /** Fabric API 26.3's {@code BlockSetTypeBuilder.build(id)}: 26.4 builds a nameless type, so the name is kept here. */
    public static BlockSetType named(BlockSetType type, String name) {
        return remember(type, name, null);
    }

    /** Fabric API 26.3's {@code BlockSetTypeBuilder.register(id)}: the named type joins the shared registry. */
    public static BlockSetType register(BlockSetType type, String name) {
        return register(named(type, name));
    }

    /** {@code type.name()}: the name it was built or registered with, 26.3's name for a vanilla type, else its sound set's id. */
    public static String name(BlockSetType type) {
        Origin origin = originOf(type);
        if (origin != null) return origin.name;
        // Another mod's copy built it, so only the shared registry knows its name.
        String registered = registeredName(type);
        if (registered != null) return registered;
        // Identity first: 26.4's stone and polished blackstone sets are equal, and so are crimson and warped.
        for (Map.Entry<String, BlockSetType> vanilla : VANILLA.entrySet()) {
            if (vanilla.getValue() == type) return vanilla.getKey();
        }
        for (Map.Entry<String, BlockSetType> vanilla : VANILLA.entrySet()) {
            if (vanilla.getValue().equals(type)) return vanilla.getKey();
        }
        // A type 26.4 code built has no name anywhere; its sound set's id is a valid one.
        ResourceKey<BlockSoundSet> key = type.blockSoundSet();
        return key == null ? "minecraft:empty" : key.identifier().toString();
    }

    /** {@code type.soundType()}: the sound type it was built with, else the rebuilt one for its sound set. */
    public static LegacySoundType soundType(BlockSetType type) {
        Origin origin = originOf(type);
        if (origin != null && origin.sounds != null) return origin.sounds;
        ResourceKey<BlockSoundSet> key = type.blockSoundSet();
        return key == null ? LegacySoundType.EMPTY : LegacySoundType.forKey(key);
    }

    /** {@code BlockSetType.values()}: vanilla's types, then every registered one, each distinct set once. */
    public static Stream<BlockSetType> values() {
        Map<String, BlockSetType> all = new LinkedHashMap<>(VANILLA);
        synchronized (REGISTERED) {
            all.putAll(REGISTERED);
        }
        // 26.3's names kept every listed set unequal, and callers rely on it: Polytone files each set in a two-way map that
        // refuses a second equal value. 26.4's equal records are one set, as the merged woods are, so the first name stays;
        // name() and CODEC still answer every name.
        Set<BlockSetType> seen = new HashSet<>();
        List<BlockSetType> distinct = new ArrayList<>();
        for (BlockSetType type : all.values()) {
            if (seen.add(type)) distinct.add(type);
        }
        return distinct.stream();
    }

    /** {@code BlockSetType.CODEC}: a type by its name, as 26.3 wrote it. */
    public static Codec<BlockSetType> codec() {
        return CODEC;
    }

    private static BlockSetType byName(String name) {
        BlockSetType type = byExactName(name);
        if (type != null || !name.startsWith(MINECRAFT_NAMESPACE)) return type;
        // Polytone keys every listed set by Identifier.parse(name()), so on 26.3 "minecraft:warped" found the warped set
        // through its own registry. On 26.4 values() lists equal sets once, and Polytone falls back to this codec for
        // the rest, so the namespaced spelling of a 26.3 name has to resolve here.
        return byExactName(name.substring(MINECRAFT_NAMESPACE.length()));
    }

    private static BlockSetType byExactName(String name) {
        BlockSetType registered = REGISTERED.get(name);
        if (registered != null) return registered;
        return MERGED_WOODS.contains(name) ? BlockSetType.DEFAULT_WOOD : VANILLA.get(name);
    }

    // A set must name a sound set, so silence or a mod's own sounds get the plain wooden set, as a wood type does.
    private static ResourceKey<BlockSoundSet> soundSetOf(LegacySoundType soundType) {
        ResourceKey<BlockSoundSet> key = soundType == null ? null : LegacySoundType.keyOf(soundType);
        return key != null ? key : LegacySoundType.keyOf(LegacySoundType.WOOD);
    }

    private static String registeredName(BlockSetType type) {
        synchronized (REGISTERED) {
            for (Map.Entry<String, BlockSetType> entry : REGISTERED.entrySet()) {
                if (entry.getValue() == type) return entry.getKey();
            }
        }
        return null;
    }

    private static BlockSetType remember(BlockSetType type, String name, LegacySoundType sounds) {
        synchronized (BUILT) {
            // Drop the entries of types that were collected since the last call.
            for (Object cleared; (cleared = CLEARED.poll()) != null; ) BUILT.remove(cleared);
            BUILT.put(new Built(type, CLEARED), new Origin(name, sounds));
        }
        return type;
    }

    private static Origin originOf(BlockSetType type) {
        synchronized (BUILT) {
            return BUILT.get(new Built(type, null));
        }
    }

    private static Map<String, BlockSetType> vanilla() {
        Map<String, BlockSetType> types = new LinkedHashMap<>();
        types.put("iron", BlockSetType.IRON);
        types.put("copper", BlockSetType.COPPER);
        types.put("gold", BlockSetType.GOLD);
        types.put("stone", BlockSetType.STONE);
        types.put("polished_blackstone", BlockSetType.POLISHED_BLACKSTONE);
        types.put("oak", BlockSetType.DEFAULT_WOOD);
        types.put("cherry", BlockSetType.CHERRY);
        types.put("crimson", BlockSetType.CRIMSON);
        types.put("warped", BlockSetType.WARPED);
        types.put("bamboo", BlockSetType.BAMBOO);
        return Collections.unmodifiableMap(types);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, BlockSetType> shared() {
        return LegacySharedSlots.get("minecraft.block_set_types", 1, Map.class,
                () -> Collections.synchronizedMap(new LinkedHashMap<>()));
    }

    // A weak key that matches only the object it was made for.
    private static final class Built extends WeakReference<BlockSetType> {
        private final int hash;

        Built(BlockSetType type, ReferenceQueue<BlockSetType> queue) {
            super(type, queue);
            hash = System.identityHashCode(type);
        }

        @Override
        public int hashCode() {
            return hash;
        }

        @Override
        public boolean equals(Object other) {
            if (other == this) return true;
            BlockSetType type = get();
            return other instanceof Built built && type != null && type == built.get();
        }
    }

    private static final class Origin {
        final String name;
        final LegacySoundType sounds;

        Origin(String name, LegacySoundType sounds) {
            this.name = name;
            this.sounds = sounds;
        }
    }
}
