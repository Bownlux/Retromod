/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.fabric.registry;

import net.fabricmc.fabric.api.registry.VillagerInteractionRegistries;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.level.storage.loot.LootTable;

/** Old Fabric content registry calls that take a profession object or a loot table id; it links on 26.1 and newer. */
public final class LegacyFabricRegistries {

    private LegacyFabricRegistries() {}

    /** 1.20.1's {@code registerGiftLootTable(profession, id)}. */
    public static void registerGiftLootTable(VillagerProfession profession, Identifier lootTable) {
        registerGiftLootTable(profession, ResourceKey.create(Registries.LOOT_TABLE, lootTable));
    }

    /** 1.20.5's {@code registerGiftLootTable(profession, key)}: 26.x names the profession by key too. */
    public static void registerGiftLootTable(VillagerProfession profession, ResourceKey<LootTable> lootTable) {
        ResourceKey<VillagerProfession> key = BuiltInRegistries.VILLAGER_PROFESSION.getResourceKey(profession)
                .orElseThrow(() -> new IllegalArgumentException("Villager profession " + profession + " is not "
                        + "registered, so its hero gift loot table cannot be set. Register the profession first."));
        VillagerInteractionRegistries.registerGiftLootTable(key, lootTable);
    }
}
