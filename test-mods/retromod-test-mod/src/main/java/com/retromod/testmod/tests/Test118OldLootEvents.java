/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.tests;

import com.retromod.testmod.Test;
import com.retromod.testmod.TestResult;
import net.fabricmc.fabric.api.loot.v1.FabricLootPoolBuilder;
import net.fabricmc.fabric.api.loot.v1.event.LootTableLoadingCallback;
import net.fabricmc.fabric.api.loot.v2.LootTableEvents;
import net.minecraft.loot.LootPool;
import net.minecraft.util.Identifier;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Old loot table hooks, registered the way 1.16 to 1.20 mods register them; Test119 checks they ran. */
public final class Test118OldLootEvents implements Test {

    static final Identifier DIRT = new Identifier("minecraft", "blocks/dirt");

    /** What each old hook saw, as "hook id". */
    static final Set<String> SEEN = ConcurrentHashMap.newKeySet();

    @Override
    public String description() {
        return "old v1 and v2 loot table hooks register";
    }

    @Override
    public TestResult run() {
        // The v2 shape before 1.20.5 named the table by id and passed the resource and loot managers.
        LootTableEvents.MODIFY.register((resources, lootManager, id, builder, source) -> {
            if (!DIRT.equals(id)) return;
            SEEN.add("v2 modify " + id + " builtin " + source.isBuiltin());
            // An empty pool through the old FabricLootTableBuilder method, which 26.x injects as v3.
            builder.pool(LootPool.builder().build());
        });
        LootTableEvents.REPLACE.register((resources, lootManager, id, original, source) -> {
            if (DIRT.equals(id)) SEEN.add("v2 replace " + id);
            return null;
        });
        // The 1.16 to 1.18 event passed its own builder, which 26.x serves with the host's.
        LootTableLoadingCallback.EVENT.register((resources, lootManager, id, supplier, setter) -> {
            if (!DIRT.equals(id)) return;
            supplier.withPool(FabricLootPoolBuilder.builder().build());
            SEEN.add("v1 loading " + id);
        });
        return TestResult.success();
    }
}
