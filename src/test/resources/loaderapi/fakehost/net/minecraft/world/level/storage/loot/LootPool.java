package net.minecraft.world.level.storage.loot;

import net.fabricmc.fabric.api.loot.v3.FabricLootPoolBuilder;

import java.util.ArrayList;
import java.util.List;

public class LootPool {
    public final List<String> entries;

    LootPool(List<String> entries) { this.entries = entries; }

    public static Builder lootPool() { return new Builder(); }

    public static class Builder implements FabricLootPoolBuilder {
        public final List<String> entries = new ArrayList<>();

        public LootPool build() { return new LootPool(List.copyOf(entries)); }
    }
}
