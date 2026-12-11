package net.minecraft.world.level.storage.loot;

import net.fabricmc.fabric.api.loot.v3.FabricLootTableBuilder;

import java.util.ArrayList;
import java.util.List;

public class LootTable {
    public final List<LootPool> pools;

    LootTable(List<LootPool> pools) { this.pools = pools; }

    public static Builder lootTable() { return new Builder(); }

    public static class Builder implements FabricLootTableBuilder {
        public final List<LootPool> pools = new ArrayList<>();

        public LootTable build() { return new LootTable(List.copyOf(pools)); }
    }
}
