/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;

import static org.objectweb.asm.Opcodes.*;

/** 26.4's item and animal members that changed type: optional sounds, a renamed item and tag; beam colors go to LegacyOverrides264Adapter. */
public final class LegacyContentMembers264 {

    static final String HELPER = "com/retromod/generated/LegacyContentMembers264";
    static final String SOUNDS = RebuiltApiClasses.ROOT + "minecraft/sounds/LegacyOptionalSounds264";
    static final String BEAM_COLORS = RebuiltApiClasses.ROOT + "minecraft/world/level/block/LegacyBeamColors264";
    private static final String HOLDER = "Lnet/minecraft/core/Holder;";
    private static final String OPTIONAL = "Ljava/util/Optional;";
    private static final String ANIMALS = "net/minecraft/world/entity/animal/";

    // The sound getters 26.4 made optional, read from the 26.3 and 26.4 jars: owner, then each getter.
    static final String[][] OPTIONAL_SOUNDS = {
        {"net/minecraft/world/item/component/Consumable", "sound"},
        {"net/minecraft/world/item/equipment/Equippable", "equipSound", "shearingSound"},
        {ANIMALS + "chicken/ChickenSoundVariant$ChickenSoundSet", "ambientSound", "hurtSound", "deathSound", "stepSound"},
        {ANIMALS + "feline/CatSoundVariant$CatSoundSet", "ambientSound", "strayAmbientSound", "hissSound", "hurtSound",
                "deathSound", "eatSound", "begForFoodSound", "purrSound", "purreowSound"},
        {ANIMALS + "pig/PigSoundVariant$PigSoundSet", "ambientSound", "hurtSound", "deathSound", "stepSound", "eatSound"},
        {ANIMALS + "wolf/WolfSoundVariant$WolfSoundSet", "ambientSound", "pantSound", "whineSound", "stepSound", "deathSound",
                "hurtSound", "growlSound"},
    };

    // The animal sound sets whose constructors take only sounds, and how many.
    static final Object[][] SOUND_SETS = {
        {ANIMALS + "chicken/ChickenSoundVariant$ChickenSoundSet", 4},
        {ANIMALS + "feline/CatSoundVariant$CatSoundSet", 9},
        {ANIMALS + "pig/PigSoundVariant$PigSoundSet", 5},
        {ANIMALS + "wolf/WolfSoundVariant$WolfSoundSet", 7},
    };


    private LegacyContentMembers264() {}

    /** Registers the repairs; the 26.4 shim calls this, so 26.3 and older hosts keep their members. */
    public static void register(RetromodTransformer t) {
        t.registerSyntheticClass(HELPER, generateHelper());
        registerSounds(t);
        registerOverrides(t);
        // The lily pad's item class took a fluid-neutral name with the same constructor and steps.
        t.registerClassRedirect("net/minecraft/world/item/PlaceOnWaterBlockItem", "net/minecraft/world/item/PlaceOnFluidBlockItem");
        // Redstone ore drops experience from a provider now; 26.3's dropped vanilla's one to five.
        String properties = "Lnet/minecraft/world/level/block/state/BlockBehaviour$Properties;";
        t.registerSuperConstructorAdapter("net/minecraft/world/level/block/RedStoneOreBlock", "(" + properties + ")V",
                "(Lnet/minecraft/util/valueproviders/IntProvider;" + properties + ")V", mv -> {
                    mv.visitInsn(ICONST_1);
                    mv.visitInsn(ICONST_5);
                    mv.visitMethodInsn(INVOKESTATIC, "net/minecraft/util/valueproviders/UniformInt", "of",
                            "(II)Lnet/minecraft/util/valueproviders/UniformInt;", false);
                    mv.visitInsn(SWAP);
                });
        // A tooltip display gained a split-lines flag first; 26.4's own default turns it on, as 26.3 always did.
        t.registerSuperConstructorAdapter("net/minecraft/world/item/component/TooltipDisplay", "(ZLjava/util/SequencedSet;)V",
                "(ZZLjava/util/SequencedSet;)V", mv -> {
                    mv.visitInsn(ICONST_1);
                    mv.visitInsn(DUP_X2);
                    mv.visitInsn(POP);
                });
        // A call through a vanilla block entity, such as ChestBlockEntity.saveWithFullMetadata, takes the widened provider too.
        String blockEntity = "net/minecraft/world/level/block/entity/BlockEntity";
        String oldSave = "(Lnet/minecraft/core/HolderLookup$Provider;)Lnet/minecraft/nbt/CompoundTag;";
        String newSave = "(Lnet/minecraft/core/HolderGetter$Provider;)Lnet/minecraft/nbt/CompoundTag;";
        for (String save : new String[] {"saveWithFullMetadata", "saveWithoutMetadata", "saveCustomOnly"}) {
            t.registerInheritedMethodRedirect(blockEntity, save, oldSave, blockEntity, save, newSave);
        }
        String tags = "net/minecraft/tags/EntityTypeTags";
        t.registerFieldRedirect(tags, "FREEZE_IMMUNE_ENTITY_TYPES", tags, "IMMUNE_TO_FREEZING");
    }

    // A sound 26.4 leaves out reads as the silent event 26.3 had, and an old sound becomes a present one.
    private static void registerSounds(RetromodTransformer t) {
        RebuiltApiClasses.registerTree(t, SOUNDS);
        for (String[] owner : OPTIONAL_SOUNDS) {
            for (int i = 1; i < owner.length; i++) {
                t.registerReturnAdapterRedirect(owner[0], owner[i], "()" + HOLDER, owner[i], "()" + OPTIONAL, SOUNDS, "orSilence",
                        "(" + OPTIONAL + ")" + HOLDER);
            }
        }
        for (Object[] set : SOUND_SETS) {
            String owner = (String) set[0];
            t.registerConstructorRedirect(owner, "(" + HOLDER.repeat((Integer) set[1]) + ")V", HELPER, soundSetFactory(owner),
                    "(" + HOLDER.repeat((Integer) set[1]) + ")L" + owner + ";");
        }
        // A consumable's sound sits under its flag and effects: wrap the value below the top two.
        String consumable = "net/minecraft/world/item/component/Consumable";
        String head = "FLnet/minecraft/world/item/ItemUseAnimation;";
        t.registerSuperConstructorAdapter(consumable, "(" + head + HOLDER + "ZLjava/util/List;)V",
                "(" + head + OPTIONAL + "ZLjava/util/List;)V", mv -> {
                    mv.visitInsn(DUP2_X1);
                    mv.visitInsn(POP2);
                    mv.visitMethodInsn(INVOKESTATIC, "java/util/Optional", "ofNullable", "(Ljava/lang/Object;)" + OPTIONAL, false);
                    mv.visitInsn(DUP_X2);
                    mv.visitInsn(POP);
                });
    }

    // Beam colors, liquid placement, drops and block sounds are handled per class by LegacyOverrides264Adapter.
    private static void registerOverrides(RetromodTransformer t) {
        RebuiltApiClasses.registerTree(t, BEAM_COLORS);
        RebuiltApiClasses.registerTree(t, LegacyOverrides264Adapter.SOUND_TYPES);
        t.enablePostProcess(LegacyOverrides264Adapter.FLAG);
    }

    static String soundSetFactory(String owner) {
        return "new" + owner.substring(owner.lastIndexOf('$') + 1);
    }

    /** One factory per sound set, wrapping each old sound in an Optional. */
    public static byte[] generateHelper() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_FINAL | ACC_SUPER, HELPER, null, "java/lang/Object", null);
        for (Object[] set : SOUND_SETS) {
            String owner = (String) set[0];
            int count = (Integer) set[1];
            MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, soundSetFactory(owner),
                    "(" + HOLDER.repeat(count) + ")L" + owner + ";", null, null);
            mv.visitCode();
            mv.visitTypeInsn(NEW, owner);
            mv.visitInsn(DUP);
            for (int slot = 0; slot < count; slot++) {
                mv.visitVarInsn(ALOAD, slot);
                mv.visitMethodInsn(INVOKESTATIC, "java/util/Optional", "ofNullable", "(Ljava/lang/Object;)" + OPTIONAL, false);
            }
            mv.visitMethodInsn(INVOKESPECIAL, owner, "<init>", "(" + OPTIONAL.repeat(count) + ")V", false);
            mv.visitInsn(ARETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }
        cw.visitEnd();
        return cw.toByteArray();
    }
}
