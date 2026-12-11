/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.renderer;

import java.util.AbstractMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.core.registries.BuiltInClientRegistries;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.entity.BlockEntityType;

/** 26.3's static renderer registrations on 26.4, which keeps block entity and entity renderers in client registries keyed by type id. */
public final class LegacyRendererRegistrations {

    private LegacyRendererRegistrations() {}

    /** {@code BlockEntityRenderers.register(type, provider)}: adds the provider under the block entity type's id. */
    public static void registerBlockEntity(BlockEntityType<?> type, BlockEntityRendererProvider<?, ?> provider) {
        LegacyClientRegistryWrites.add(BuiltInClientRegistries.BLOCK_ENTITY_RENDERER,
                BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(type), provider, "block entity renderer");
    }

    /** {@code EntityRenderers.register(type, provider)}: adds the provider under the entity type's id. */
    public static void registerEntity(EntityType<?> type, EntityRendererProvider<?> provider) {
        LegacyClientRegistryWrites.add(BuiltInClientRegistries.ENTITY_RENDERER, BuiltInRegistries.ENTITY_TYPE.getKey(type),
                provider, "entity renderer");
    }

    /** {@code BlockEntityRenderers.PROVIDERS}: the registered providers by block entity type, read live; a put registers one. */
    public static Map<BlockEntityType<?>, BlockEntityRendererProvider<?, ?>> blockEntityProviders() {
        return new AbstractMap<>() {
            @Override
            public Set<Map.Entry<BlockEntityType<?>, BlockEntityRendererProvider<?, ?>>> entrySet() {
                // Each read sees the registry as it is now, keyed back to the block entity types the old map held.
                Map<BlockEntityType<?>, BlockEntityRendererProvider<?, ?>> current = new LinkedHashMap<>();
                for (Map.Entry<ResourceKey<BlockEntityRendererProvider<?, ?>>, BlockEntityRendererProvider<?, ?>> entry
                        : BuiltInClientRegistries.BLOCK_ENTITY_RENDERER.entrySet()) {
                    BlockEntityType<?> type = BuiltInRegistries.BLOCK_ENTITY_TYPE.getValue(entry.getKey().identifier());
                    if (type != null) current.put(type, entry.getValue());
                }
                return current.entrySet();
            }

            @Override
            public BlockEntityRendererProvider<?, ?> put(BlockEntityType<?> type, BlockEntityRendererProvider<?, ?> provider) {
                BlockEntityRendererProvider<?, ?> previous = get(type);
                registerBlockEntity(type, provider);
                return previous;
            }
        };
    }
}
