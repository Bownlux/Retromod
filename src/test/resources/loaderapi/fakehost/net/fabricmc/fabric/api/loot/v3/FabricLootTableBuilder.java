package net.fabricmc.fabric.api.loot.v3;

import net.minecraft.world.level.storage.loot.LootPool;
import net.minecraft.world.level.storage.loot.LootTable;

/** Injected into the vanilla table builder, as Fabric API does. */
public interface FabricLootTableBuilder {
    default LootTable.Builder pool(LootPool pool) {
        ((LootTable.Builder) this).pools.add(pool);
        return (LootTable.Builder) this;
    }
}
