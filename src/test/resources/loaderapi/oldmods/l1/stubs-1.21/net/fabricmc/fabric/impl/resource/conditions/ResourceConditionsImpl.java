package net.fabricmc.fabric.impl.resource.conditions;

import net.minecraft.class_2960;

import java.util.List;

/** The lookup-free tag check of Fabric API 0.116.17+1.21.1, which Moonlight's tag_empty condition calls. */
public final class ResourceConditionsImpl {
    private ResourceConditionsImpl() {}

    public static boolean tagsPopulated(class_2960 registry, List<class_2960> tags) {
        throw new AssertionError("compile-only");
    }
}
