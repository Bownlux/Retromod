/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.shim.common.LegacyBlockSetTypeBridge;
import com.retromod.shim.common.LegacyButtonBlockBridge;
import com.retromod.shim.common.Mc26_3To26_4CoreMoves;
import com.retromod.shim.common.RebuiltApiClasses;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Retromod's own block, wood, cow sound and tree grower classes take 26.4's shapes on 26.4 and keep 26.3's before it. */
class HostCode264A2Test {

    private static final String GENERATED = "com/retromod/generated/";
    private static final String LEGACY = "com/retromod/legacyapi/minecraft/";
    private static final String SET_TYPE = "net/minecraft/world/level/block/state/properties/BlockSetType";
    private static final String WOOD_TYPE = "net/minecraft/world/level/block/state/properties/WoodType";
    private static final String SOUND_WOOD = "retromod$soundWood";

    private final String previousHost = RetromodVersion.TARGET_MC_VERSION;
    private final RetromodTransformer transformer = RetromodTransformer.getInstance();

    @BeforeEach
    void setUp() {
        transformer.clearRedirectsForTesting();
    }

    @AfterEach
    void tearDown() {
        RetromodVersion.TARGET_MC_VERSION = previousHost;
        transformer.clearRedirectsForTesting();
    }

    @Test
    void aBlockWithoutASetTypeGetsOaksSetInEachHostsName() {
        for (String block : List.of("LegacyDoorBlock", "LegacyTrapDoorBlock", "LegacyPressurePlateBlock", "LegacyWoodButtonBlock")) {
            assertEquals(List.of("OAK"), setTypeReads(blocksOn("26.3").get(GENERATED + block)), block + " on 26.3");
            assertEquals(List.of("DEFAULT_WOOD"), setTypeReads(blocksOn("26.4").get(GENERATED + block)),
                    block + " on 26.4, which has no BlockSetType.OAK");
        }
    }

    @Test
    void aGateBuiltFromItsOwnSoundsCopiesOaksSoundsInTheHostsShape() {
        MethodNode old = method(blocksOn("26.3").get(GENERATED + "LegacyFenceGateBlock"), SOUND_WOOD);
        assertTrue(calls(old, WOOD_TYPE, "soundType"), "26.3 copies oak's SoundType");
        assertTrue(calls(old, WOOD_TYPE, "<init>", "(Ljava/lang/String;L" + SET_TYPE
                + ";Lnet/minecraft/world/level/block/SoundType;Lnet/minecraft/world/level/block/SoundType;"
                + "Lnet/minecraft/sounds/SoundEvent;Lnet/minecraft/sounds/SoundEvent;)V"));

        MethodNode modern = method(blocksOn("26.4").get(GENERATED + "LegacyFenceGateBlock"), SOUND_WOOD);
        assertTrue(calls(modern, WOOD_TYPE, "blockSoundSet") && calls(modern, WOOD_TYPE, "hangingSignSoundSet"),
                "26.4 copies oak's sound set keys");
        assertFalse(calls(modern, WOOD_TYPE, "soundType") || calls(modern, WOOD_TYPE, "hangingSignSoundType"),
                "26.4 has no SoundType getters on WoodType");
        assertTrue(calls(modern, WOOD_TYPE, "<init>", "(Ljava/lang/String;L" + SET_TYPE
                + ";Lnet/minecraft/resources/ResourceKey;Lnet/minecraft/resources/ResourceKey;"
                + "Lnet/minecraft/sounds/SoundEvent;Lnet/minecraft/sounds/SoundEvent;)V"));
    }

    @Test
    void anOffline26_4TargetGetsNoFactoryForTheRemovedSetTypeConstructor() {
        assertNotNull(blocksOn("26.3").get(GENERATED + "LegacyBlockSetTypes"), "26.3 still has the 1.20.3 constructor");
        assertNull(blocksOn("26.4").get(GENERATED + "LegacyBlockSetTypes"), "26.4 has neither constructor to forward to");
    }

    // The rest checks LegacyHostMembers264's registrations, made in the 26.4 window for mods and Retromod's own classes.

    @Test
    void oldWoodenSetTypeReadsGoToDefaultWood() {
        Mc26_3To26_4CoreMoves.register(transformer);
        for (String wood : List.of("OAK", "SPRUCE", "BIRCH", "ACACIA", "JUNGLE", "DARK_OAK", "PALE_OAK", "POPLAR", "MANGROVE")) {
            RetromodTransformer.FieldTarget target = transformer.getFieldRedirects().get(new RetromodTransformer.FieldKey(SET_TYPE, wood));
            assertNotNull(target, "BlockSetType." + wood + " is redirected");
            assertEquals("DEFAULT_WOOD", target.name(), "BlockSetType." + wood);
        }
    }

    @Test
    void oldWoodTypeSoundGettersReachTheRebuiltSoundType() {
        Mc26_3To26_4CoreMoves.register(transformer);
        String helper = LEGACY + "world/level/block/state/properties/LegacyWoodTypes";
        for (String sound : List.of("Lnet/minecraft/world/level/block/SoundType;", "L" + LEGACY + "world/level/block/LegacySoundType;")) {
            assertTrue(redirectsTo(WOOD_TYPE, "soundType", "()" + sound, helper), "soundType() returning " + sound);
            assertTrue(redirectsTo(WOOD_TYPE, "hangingSignSoundType", "()" + sound, helper), "hangingSignSoundType() returning " + sound);
        }
    }

    @Test
    void rebuiltClassesCallThe264ShapesThroughHelpers() {
        RebuiltApiClasses.registerTree(transformer, LEGACY + "sounds/LegacyCowSounds");
        RebuiltApiClasses.registerTree(transformer, LEGACY + "world/level/material/LegacyMaterial");
        Mc26_3To26_4CoreMoves.register(transformer);
        Map<String, byte[]> forHost = transformer.getSyntheticClassesForHost();

        ClassNode cowSounds = read(forHost.get(LEGACY + "sounds/LegacyCowSounds"));
        assertTrue(anyCall(cowSounds, LEGACY + "world/entity/animal/cow/LegacyCowSoundVariant", "ambientSound"),
                "the classic cow's sound is read through the optional-aware helper");
        assertFalse(anyCall(cowSounds, "net/minecraft/world/entity/animal/cow/CowSoundVariant", "ambientSound"));

        ClassNode material = read(forHost.get(LEGACY + "world/level/material/LegacyMaterial"));
        assertTrue(anyCall(material, LEGACY + "world/level/block/state/LegacyBlockProperties264", "mapColor"),
                "a dye map color goes through 26.4's dye table");
    }

    @Test
    void theRebuiltTreeGrowerNamesNoHostConstructor() {
        RebuiltApiClasses.registerTree(transformer, LEGACY + "world/level/block/grower/LegacyTreeGrowers");
        ClassNode growers = read(transformer.getSyntheticClasses().get(LEGACY + "world/level/block/grower/LegacyTreeGrowers"));
        assertFalse(anyCall(growers, "net/minecraft/world/level/block/grower/TreeGrower", "<init>"),
                "the host's constructor is looked up at run time, since 26.4 took the name out of it");
    }

    private Map<String, byte[]> blocksOn(String host) {
        RetromodVersion.TARGET_MC_VERSION = host;
        transformer.clearRedirectsForTesting();
        LegacyBlockSetTypeBridge.register(transformer);
        LegacyButtonBlockBridge.register(transformer);
        return transformer.getSyntheticClasses();
    }

    private boolean redirectsTo(String owner, String name, String desc, String target) {
        RetromodTransformer.MethodTarget redirect = transformer.getMethodRedirects().get(new RetromodTransformer.MethodKey(owner, name, desc));
        return redirect != null && redirect.owner().equals(target);
    }

    // The BlockSetType constants each constructor reads for a shape that passed none.
    private static List<String> setTypeReads(byte[] bytes) {
        List<String> names = new ArrayList<>();
        for (MethodNode method : read(bytes).methods) {
            for (AbstractInsnNode insn : method.instructions.toArray()) {
                if (insn instanceof FieldInsnNode field && field.owner.equals(SET_TYPE) && !names.contains(field.name)) {
                    names.add(field.name);
                }
            }
        }
        return names;
    }

    private static ClassNode read(byte[] bytes) {
        assertNotNull(bytes, "the class is registered");
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static MethodNode method(byte[] bytes, String name) {
        return read(bytes).methods.stream().filter(m -> m.name.equals(name)).findFirst()
                .orElseThrow(() -> new AssertionError("no method " + name));
    }

    private static boolean anyCall(ClassNode node, String owner, String name) {
        return node.methods.stream().anyMatch(m -> calls(m, owner, name));
    }

    private static boolean calls(MethodNode method, String owner, String name) {
        return calls(method, owner, name, null);
    }

    private static boolean calls(MethodNode method, String owner, String name, String desc) {
        for (AbstractInsnNode insn : method.instructions.toArray()) {
            if (insn instanceof MethodInsnNode call && call.owner.equals(owner) && call.name.equals(name)
                    && (desc == null || call.desc.equals(desc))) {
                return true;
            }
        }
        return false;
    }
}
