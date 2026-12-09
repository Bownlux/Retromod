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

/** Answers the 1.21.1 {@code EntityType} load and lookup by saved data through the ones the host has. */
public final class LegacyEntityLoadBridge {

    static final String ENTITY_TYPE = "net/minecraft/world/entity/EntityType";
    private static final String TAG_AND_LEVEL = "(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/world/level/Level;";
    private static final String RESULT = ")Lnet/minecraft/world/entity/Entity;";
    static final String OLD = TAG_AND_LEVEL + "Ljava/util/function/Function;" + RESULT;
    static final String REASON = TAG_AND_LEVEL + "Lnet/minecraft/world/entity/EntitySpawnReason;Lnet/minecraft/world/entity/EntityProcessor;" + RESULT;
    static final String REQUEST = TAG_AND_LEVEL + "Lnet/minecraft/world/entity/EntitySpawnRequest;Lnet/minecraft/world/entity/EntityProcessor;" + RESULT;
    static final String REASON_LOADS = RebuiltApiClasses.ROOT + "minecraft/world/entity/LegacyEntityLoads";
    static final String REQUEST_LOADS = RebuiltApiClasses.ROOT + "minecraft/world/entity/LegacyEntityLoadRequests";
    static final String TYPES = RebuiltApiClasses.ROOT + "minecraft/world/entity/LegacyEntityTypes";
    static final String BY_TAG = "(Lnet/minecraft/nbt/CompoundTag;)Ljava/util/Optional;";
    // The first hosts each shape was read on; 1.21.11 is the oldest Mojang-named jar at hand.
    static final String FIRST_REASON_HOST = "1.21.11";
    static final String FIRST_REQUEST_HOST = "26.2";

    private LegacyEntityLoadBridge() {}

    public static void register(RetromodTransformer t) {
        register(t, ClassResourceInspector::read);
    }

    static void register(RetromodTransformer t, Function<String, ClassNode> host) {
        ClassNode entityType = host.apply(ENTITY_TYPE);
        String helper = helperFor(entityType);
        if (helper != null) {
            RebuiltApiClasses.registerTree(t, helper);
            t.registerMethodRedirect(ENTITY_TYPE, "loadEntityRecursive", OLD, helper, "loadEntityRecursive", OLD);
        }
        // The type lookup by a saved tag went too; the rebuilt one reads the registry by Identifier. LegacyCommonMembersBridge
        // answers byString(id) where it went.
        boolean identifiers = entityType == null
                ? RetromodVersion.compareMcVersions(RetromodVersion.TARGET_MC_VERSION, FIRST_REASON_HOST) >= 0
                : host.apply("net/minecraft/resources/Identifier") != null;
        if (!identifiers || (entityType != null && declaresMethod(entityType, "by", BY_TAG))) return;
        RebuiltApiClasses.registerTree(t, TYPES);
        t.registerMethodRedirect(ENTITY_TYPE, "by", BY_TAG, TYPES, "by", BY_TAG);
    }

    /** The helper whose call links on the host, or null where the old load still exists or neither shape does. */
    static String helperFor(ClassNode entityType) {
        if (entityType == null) {
            String host = RetromodVersion.TARGET_MC_VERSION;
            if (RetromodVersion.compareMcVersions(host, FIRST_REQUEST_HOST) >= 0) return REQUEST_LOADS;
            return RetromodVersion.compareMcVersions(host, FIRST_REASON_HOST) >= 0 ? REASON_LOADS : null;
        }
        if (declares(entityType, OLD)) return null;
        if (declares(entityType, REQUEST)) return REQUEST_LOADS;
        return declares(entityType, REASON) ? REASON_LOADS : null;
    }

    private static boolean declares(ClassNode node, String desc) {
        return declaresMethod(node, "loadEntityRecursive", desc);
    }

    private static boolean declaresMethod(ClassNode node, String name, String desc) {
        return node.methods.stream().anyMatch(m -> m.name.equals(name) && m.desc.equals(desc));
    }
}
