/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package net.fabricmc.fabric.api.client.rendering.v1;

import fixture.V0Fixtures;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.world.level.block.entity.BlockEntityType;

/** Fabric API rendering v1 registry, which 26.1 to 26.3 ship. */
public final class BlockEntityRendererRegistry {
    private BlockEntityRendererRegistry() {}

    public static <E> void register(BlockEntityType<? extends E> type, BlockEntityRendererProvider<E> provider) {
        V0Fixtures.record("Fabric API block entity renderer for " + type);
        V0Fixtures.PROVIDERS.add(provider);
    }
}
