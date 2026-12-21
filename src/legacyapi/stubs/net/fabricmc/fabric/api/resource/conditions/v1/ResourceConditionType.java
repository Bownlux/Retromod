// Compile-only stub of a Fabric API 26.1 to 26.4 host type for src/legacyapi; never packaged.
package net.fabricmc.fabric.api.resource.conditions.v1;

import net.minecraft.resources.Identifier;

public interface ResourceConditionType<T extends ResourceCondition> {
    Identifier id();
}
