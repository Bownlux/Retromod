package fixture.l1old;

import fixture.Recorder;
import net.fabricmc.fabric.api.loot.v1.FabricLootPoolBuilder;
import net.fabricmc.fabric.api.loot.v1.event.LootTableLoadingCallback;
import net.fabricmc.fabric.api.loot.v2.LootTableEvents;
import net.minecraft.class_79;

/** A 1.20.1 mod's loot hooks: the v2 events in their pre-1.20.5 shape and the v1 loading callback. */
public final class OldLoot {
    private OldLoot() {}

    public static void register() {
        LootTableEvents.MODIFY.register((resources, lootManager, id, builder, source) -> Recorder.note("1.20.1 modify "
                + id + " builtin " + source.isBuiltin() + " builder " + (builder != null) + " no manager "
                + (lootManager == null)));
        // A callback that still fails on 26.x must not stop the others or the data pack load.
        LootTableEvents.MODIFY.register((resources, lootManager, id, builder, source) -> {
            throw new IllegalStateException("an old callback that fails");
        });
        LootTableEvents.REPLACE.register((resources, lootManager, id, original, source) ->
                id.toString().equals("minecraft:chests/old") ? original : null);
        LootTableLoadingCallback.EVENT.register((resources, manager, id, supplier, setter) -> {
            supplier.withPool(FabricLootPoolBuilder.builder().withEntry((class_79) null).method_355());
            Recorder.note("v1 loading " + id);
        });
    }
}
