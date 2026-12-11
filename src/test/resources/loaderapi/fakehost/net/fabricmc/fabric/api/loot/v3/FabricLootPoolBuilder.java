package net.fabricmc.fabric.api.loot.v3;

import net.minecraft.world.level.storage.loot.LootPool;
import net.minecraft.world.level.storage.loot.entries.LootPoolEntryContainer;

/** Injected into the vanilla pool builder, as Fabric API does. */
public interface FabricLootPoolBuilder {
    default LootPool.Builder add(LootPoolEntryContainer entry) {
        ((LootPool.Builder) this).entries.add(String.valueOf(entry));
        return (LootPool.Builder) this;
    }
}
