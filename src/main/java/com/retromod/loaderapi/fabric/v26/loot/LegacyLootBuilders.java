/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26.loot;

import com.retromod.loaderapi.fabric.v26.HostLink;
import com.retromod.loaderapi.fabric.v26.HostLink.Member;

import java.lang.invoke.MethodHandle;
import java.util.Collection;

/** Old Fabric API loot builder calls that reach the host's v3 builder methods. */
public final class LegacyLootBuilders {

    private static final String LOOT = "net/minecraft/world/level/storage/loot/";
    private static final String V3 = "net/fabricmc/fabric/api/loot/v3/";
    private static final String POOL = "L" + LOOT + "LootPool;";
    private static final String POOL_BUILDER = "L" + LOOT + "LootPool$Builder;";
    private static final String TABLE = "L" + LOOT + "LootTable;";
    private static final String TABLE_BUILDER = "L" + LOOT + "LootTable$Builder;";
    private static final String ENTRY = "L" + LOOT + "entries/LootPoolEntryContainer;";
    private static final String CONDITION = "L" + LOOT + "predicates/LootItemCondition;";
    private static final String FUNCTION = "L" + LOOT + "functions/LootItemFunction;";
    private static final String COLLECTION = "Ljava/util/Collection;";

    // Fabric API injects the v3 builder interfaces into the vanilla builders, so a call written against a vanilla
    // builder is made through the v3 interface.
    static final Member POOL_ADD = Member.virtual(V3 + "FabricLootPoolBuilder", "add", "(" + ENTRY + ")" + POOL_BUILDER);
    static final Member POOL_ADD_ALL = Member.virtual(V3 + "FabricLootPoolBuilder", "add",
            "(" + COLLECTION + ")" + POOL_BUILDER);
    static final Member POOL_WHEN = Member.virtual(V3 + "FabricLootPoolBuilder", "when",
            "(" + CONDITION + ")" + POOL_BUILDER);
    static final Member POOL_WHEN_ALL = Member.virtual(V3 + "FabricLootPoolBuilder", "when",
            "(" + COLLECTION + ")" + POOL_BUILDER);
    static final Member POOL_APPLY = Member.virtual(V3 + "FabricLootPoolBuilder", "apply",
            "(" + FUNCTION + ")" + POOL_BUILDER);
    static final Member POOL_COPY = Member.staticMethod(V3 + "FabricLootPoolBuilder", "copyOf",
            "(" + POOL + ")" + POOL_BUILDER);
    static final Member TABLE_POOL = Member.virtual(V3 + "FabricLootTableBuilder", "pool",
            "(" + POOL + ")" + TABLE_BUILDER);
    static final Member TABLE_POOLS = Member.virtual(V3 + "FabricLootTableBuilder", "pools",
            "(" + COLLECTION + ")" + TABLE_BUILDER);
    static final Member TABLE_APPLY = Member.virtual(V3 + "FabricLootTableBuilder", "apply",
            "(" + FUNCTION + ")" + TABLE_BUILDER);
    static final Member TABLE_APPLY_ALL = Member.virtual(V3 + "FabricLootTableBuilder", "apply",
            "(" + COLLECTION + ")" + TABLE_BUILDER);
    static final Member TABLE_COPY = Member.staticMethod(V3 + "FabricLootTableBuilder", "copyOf",
            "(" + TABLE + ")" + TABLE_BUILDER);

    private LegacyLootBuilders() {}

    /** Adds a built entry to a pool builder: v1 {@code withEntry} and v2 {@code with}. */
    public static Object addEntry(Object poolBuilder, Object entry) {
        return call(POOL_ADD, poolBuilder, entry);
    }

    /** Adds built entries to a pool builder: v2 {@code with(Collection)}. */
    public static Object addEntries(Object poolBuilder, Collection<?> entries) {
        return call(POOL_ADD_ALL, poolBuilder, entries);
    }

    /** Adds a built condition to a pool builder: v1 {@code withCondition} and v2 {@code conditionally}. */
    public static Object addCondition(Object poolBuilder, Object condition) {
        return call(POOL_WHEN, poolBuilder, condition);
    }

    /** Adds built conditions to a pool builder: v2 {@code conditionally(Collection)}. */
    public static Object addConditions(Object poolBuilder, Collection<?> conditions) {
        return call(POOL_WHEN_ALL, poolBuilder, conditions);
    }

    /** Adds a built function to a pool builder: v1 {@code withFunction}. */
    public static Object addPoolFunction(Object poolBuilder, Object function) {
        return call(POOL_APPLY, poolBuilder, function);
    }

    /** A pool builder holding a copy of {@code pool}: v1 {@code FabricLootPoolBuilder.of}. */
    public static Object copyPool(Object pool) {
        return call(POOL_COPY, pool);
    }

    /** Adds a built pool to a table builder: v1 {@code withPool}. */
    public static Object addPool(Object tableBuilder, Object pool) {
        return call(TABLE_POOL, tableBuilder, pool);
    }

    /** Adds built pools to a table builder: v1 {@code withPools}. */
    public static Object addPools(Object tableBuilder, Collection<?> pools) {
        return call(TABLE_POOLS, tableBuilder, pools);
    }

    /** Adds a built function to a table builder: v1 {@code withFunction}. */
    public static Object addTableFunction(Object tableBuilder, Object function) {
        return call(TABLE_APPLY, tableBuilder, function);
    }

    /** Adds built functions to a table builder: v1 {@code withFunctions}. */
    public static Object addTableFunctions(Object tableBuilder, Collection<?> functions) {
        return call(TABLE_APPLY_ALL, tableBuilder, functions);
    }

    /** A table builder holding a copy of {@code table}: v1 {@code FabricLootSupplierBuilder.of}. */
    public static Object copyTable(Object table) {
        return call(TABLE_COPY, table);
    }

    private static Object call(Member member, Object... args) {
        MethodHandle handle = HostLink.require(member);
        try {
            return handle.asFixedArity().invokeWithArguments(args);
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalStateException("A host call failed: " + handle, e);
        }
    }
}
