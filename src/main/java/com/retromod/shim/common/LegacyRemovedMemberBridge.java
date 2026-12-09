/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

import java.util.function.Function;

/** Rebuilds or redirects vanilla members that mods built for 1.20 to 1.21.4 call and Minecraft removed by 1.21.11, 26.1 or 26.2. */
public final class LegacyRemovedMemberBridge {

    static final String RENDER_CALL = "com/mojang/blaze3d/pipeline/RenderCall";
    static final String RENDER_SYSTEM = "com/mojang/blaze3d/systems/RenderSystem";
    static final String LIGHTING = "com/mojang/blaze3d/platform/Lighting";
    static final String ABGR32 = "net/minecraft/util/FastColor$ABGR32";
    static final String MINECRAFT = "net/minecraft/client/Minecraft";
    static final String LIVING = "net/minecraft/world/entity/LivingEntity";
    static final String OWNABLE = "net/minecraft/world/entity/OwnableEntity";
    static final String DIRECTION = "net/minecraft/core/Direction";
    static final String BLOCK_POS = "net/minecraft/core/BlockPos";
    static final String PATCH = "net/minecraft/core/component/DataComponentPatch";
    static final String VEC3 = "net/minecraft/world/phys/Vec3";
    static final String HUMANOID = "net/minecraft/client/model/HumanoidModel";

    public static final String RENDER_CALL_STAND_IN = RebuiltApiClasses.ROOT + "minecraft/client/renderer/LegacyRenderCall";
    static final String RENDER_CALLS = RebuiltApiClasses.ROOT + "minecraft/client/renderer/LegacyRenderCalls";
    static final String ABGR = RebuiltApiClasses.ROOT + "minecraft/util/LegacyAbgr32";
    static final String CLIENT_FLAGS = RebuiltApiClasses.ROOT + "minecraft/client/LegacyClientFlags";
    static final String ENTITY_MEMBERS = RebuiltApiClasses.ROOT + "minecraft/world/entity/LegacyEntityMembers";
    static final String PATCHES = RebuiltApiClasses.ROOT + "minecraft/core/component/LegacyComponentPatches";
    static final String HUMANOIDS = RebuiltApiClasses.ROOT + "minecraft/client/model/LegacyHumanoidModels";
    static final String NAVIGATIONS = RebuiltApiClasses.ROOT + "minecraft/world/entity/ai/navigation/LegacyPathNavigations";
    static final String NAVIGATION = "net/minecraft/world/entity/ai/navigation/";
    static final String ENTITY = "net/minecraft/world/entity/Entity";
    static final String GOAL_UTILS = "net/minecraft/world/entity/ai/util/GoalUtils";
    static final String ENTITY_QUERIES = RebuiltApiClasses.ROOT + "minecraft/world/level/LegacyEntityQueries";
    static final String MOB = "net/minecraft/world/entity/Mob";
    static final String MOB_CONVERSIONS = RebuiltApiClasses.ROOT + "minecraft/world/entity/LegacyMobConversions";
    static final String SERVER_LEVEL = "net/minecraft/server/level/ServerLevel";
    static final String SERVER_PARTICLES = RebuiltApiClasses.ROOT + "minecraft/server/level/LegacyServerParticles";

    // The first host each removal was checked on. 1.21.11 is the oldest Mojang-named jar at hand, so
    // offline those members wait for it; in a game the host is read instead.
    static final String CHECKED_1_21_11 = "1.21.11";
    static final String FIRST_PATCH_LOOKUP_HOST = "26.1";
    static final String FIRST_HOST_WITHOUT_SET_ALL_VISIBLE = "26.1";
    static final String FIRST_HUD_HOST = "26.2";

    private LegacyRemovedMemberBridge() {}

    /** Mojang names: Forge and NeoForge from 1.21.11, and Fabric from 26.1. */
    public static void register(RetromodTransformer t) {
        register(t, ClassResourceInspector::read);
    }

    static void register(RetromodTransformer t, Function<String, ClassNode> host) {
        registerRenderCalls(t, host);
        // The static GUI lighting setups became Lighting.setupFor(entry) on an instance the renderer owns.
        for (String setup : new String[] {"setupFor3DItems", "setupForFlatItems", "setupForEntityInInventory"}) {
            if (lacksMethod(host, LIGHTING, setup, "()V", CHECKED_1_21_11)) {
                t.registerRemovedMethodNeutralize(LIGHTING, setup, "()V");
            }
        }
        // ARGB32 already maps onto ARGB; the ABGR order has no host class left, so it is rebuilt.
        if (lacksClass(host, ABGR32, MINECRAFT, CHECKED_1_21_11)) {
            RebuiltApiClasses.registerTree(t, ABGR);
            t.registerClassRedirect(ABGR32, ABGR);
        }
        registerEntityMembers(t, host);
        registerHumanoidModels(t, host);
        LegacyVanillaMemberBridge.register(t, host);
        LegacyRemovedVanillaTypes.register(t, host);
        if (lacksMethod(host, PATCH, "get", "(Lnet/minecraft/core/component/DataComponentType;)Ljava/util/Optional;",
                FIRST_PATCH_LOOKUP_HOST)) {
            RebuiltApiClasses.registerTree(t, PATCHES);
            t.registerMethodRedirect(PATCH, "get", "(Lnet/minecraft/core/component/DataComponentType;)Ljava/util/Optional;",
                    PATCHES, "get", "(Ljava/lang/Object;Lnet/minecraft/core/component/DataComponentType;)Ljava/util/Optional;", true);
        }
        if (lacksMethod(host, MINECRAFT, "renderNames", "()Z", FIRST_HUD_HOST)) {
            RebuiltApiClasses.registerTree(t, CLIENT_FLAGS);
            t.registerMethodRedirect(MINECRAFT, "renderNames", "()Z", CLIENT_FLAGS, "renderNames", "()Z");
        }
        registerNavigationDoors(t, host);
        registerMobGoalCalls(t, host);
        registerMobConversion(t, host);
        registerServerParticles(t, host);
        if (lacksMethod(host, BLOCK_POS, "getCenter", "()L" + VEC3 + ";", FIRST_HUD_HOST)) {
            t.registerMethodRedirect(BLOCK_POS, "getCenter", "()L" + VEC3 + ";",
                    VEC3, "atCenterOf", "(Lnet/minecraft/core/Vec3i;)L" + VEC3 + ";", true);
        }
    }

    // RenderCall was the task type RenderSystem.recordRenderCall queued for the render thread.
    private static void registerRenderCalls(RetromodTransformer t, Function<String, ClassNode> host) {
        if (!lacksClass(host, RENDER_CALL, RENDER_SYSTEM, CHECKED_1_21_11)) return;
        RebuiltApiClasses.registerTree(t, RENDER_CALLS);
        t.registerClassRedirect(RENDER_CALL, RENDER_CALL_STAND_IN);
        // Under both task names, whichever the class redirect has already applied when the call is matched.
        for (String task : new String[] {RENDER_CALL, RENDER_CALL_STAND_IN}) {
            t.registerMethodRedirect(RENDER_SYSTEM, "recordRenderCall", "(L" + task + ";)V",
                    RENDER_CALLS, "recordRenderCall", "(L" + RENDER_CALL_STAND_IN + ";)V");
        }
    }

    // Humanoid models pose themselves from a render state now; the part visibility and pose copies still have parts to act on.
    private static void registerHumanoidModels(RetromodTransformer t, Function<String, ClassNode> host) {
        boolean visibility = lacksMethod(host, HUMANOID, "setAllVisible", "(Z)V", FIRST_HOST_WITHOUT_SET_ALL_VISIBLE);
        String copy = "(L" + HUMANOID + ";)V";
        boolean poses = lacksMethod(host, HUMANOID, "copyPropertiesTo", copy, CHECKED_1_21_11);
        if (visibility || poses) RebuiltApiClasses.registerTree(t, HUMANOIDS);
        if (visibility) {
            t.registerMethodRedirect(HUMANOID, "setAllVisible", "(Z)V",
                    HUMANOIDS, "setAllVisible", "(Ljava/lang/Object;Z)V", true);
        }
        if (poses) {
            t.registerMethodRedirect(HUMANOID, "copyPropertiesTo", copy,
                    HUMANOIDS, "copyPropertiesTo", "(Ljava/lang/Object;Ljava/lang/Object;)V", true);
        }
    }

    // The ground and flying navigations kept their door settings on the node evaluator, where a mob sets them as it is built.
    private static void registerNavigationDoors(RetromodTransformer t, Function<String, ClassNode> host) {
        String[][] calls = {{"setCanPassDoors", "(Z)V"}, {"canPassDoors", "()Z"}, {"canOpenDoors", "()Z"}};
        for (String kind : new String[] {"GroundPathNavigation", "FlyingPathNavigation"}) {
            String owner = NAVIGATION + kind;
            for (String[] call : calls) {
                if (!lacksMethod(host, owner, call[0], call[1], CHECKED_1_21_11)) continue;
                RebuiltApiClasses.registerTree(t, NAVIGATIONS);
                String helperDesc = "(L" + NAVIGATION + "PathNavigation;" + call[1].substring(1);
                t.registerMethodRedirect(owner, call[0], call[1], NAVIGATIONS, call[0], helperDesc, true);
                t.registerInheritedMethodRedirect(owner, call[0], call[1], NAVIGATIONS, call[0], helperDesc);
            }
        }
    }

    // Calls a mob's goals make every tick, which crash the server once such a mob exists.
    private static void registerMobGoalCalls(RetromodTransformer t, Function<String, ClassNode> host) {
        // A bubble column is water to isInWater, so the old check keeps its answer.
        if (lacksMethod(host, ENTITY, "isInWaterOrBubble", "()Z", CHECKED_1_21_11)) {
            t.registerInheritedMethodRedirect(ENTITY, "isInWaterOrBubble", "()Z", ENTITY, "isInWater", "()Z");
        }
        String pathfinder = "Lnet/minecraft/world/entity/PathfinderMob;";
        if (lacksMethod(host, GOAL_UTILS, "mobRestricted", "(" + pathfinder + "I)Z", CHECKED_1_21_11)) {
            t.registerConvertingRedirect(GOAL_UTILS, "mobRestricted", "(" + pathfinder + "I)Z",
                    GOAL_UTILS, "mobRestricted", "(" + pathfinder + "D)Z", org.objectweb.asm.Opcodes.I2D, 0);
        }
        // 1.21.2 moved the nearest-entity lookups to the server level, where a call that names it still links.
        String conditions = "Lnet/minecraft/world/entity/ai/targeting/TargetingConditions;Lnet/minecraft/world/entity/LivingEntity;DDD";
        String living = "Lnet/minecraft/world/entity/LivingEntity;";
        String getter = "net/minecraft/world/level/EntityGetter";
        for (String nearest : new String[] {"(Ljava/util/List;" + conditions + ")" + living,
                "(Ljava/lang/Class;" + conditions + "Lnet/minecraft/world/phys/AABB;)" + living}) {
            if (!lacksMethod(host, getter, "getNearestEntity", nearest, CHECKED_1_21_11)) continue;
            RebuiltApiClasses.registerTree(t, ENTITY_QUERIES);
            String helper = "(Ljava/lang/Object;" + nearest.substring(1);
            for (String owner : new String[] {getter, "net/minecraft/world/level/Level"}) {
                t.registerMethodRedirect(owner, "getNearestEntity", nearest, ENTITY_QUERIES, "getNearestEntity", helper, true);
            }
        }
    }

    // A mob that turns into another type in place.
    private static void registerMobConversion(RetromodTransformer t, Function<String, ClassNode> host) {
        String convert = "(Lnet/minecraft/world/entity/EntityType;Z)L" + MOB + ";";
        if (!lacksMethod(host, MOB, "convertTo", convert, CHECKED_1_21_11)) return;
        RebuiltApiClasses.registerTree(t, MOB_CONVERSIONS);
        String helper = "(L" + MOB + ";" + convert.substring(1);
        t.registerMethodRedirect(MOB, "convertTo", convert, MOB_CONVERSIONS, "convertTo", helper, true);
        t.registerInheritedMethodRedirect(MOB, "convertTo", convert, MOB_CONVERSIONS, "convertTo", helper);
    }

    // Particles sent to one player, with the single distance flag 1.21.4 split in two.
    private static void registerServerParticles(RetromodTransformer t, Function<String, ClassNode> host) {
        String send = "(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/core/particles/ParticleOptions;ZDDDIDDDD)Z";
        if (!lacksMethod(host, SERVER_LEVEL, "sendParticles", send, CHECKED_1_21_11)) return;
        RebuiltApiClasses.registerTree(t, SERVER_PARTICLES);
        t.registerMethodRedirect(SERVER_LEVEL, "sendParticles", send, SERVER_PARTICLES, "sendParticles",
                "(L" + SERVER_LEVEL + ";" + send.substring(1), true);
    }

    private static void registerEntityMembers(RetromodTransformer t, Function<String, ClassNode> host) {
        boolean armorSlots = lacksMethod(host, LIVING, "getArmorSlots", "()Ljava/lang/Iterable;", CHECKED_1_21_11);
        boolean ownerId = lacksMethod(host, OWNABLE, "getOwnerUUID", "()Ljava/util/UUID;", CHECKED_1_21_11);
        // 1.20.5 moved getHandSlots() from Entity down to LivingEntity, and a later host dropped it there too.
        boolean entityHands = lacksMethod(host, ENTITY, "getHandSlots", "()Ljava/lang/Iterable;", CHECKED_1_21_11);
        boolean livingHands = lacksMethod(host, LIVING, "getHandSlots", "()Ljava/lang/Iterable;", CHECKED_1_21_11);
        if (armorSlots || ownerId || entityHands || livingHands) RebuiltApiClasses.registerTree(t, ENTITY_MEMBERS);
        if (armorSlots) {
            t.registerMethodRedirect(LIVING, "getArmorSlots", "()Ljava/lang/Iterable;",
                    ENTITY_MEMBERS, "getArmorSlots", "(Ljava/lang/Object;)Ljava/lang/Iterable;", true);
        }
        if (entityHands) {
            t.registerMethodRedirect(ENTITY, "getHandSlots", "()Ljava/lang/Iterable;",
                    ENTITY_MEMBERS, "getHandSlots", "(Ljava/lang/Object;)Ljava/lang/Iterable;", true);
        }
        if (livingHands) {
            t.registerMethodRedirect(LIVING, "getHandSlots", "()Ljava/lang/Iterable;",
                    ENTITY_MEMBERS, "getHandSlots", "(Ljava/lang/Object;)Ljava/lang/Iterable;", true);
        }
        // Whether this side runs the entity's movement kept its meaning under a new name by 1.21.11.
        if (lacksMethod(host, ENTITY, "isControlledByLocalInstance", "()Z", CHECKED_1_21_11)
                && hasMethod(host, ENTITY, "isLocalInstanceAuthoritative", "()Z", CHECKED_1_21_11)) {
            t.registerInheritedMethodRedirect(ENTITY, "isControlledByLocalInstance", "()Z",
                    ENTITY, "isLocalInstanceAuthoritative", "()Z");
        }
        if (ownerId) {
            t.registerMethodRedirect(OWNABLE, "getOwnerUUID", "()Ljava/util/UUID;",
                    ENTITY_MEMBERS, "getOwnerUUID", "(Ljava/lang/Object;)Ljava/util/UUID;", true);
        }
        // Direction.getNearest(Vec3) kept its job under a new name.
        String nearest = "(L" + VEC3 + ";)L" + DIRECTION + ";";
        if (lacksMethod(host, DIRECTION, "getNearest", nearest, CHECKED_1_21_11)) {
            t.registerMethodRedirect(DIRECTION, "getNearest", nearest, DIRECTION, "getApproximateNearest", nearest);
        }
    }

    /** Whether the host lacks {@code owner.name(desc)}; with no host to read, whether the target is {@code firstHost} or newer. */
    static boolean lacksMethod(Function<String, ClassNode> host, String owner, String name, String desc, String firstHost) {
        ClassNode node = host.apply(owner);
        if (node == null) return targetAtLeast(firstHost);
        for (MethodNode method : node.methods) {
            if (method.name.equals(name) && method.desc.equals(desc)) return false;
        }
        return true;
    }

    /** Whether the host has {@code owner.name(desc)}; with no host to read, whether the target is {@code firstHost} or newer. */
    static boolean hasMethod(Function<String, ClassNode> host, String owner, String name, String desc, String firstHost) {
        ClassNode node = host.apply(owner);
        if (node == null) return targetAtLeast(firstHost);
        for (MethodNode method : node.methods) {
            if (method.name.equals(name) && method.desc.equals(desc)) return true;
        }
        return false;
    }

    /** Whether the host lacks {@code name}, read only when {@code anchor} shows host classes are readable. */
    static boolean lacksClass(Function<String, ClassNode> host, String name, String anchor, String firstHost) {
        if (host.apply(anchor) == null) return targetAtLeast(firstHost);
        return host.apply(name) == null;
    }

    private static boolean targetAtLeast(String version) {
        return RetromodVersion.compareMcVersions(RetromodVersion.TARGET_MC_VERSION, version) >= 0;
    }
}
