package net.fabricmc.fabric.api.resource.conditions.v1;

import net.minecraft.class_7225;

/** The 1.20.5 to 1.21.1 shape, from Fabric API 0.116.17+1.21.1. */
public interface ResourceCondition {
    ResourceConditionType<?> getType();

    boolean test(class_7225.class_7874 registryLookup);
}
