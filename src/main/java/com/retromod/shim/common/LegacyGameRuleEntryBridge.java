/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import org.objectweb.asm.tree.ClassNode;

import java.util.function.Function;

/** Builds 26.4.1's game rule packet entries from the registry keys 26.4 and older passed, and reads the key back. */
public final class LegacyGameRuleEntryBridge {

    static final String ENTRY = "net/minecraft/network/protocol/game/ServerboundSetGameRulePacket$Entry";
    static final String HELPER = RebuiltApiClasses.ROOT + "minecraft/network/protocol/game/LegacyGameRuleEntries";
    static final String KEY = "Lnet/minecraft/resources/ResourceKey;";
    static final String OLD_INIT = "(" + KEY + "Ljava/lang/String;)V";
    static final String NEW_INIT = "(Lnet/minecraft/core/Holder;Ljava/lang/String;)V";
    /** The release that made the entry hold a registry holder. */
    static final String VERSION = "26.4.1";

    private LegacyGameRuleEntryBridge() {}

    public static void register(RetromodTransformer t) {
        register(t, ClassResourceInspector::read);
    }

    static void register(RetromodTransformer t, Function<String, ClassNode> host) {
        if (!hostTakesHolders(host.apply(ENTRY))) return;
        RebuiltApiClasses.registerTree(t, HELPER);
        t.registerConstructorRedirect(ENTRY, OLD_INIT, HELPER, "entry", "(" + KEY + "Ljava/lang/String;)L" + ENTRY + ";");
        t.registerMethodRedirect(ENTRY, "gameRuleKey", "()" + KEY, HELPER, "gameRuleKey", "(L" + ENTRY + ";)" + KEY, true);
    }

    /** Whether the host's entry takes a holder and lacks the key constructor; offline or unreadable, a target from 26.4.1. */
    static boolean hostTakesHolders(ClassNode entry) {
        if (entry == null) return RetromodVersion.compareMcVersions(RetromodVersion.TARGET_MC_VERSION, VERSION) >= 0;
        return has(entry, NEW_INIT) && !has(entry, OLD_INIT);
    }

    private static boolean has(ClassNode entry, String constructor) {
        return entry.methods.stream().anyMatch(m -> m.name.equals("<init>") && m.desc.equals(constructor));
    }
}
