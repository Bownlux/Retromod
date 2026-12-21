package net.fabricmc.fabric.api.loot.v3;

import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.level.storage.loot.LootTable;

public final class LootTableEvents {
    public static final Event<Replace> REPLACE = EventFactory.createArrayBacked(Replace.class, listeners -> (key, table, source, registries) -> {
        for (Replace listener : listeners) {
            LootTable replaced = listener.replaceLootTable(key, table, source, registries);
            if (replaced != null) return replaced;
        }
        return null;
    });
    public static final Event<Modify> MODIFY = EventFactory.createArrayBacked(Modify.class, listeners -> (key, builder, source, registries) -> {
        for (Modify listener : listeners) listener.modifyLootTable(key, builder, source, registries);
    });
    public static final Event<Loaded> ALL_LOADED = EventFactory.createArrayBacked(Loaded.class, listeners -> (resources, registry) -> {
        for (Loaded listener : listeners) listener.onLootTablesLoaded(resources, registry);
    });

    private LootTableEvents() {}

    public interface Replace {
        LootTable replaceLootTable(ResourceKey<LootTable> key, LootTable table, LootTableSource source, HolderLookup.Provider registries);
    }

    public interface Modify {
        void modifyLootTable(ResourceKey<LootTable> key, LootTable.Builder builder, LootTableSource source, HolderLookup.Provider registries);
    }

    public interface Loaded {
        void onLootTablesLoaded(ResourceManager resources, Registry<LootTable> registry);
    }
}
