/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.neoforge.client.registries;

import net.minecraft.client.core.registries.ClientRegistries;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;

/** NeoForge 26.3's renderer registration event, whose renderers go into NeoForge 26.4's two renderer registries. */
public class LegacyRenderersEvent extends LegacyRegistryEvent {

    LegacyRenderersEvent() {}

    /** {@code registerEntityRenderer(type, provider)}: keyed by the entity type's id. */
    public <T extends Entity> void registerEntityRenderer(EntityType<? extends T> type, EntityRendererProvider<T> provider) {
        addByType(ClientRegistries.ENTITY_RENDERER, BuiltInRegistries.ENTITY_TYPE, type, provider);
    }

    /** {@code registerBlockEntityRenderer(type, provider)}: keyed by the block entity type's id. */
    public <T extends BlockEntity, S> void registerBlockEntityRenderer(BlockEntityType<? extends T> type,
            BlockEntityRendererProvider<T, S> provider) {
        addByType(ClientRegistries.BLOCK_ENTITY_RENDERER, BuiltInRegistries.BLOCK_ENTITY_TYPE, type, provider);
    }
}
