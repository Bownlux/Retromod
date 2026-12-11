package fixture.l1new;

import fixture.Recorder;
import net.fabricmc.fabric.api.loot.v2.LootTableEvents;
import net.fabricmc.fabric.api.resource.conditions.v1.ResourceCondition;
import net.fabricmc.fabric.api.resource.conditions.v1.ResourceConditionType;
import net.minecraft.class_7225;

/** A 1.21.1 mod's loot hook in the v2 1.20.5 shape, and a resource condition of its own. */
public final class NewLoot implements ResourceCondition {
    public static void register() {
        LootTableEvents.MODIFY.register((key, builder, source) -> Recorder.note("1.21.1 modify " + key.method_29177()
                + " builtin " + source.isBuiltin()));
    }

    @Override
    public ResourceConditionType<?> getType() {
        return null;
    }

    @Override
    public boolean test(class_7225.class_7874 registryLookup) {
        Recorder.note("old condition " + (registryLookup == null ? "without a lookup" : "with a lookup"));
        return true;
    }

    /** A mod that tests a condition itself, as Moonlight and LambDynamicLights do. */
    public static boolean check(ResourceCondition condition, class_7225.class_7874 lookup) {
        return condition.test(lookup);
    }
}
