/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.fabric;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.shim.common.RebuiltApiClasses;
import org.objectweb.asm.tree.ClassNode;

/** Sends Fabric API's old per-stack recipe remainder to the crafting remainder Fabric API 26.x answers per stack. */
public final class FabricRecipeRemainderBridge {

    static final String STACK = "net/minecraft/world/item/ItemStack";
    static final String FABRIC_STACK = "net/fabricmc/fabric/api/item/v1/FabricItemStack";
    static final String HELPER = RebuiltApiClasses.ROOT + "fabric/item/LegacyFabricItemStacks";
    static final String OLD_DESC = "()L" + STACK + ";";
    static final String HELPER_DESC = "(Ljava/lang/Object;)L" + STACK + ";";

    private FabricRecipeRemainderBridge() {}

    /** Registers where the host's Fabric API keeps the remainder as a template and no longer has the old call. */
    public static void register(RetromodTransformer transformer) {
        if (!hostAnswersWithTemplate()) return;
        RebuiltApiClasses.registerTree(transformer, HELPER);
        // A mod names the stack, which the interface is injected into, or the interface itself.
        for (String owner : new String[]{STACK, FABRIC_STACK}) {
            transformer.registerMethodRedirect(owner, "getRecipeRemainder", OLD_DESC, HELPER, "getRecipeRemainder", HELPER_DESC, true);
        }
    }

    static boolean hostAnswersWithTemplate() {
        ClassNode stack = ClassResourceInspector.read(FABRIC_STACK);
        // Offline the host classes are not readable, so the host version decides: 26.1 keeps remainders as templates.
        if (stack == null) return RetromodVersion.compareMcVersions(RetromodVersion.TARGET_MC_VERSION, "26.1") >= 0;
        boolean old = stack.methods.stream().anyMatch(m -> m.name.equals("getRecipeRemainder") && m.desc.equals(OLD_DESC));
        boolean template = stack.methods.stream().anyMatch(m -> m.name.equals("getCraftingRemainder")
                && m.desc.equals("()Lnet/minecraft/world/item/ItemStackTemplate;"));
        return !old && template;
    }
}
