/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.mixin;

import com.retromod.core.FuzzyMethodResolver;
import com.retromod.util.McReflect;
import org.objectweb.asm.Opcodes;

import java.util.ArrayList;
import java.util.List;

/** Methods NeoForge patches into vanilla classes, for an index that holds only the vanilla jar, as the offline CLI has. */
final class MixinLoaderPatchedMembers {

    /** A patched method, listed only where the vanilla index has {@code anchor}, the vanilla shape the patch sits beside. */
    record Patched(String owner, String name, String desc, String anchor) {}

    private static final String EXTRACTOR = "net/minecraft/client/gui/GuiGraphicsExtractor";
    private static final String TOOLTIP_HEAD = "(Lnet/minecraft/client/gui/Font;Ljava/util/List;II"
            + "Lnet/minecraft/client/gui/screens/inventory/tooltip/ClientTooltipPositioner;Lnet/minecraft/resources/Identifier;";

    // NeoForge 26.4.0.0-beta keeps its tooltip overload that takes the hovered stack beside vanilla's and gives it vanilla
    // 26.4's int, how many lines come before the gap (read from the installer's binary patch of GuiGraphicsExtractor).
    // Vanilla's int overload is the anchor, so a 26.3 index, whose tooltip takes a boolean, never gains it.
    private static final List<Patched> NEOFORGE = List.of(
            new Patched(EXTRACTOR, "tooltip", TOOLTIP_HEAD + "ILnet/minecraft/world/item/ItemStack;)V", TOOLTIP_HEAD + "I)V"));

    private MixinLoaderPatchedMembers() {}

    /** The owner's declared methods, with the NeoForge patches the index lacks when Retromod translates for NeoForge. */
    static List<FuzzyMethodResolver.MethodInfo> declaredMethods(FuzzyMethodResolver host, String owner) {
        List<FuzzyMethodResolver.MethodInfo> methods = new ArrayList<>(host.getDeclaredMethods(owner));
        for (Patched patched : missing(host, owner)) {
            methods.add(new FuzzyMethodResolver.MethodInfo(owner, patched.name(), patched.desc(), 0, Opcodes.ACC_PUBLIC));
        }
        return methods;
    }

    /** Whether the owner has the method on the host, counting the NeoForge patches an unpatched index lacks. */
    static boolean hasMethod(FuzzyMethodResolver host, String owner, String name, String desc) {
        if (host.hasMethod(owner, name, desc)) return true;
        for (Patched patched : missing(host, owner)) if (patched.name().equals(name) && patched.desc().equals(desc)) return true;
        return false;
    }

    /** Whether NeoForge's patch is the source of this method, whichever index holds it. */
    static boolean isListed(String owner, String name, String desc) {
        for (Patched patched : NEOFORGE) {
            if (patched.owner().equals(owner) && patched.name().equals(name) && patched.desc().equals(desc)) return true;
        }
        return false;
    }

    /** The listed patches of this owner the index lacks; none off NeoForge, or when the index already shows NeoForge's patches. */
    private static List<Patched> missing(FuzzyMethodResolver host, String owner) {
        if (!McReflect.isNeoForge() || showsLoaderPatches(host)) return List.of();
        List<Patched> found = new ArrayList<>();
        for (Patched patched : NEOFORGE) {
            if (patched.owner().equals(owner) && host.hasMethod(owner, patched.name(), patched.anchor())
                    && !host.hasMethod(owner, patched.name(), patched.desc())) {
                found.add(patched);
            }
        }
        return found;
    }

    /** Whether the index was built from the patched game, where NeoForge puts its extension interface on Item. */
    private static boolean showsLoaderPatches(FuzzyMethodResolver host) {
        return host.directSupertypes("net/minecraft/world/item/Item").stream().anyMatch(type -> type.startsWith("net/neoforged/"));
    }
}
