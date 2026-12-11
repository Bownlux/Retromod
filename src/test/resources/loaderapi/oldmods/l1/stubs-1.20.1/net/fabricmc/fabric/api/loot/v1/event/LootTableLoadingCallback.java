package net.fabricmc.fabric.api.loot.v1.event;

import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.loot.v1.FabricLootSupplierBuilder;
import net.minecraft.class_2960;
import net.minecraft.class_3300;
import net.minecraft.class_52;
import net.minecraft.class_60;

/** The 1.16 to 1.20 shape, from Fabric API 0.42.0+1.16. */
public interface LootTableLoadingCallback {
    Event<LootTableLoadingCallback> EVENT = null;

    void onLootTableLoading(class_3300 resourceManager, class_60 manager, class_2960 id, FabricLootSupplierBuilder supplier,
            LootTableSetter setter);

    interface LootTableSetter {
        void set(class_52 table);
    }
}
