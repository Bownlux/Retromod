/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package net.fabricmc.fabric.api.client.rendering.v1;

import fixture.V0Fixtures;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.world.entity.EntityType;

/** Fabric API rendering v1 registry, which 26.1 to 26.3 ship. */
public final class EntityRendererRegistry {
    private EntityRendererRegistry() {}

    public static <E> void register(EntityType<? extends E> type, EntityRendererProvider<E> provider) {
        V0Fixtures.record("Fabric API entity renderer for " + type);
        V0Fixtures.PROVIDERS.add(provider);
    }
}
