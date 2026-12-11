// Compile-only stub of a Fabric API 26.1 to 26.4 host type for src/legacyapi; never packaged.
package net.fabricmc.fabric.api.resource.conditions.v1;

import net.minecraft.resources.Identifier;
import net.minecraft.world.flag.FeatureFlag;

public final class ResourceConditions {
    public static final String CONDITIONS_KEY = "fabric:load_conditions";
    public static ResourceConditionType<?> getConditionType(Identifier id) { throw new UnsupportedOperationException(); }
    public static ResourceCondition featuresEnabled(FeatureFlag... features) { throw new UnsupportedOperationException(); }
}
