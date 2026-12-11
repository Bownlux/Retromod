package net.fabricmc.fabric.api.resource.conditions.v1;

import net.minecraft.resources.Identifier;

import java.util.Set;

public final class ResourceConditions {
    static final Set<String> KNOWN = Set.of("test:pass", "test:fail");

    private ResourceConditions() {}

    public static ResourceConditionType<?> getConditionType(Identifier id) {
        return KNOWN.contains(id.toString()) ? new ResourceConditionType<>() { } : null;
    }
}
