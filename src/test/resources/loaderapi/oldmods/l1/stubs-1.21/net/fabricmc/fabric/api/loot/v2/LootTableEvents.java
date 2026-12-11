package net.fabricmc.fabric.api.loot.v2;

import net.fabricmc.fabric.api.event.Event;
import net.minecraft.class_5321;
import net.minecraft.class_52;

/** The 1.20.5 to 1.21.1 shape, from Fabric API 0.116.17+1.21.1. */
public final class LootTableEvents {
    public static final Event<Modify> MODIFY = null;

    private LootTableEvents() {}

    public interface Modify {
        void modifyLootTable(class_5321<class_52> key, class_52.class_53 tableBuilder, LootTableSource source);
    }
}
