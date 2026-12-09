/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;

import static org.objectweb.asm.Opcodes.INVOKEVIRTUAL;
import static org.objectweb.asm.Opcodes.SWAP;

/** Item calls 26.4 reshaped: spawn egg and boat entity types read from the item's properties, and the bootstrap tag lookup. */
public final class LegacyItems264 {

    static final String PROPERTIES = LegacyItemConstructorBridge.ITEM_PROPERTIES;
    static final String SPAWN_EGG = "net/minecraft/world/item/SpawnEggItem";
    static final String TYPED_ENTITY_DATA = "net/minecraft/world/item/component/TypedEntityData";
    static final String BUILT_IN_REGISTRIES = "net/minecraft/core/registries/BuiltInRegistries";
    static final String BOAT_ITEMS = RebuiltApiClasses.ROOT + "minecraft/world/item/LegacyBoatItems";
    static final String REGISTRY_CALLS = RebuiltApiClasses.ROOT + "minecraft/core/registries/LegacyBuiltInRegistries";
    static final String SPAWNS_DESC = LegacyItemConstructorBridge.SPAWNS_DESC;
    static final String GET_TYPE_DESC = "(Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/world/entity/EntityType;";
    static final String BOOTSTRAP_LOOKUP_DESC = "(Lnet/minecraft/core/Registry;)Lnet/minecraft/core/HolderGetter;";

    private LegacyItems264() {}

    /** Registers the 26.4 repairs; inside the host-code window they reach Retromod's own classes as well as mods. */
    public static void register(RetromodTransformer t) {
        registerSpawnEggs(t);
        registerBoats(t);
        registerBootstrapLookup(t);
    }

    private static void registerSpawnEggs(RetromodTransformer t) {
        // Properties.spawnEgg(type) became spawns(type), which fills the same entity data component.
        t.registerMethodRedirect(PROPERTIES, "spawnEgg", SPAWNS_DESC, PROPERTIES, "spawns", SPAWNS_DESC);
        // The static SpawnEggItem.getType(stack) became TypedEntityData.getType(stack), which reads that component.
        t.registerMethodRedirect(SPAWN_EGG, "getType", GET_TYPE_DESC, TYPED_ENTITY_DATA, "getType", GET_TYPE_DESC);
        // Before 26.1 getType was an instance method; the static target has no place for its receiver.
        t.limitRedirectToStaticCalls(SPAWN_EGG, "getType", GET_TYPE_DESC);
    }

    // BoatItem(type, properties) lost the type: the item places the entity its properties' entity data names.
    private static void registerBoats(RetromodTransformer t) {
        RebuiltApiClasses.registerTree(t, BOAT_ITEMS);
        String boat = LegacyItemConstructorBridge.BOAT_ITEM;
        String typedDesc = LegacyItemConstructorBridge.NEW_BOAT_DESC;
        t.registerConstructorRedirect(boat, typedDesc, BOAT_ITEMS, "create", typedDesc.replace(")V", ")L" + boat + ";"));
        // A subclass's super(type, properties) passes the properties with the type put on them.
        t.registerSuperConstructorAdapter(boat, typedDesc, LegacyItemConstructorBridge.PROPERTIES_BOAT_DESC, mv -> {
            mv.visitInsn(SWAP);
            mv.visitMethodInsn(INVOKEVIRTUAL, PROPERTIES, "spawns", SPAWNS_DESC, false);
        });
    }

    // BuiltInRegistries.acquireBootstrapRegistrationLookup is gone; the writable registry still makes the same lookup.
    private static void registerBootstrapLookup(RetromodTransformer t) {
        RebuiltApiClasses.registerTree(t, REGISTRY_CALLS);
        t.registerMethodRedirect(BUILT_IN_REGISTRIES, "acquireBootstrapRegistrationLookup", BOOTSTRAP_LOOKUP_DESC,
                REGISTRY_CALLS, "acquireBootstrapRegistrationLookup", BOOTSTRAP_LOOKUP_DESC);
    }
}
