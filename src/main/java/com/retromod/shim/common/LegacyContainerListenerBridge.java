/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.core.SyntheticEmbedder;
import com.retromod.shim.common.embedded.LegacyLog;
import org.objectweb.asm.tree.ClassNode;

import java.util.function.Function;

/** Keeps an old mod's {@code SimpleContainer} listeners working on 26.1 and newer, which took them off the container. */
public final class LegacyContainerListenerBridge {

    static final String SIMPLE = "net/minecraft/world/SimpleContainer";
    static final String OLD_LISTENER = "net/minecraft/world/ContainerListener";
    // A Fabric mod's name for it, which the 26.x name table has no entry for, since the class is gone.
    static final String FABRIC_LISTENER = "net/minecraft/class_1265";
    static final String LISTENED = RebuiltApiClasses.ROOT + "minecraft/world/LegacyListenedContainer";
    static final String LISTENER = RebuiltApiClasses.ROOT + "minecraft/world/LegacyContainerListener";
    static final String FIRST_HOST = "26.1";

    private LegacyContainerListenerBridge() {}

    public static void register(RetromodTransformer t) {
        register(t, ClassResourceInspector::read);
    }

    static void register(RetromodTransformer t, Function<String, ClassNode> host) {
        if (!hostDropsListeners(host)) return;
        RebuiltApiClasses.registerTree(t, LISTENED);
        // A listener that fails to link is skipped with a note in the log.
        SyntheticEmbedder.registerClassResource(t, LegacyServerLevelOverrideAdapter.LEGACY_LOG, LegacyLog.class);
        t.registerClassRedirect(OLD_LISTENER, LISTENER);
        t.registerClassRedirect(FABRIC_LISTENER, LISTENER);
        // The containers an old mod makes, and the ones it extends, can tell listeners again.
        String items = "[Lnet/minecraft/world/item/ItemStack;";
        t.registerConstructorRedirect(SIMPLE, "(I)V", LISTENED, "create", "(I)L" + SIMPLE + ";");
        t.registerConstructorRedirect(SIMPLE, "(" + items + ")V", LISTENED, "create", "(" + items + ")L" + SIMPLE + ";");
        t.registerSuperclassRebaseSkippingMixins(SIMPLE, LISTENED);
        String listen = "(L" + LISTENER + ";)V";
        String helper = "(L" + SIMPLE + ";L" + LISTENER + ";)V";
        // A call may name a game container built on SimpleContainer, such as the player's ender chest.
        for (String name : new String[] {"addListener", "removeListener"}) {
            t.registerMethodRedirect(SIMPLE, name, listen, LISTENED, name, helper, true);
            t.registerInheritedMethodRedirect(SIMPLE, name, listen, LISTENED, name, helper);
            // A subclass's super call must not reach its own override again through the helper.
            t.registerSuperCallHelper(LISTENED, name, helper, "super" + Character.toUpperCase(name.charAt(0)) + name.substring(1));
        }
    }

    /** Whether the host's SimpleContainer has no listeners; offline, where it cannot be read, the version decides. */
    static boolean hostDropsListeners(Function<String, ClassNode> host) {
        ClassNode simple = host.apply(SIMPLE);
        if (simple == null) return RetromodVersion.compareMcVersions(RetromodVersion.TARGET_MC_VERSION, FIRST_HOST) >= 0;
        return simple.methods.stream().noneMatch(m -> m.name.equals("addListener"));
    }
}
