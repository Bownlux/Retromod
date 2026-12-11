/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;

/** Puts 26.3's LookControl class back on 26.4, which made it an interface and kept the class as StandardLookControl. */
public final class LegacyLookControl264 {

    static final String LOOK = "net/minecraft/world/entity/ai/control/LookControl";
    static final String STANDARD = "net/minecraft/world/entity/ai/control/StandardLookControl";
    static final String HELPER = RebuiltApiClasses.ROOT + "minecraft/world/entity/ai/control/LegacyLookControls264";
    private static final String MOB = "Lnet/minecraft/world/entity/Mob;";

    private LegacyLookControl264() {}

    /** Registers the repairs; the 26.4 shim calls this, so 26.3 and older hosts keep the class. */
    public static void register(RetromodTransformer t) {
        RebuiltApiClasses.registerTree(t, HELPER);
        // A mod's own control extends the old class: StandardLookControl has the same fields, constructor and steps.
        t.registerSuperclassRebase(LOOK, STANDARD);
        t.registerConstructorRedirect(LOOK, "(" + MOB + ")V", HELPER, "create", "(" + MOB + ")L" + LOOK + ";");
        // The wanted position is one Vec3 now; each old coordinate getter reads its axis.
        for (String axis : new String[] {"X", "Y", "Z"}) {
            String name = "getWanted" + axis;
            String helperDesc = "(L" + LOOK + ";)D";
            t.registerInheritedMethodRedirect(LOOK, name, "()D", HELPER, name, helperDesc);
            t.registerMethodRedirect(LOOK, name, "()D", HELPER, name, helperDesc, true);
        }
    }
}
