/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;

import static org.objectweb.asm.Opcodes.INVOKESTATIC;
import static org.objectweb.asm.Opcodes.SWAP;

/** Leaves built with 26.3's ambient sound player on 26.4, which takes an optional player and has no silent one. */
public final class LegacyLeavesSounds264 {

    static final String PLAYER = "net/minecraft/world/level/block/sounds/AmbientLeavesBlockSoundPlayer";
    static final String HELPER = RebuiltApiClasses.ROOT + "minecraft/world/level/block/sounds/LegacyLeavesSounds264";
    private static final String BLOCKS = "net/minecraft/world/level/block/";
    private static final String PROPERTIES = "Lnet/minecraft/world/level/block/state/BlockBehaviour$Properties;";

    // The leaves constructors that took the player just before the block properties, read from the 26.3 and 26.4 jars,
    // with the factory a concrete class is built through; LeavesBlock is abstract.
    static final String[][] LEAVES = {
        {"LeavesBlock", "", null},
        {"FallingParticlesLeavesBlock", "F", "falling"},
        {"UntintedParticleLeavesBlock", "FLnet/minecraft/core/particles/ParticleOptions;", "untinted"},
    };

    private LegacyLeavesSounds264() {}

    /** Registers the repairs; the 26.4 shim calls this, so 26.3 and older hosts keep their constructors. */
    public static void register(RetromodTransformer t) {
        RebuiltApiClasses.registerTree(t, HELPER);
        String player = "L" + PLAYER + ";";
        // The silent player is no player at all on 26.4.
        t.registerMethodRedirect(PLAYER, "noAmbientSound", "()" + player, HELPER, "noAmbientSound", "()" + player);
        String oldArgs = "(Ljava/util/Optional;ILjava/util/Optional;II)";
        t.registerConstructorRedirect(PLAYER, oldArgs + "V", HELPER, "create", oldArgs + player);
        t.registerMethodRedirect(PLAYER, "ambientSound", "()Ljava/util/Optional;", HELPER, "ambientSound",
                "(" + player + ")Ljava/util/Optional;", true);
        // A super call wraps the player, the value under the properties, in an Optional; null is the silent one.
        for (String[] leaves : LEAVES) {
            String oldDesc = "(" + leaves[1] + player + PROPERTIES + ")V";
            String newDesc = "(" + leaves[1] + "Ljava/util/Optional;" + PROPERTIES + ")V";
            t.registerSuperConstructorAdapter(BLOCKS + leaves[0], oldDesc, newDesc, mv -> {
                mv.visitInsn(SWAP);
                mv.visitMethodInsn(INVOKESTATIC, "java/util/Optional", "ofNullable", "(Ljava/lang/Object;)Ljava/util/Optional;", false);
                mv.visitInsn(SWAP);
            });
            // A new call or a constructor reference, such as UntintedParticleLeavesBlock::new in a codec, goes through a factory.
            if (leaves[2] != null) {
                t.registerConstructorRedirect(BLOCKS + leaves[0], oldDesc, HELPER, leaves[2],
                        oldDesc.replace(")V", ")L" + BLOCKS + leaves[0] + ";"));
            }
        }
    }
}
