package fixture.l1new;

import fixture.Recorder;
import net.fabricmc.fabric.api.resource.conditions.v1.ResourceCondition;
import net.fabricmc.fabric.api.resource.conditions.v1.ResourceConditionType;
import net.fabricmc.fabric.impl.resource.conditions.ResourceConditionsImpl;
import net.minecraft.class_7225;

import java.util.List;

/** A 1.21.1 condition that, like Moonlight's tag_empty, asks Fabric API's lookup-free tag check when handed no lookup. */
public final class TagCondition implements ResourceCondition {
    @Override
    public ResourceConditionType<?> getType() {
        return null;
    }

    @Override
    public boolean test(class_7225.class_7874 registryLookup) {
        if (registryLookup != null) {
            Recorder.note("tag condition with a lookup");
            return true;
        }
        return ResourceConditionsImpl.tagsPopulated(null, List.of());
    }
}
