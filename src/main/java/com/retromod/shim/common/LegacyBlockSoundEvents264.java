/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.objectweb.asm.Opcodes.*;

/** 26.3's block sound events, such as {@code SoundEvents.WOOD_BREAK}, which 26.4 folded into one collection per material. */
public final class LegacyBlockSoundEvents264 {

    static final String GETTERS = "com/retromod/generated/LegacyBlockSoundEvents264";
    private static final String SOUND_EVENTS = "net/minecraft/sounds/SoundEvents";
    private static final String COLLECTION = "net/minecraft/world/level/block/sounds/BlockSoundCollection";
    private static final String SOUND_HOLDERS = RebuiltApiClasses.ROOT + "minecraft/sounds/LegacySoundHolders";
    private static final String SOUND_EVENT = "Lnet/minecraft/sounds/SoundEvent;";
    // An old field was MATERIAL_KIND; the kind picks the collection's slot.
    private static final String[][] KINDS = {
        {"BREAK", "breakSound"}, {"STEP", "stepSound"}, {"PLACE", "placeSound"}, {"HIT", "hitSound"}, {"FALL", "fallSound"},
    };
    // 26.4 still declares these as plain events, so reads keep the real field.
    private static final Set<String> STILL_DECLARED = Set.of("CROP_BREAK", "DRIED_GHAST_PLACE", "NETHER_WART_BREAK");
    // The collections 26.4's SoundEvents declares, from the 26.4 client jar. 586 of the names they make were 26.3
    // fields; the rest never existed, so nothing compiled against 26.3 reads them.
    private static final String MATERIALS =
            "AMETHYST_BLOCK AMETHYST_CLUSTER ANCIENT_DEBRIS ANVIL AZALEA AZALEA_LEAVES BAMBOO BAMBOO_SAPLING "
            + "BAMBOO_WOOD BAMBOO_WOOD_HANGING_SIGN BASALT BIG_DRIPLEAF BLUE_ICE BONE_BLOCK BRITTLE_ICE CACTUS_FLOWER "
            + "CALCITE CANDLE CAVE_VINES CHAIN CHERRY_LEAVES CHERRY_SAPLING CHERRY_WOOD CHERRY_WOOD_HANGING_SIGN "
            + "CHISELED_BOOKSHELF CHISELED_SOULSHALE CINNABAR COBWEB COPPER COPPER_BULB COPPER_GOLEM_STATUE "
            + "COPPER_GRATE CORAL_BLOCK CREAKING_HEART CROP DECORATED_POT DECORATED_POT_CRACKED DEEPSLATE "
            + "DEEPSLATE_BRICKS DEEPSLATE_TILES DRIED_GHAST DRIPSTONE_BLOCK FLOWERING_AZALEA FROGLIGHT FROGSPAWN "
            + "FROSTED_ICE FUNGUS GILDED_BLACKSTONE GLASS GLOW_LICHEN GRASS GRAVEL HANGING_ROOTS HANGING_SIGN HARD_CROP "
            + "HEAVY_CORE HONEY_BLOCK ICE ICE_CRYSTAL ICICLE IRON LADDER LANTERN LARGE_AMETHYST_BUD LEAF_LITTER "
            + "LILY_PAD LODESTONE MANGROVE_ROOTS MEDIUM_AMETHYST_BUD METAL MOSS MOSS_CARPET MUD MUDDY_MANGROVE_ROOTS "
            + "MUD_BRICKS NETHERITE_BLOCK NETHERRACK NETHER_BRICKS NETHER_GOLD_ORE NETHER_ORE NETHER_SPROUTS "
            + "NETHER_WART NETHER_WOOD NETHER_WOOD_HANGING_SIGN NYLIUM PACKED_ICE PACKED_MUD PINK_PETALS "
            + "POINTED_DRIPSTONE POLISHED_DEEPSLATE POLISHED_TUFF POPLAR_LEAVES POTENT_SULFUR POWDER_SNOW RED_SHRUB "
            + "RESIN RESIN_BRICKS ROOTED_DIRT ROOTS SAND SCAFFOLDING SCULK SCULK_CATALYST SCULK_SENSOR SCULK_SHRIEKER "
            + "SCULK_VEIN SHELF SHELF_MUSHROOM SHROOMLIGHT SLIME_BLOCK SMALL_AMETHYST_BUD SMALL_DRIPLEAF SNOW SOUL_SAND "
            + "SOUL_SOIL SPAWNER SPONGE SPORE_BLOSSOM STEM STONE STRAW_BED SULFUR SULFUR_SPIKE SUSPICIOUS_GRAVEL "
            + "SUSPICIOUS_SAND SWEET_BERRY_BUSH TRIAL_SPAWNER TUFF TUFF_BRICKS VAULT VINE WART_BLOCK WEEPING_VINES "
            + "WET_GRASS WET_SPONGE WOOD WOOL ";

    private LegacyBlockSoundEvents264() {}

    public static void register(RetromodTransformer t) {
        RebuiltApiClasses.registerTree(t, SOUND_HOLDERS);
        t.registerSyntheticClass(GETTERS, generate());
        for (Slot slot : slots()) {
            t.registerStandInStaticFieldBridge(SOUND_EVENTS, slot.field(), GETTERS, slot.field(), "()" + SOUND_EVENT);
        }
    }

    /** One static getter per old field, named after it, reading its slot of the material's collection. */
    public static byte[] generate() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_FINAL | ACC_SUPER, GETTERS, null, "java/lang/Object", null);
        for (Slot slot : slots()) {
            MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, slot.field(), "()" + SOUND_EVENT, null, null);
            mv.visitCode();
            mv.visitFieldInsn(GETSTATIC, SOUND_EVENTS, slot.material(), "L" + COLLECTION + ";");
            mv.visitMethodInsn(INVOKEVIRTUAL, COLLECTION, slot.accessor(), "()Ljava/lang/Object;", false);
            mv.visitMethodInsn(INVOKESTATIC, SOUND_HOLDERS, "blockSound", "(Ljava/lang/Object;)" + SOUND_EVENT, false);
            mv.visitInsn(ARETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** An old field and where 26.4 keeps its sound. */
    record Slot(String field, String material, String accessor) {}

    static List<Slot> slots() {
        List<Slot> slots = new ArrayList<>();
        for (String material : MATERIALS.trim().split(" ")) {
            for (String[] kind : KINDS) {
                String field = material + "_" + kind[0];
                if (!STILL_DECLARED.contains(field)) slots.add(new Slot(field, material, kind[1]));
            }
        }
        return slots;
    }
}
