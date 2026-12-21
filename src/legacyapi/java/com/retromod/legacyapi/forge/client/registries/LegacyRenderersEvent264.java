/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.forge.client.registries;

import net.minecraft.client.core.registries.ClientRegistries;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraftforge.eventbus.api.bus.EventBus;
import net.minecraftforge.eventbus.api.event.MutableEvent;

/** Forge 26.3's {@code EntityRenderersEvent.RegisterRenderers} on Forge 26.4, whose renderers go into the two renderer registries. */
public final class LegacyRenderersEvent264 extends MutableEvent {

    /** The bus old listeners join, as they joined the old event's own bus. */
    public static final EventBus<LegacyRenderersEvent264> BUS = EventBus.create(LegacyRenderersEvent264.class);

    final LegacyClientEntries264 entries = new LegacyClientEntries264("EntityRenderersEvent.RegisterRenderers");

    LegacyRenderersEvent264() {}

    /** {@code registerEntityRenderer(type, provider)}: keyed by the entity type's id. */
    public <T extends Entity> void registerEntityRenderer(EntityType<? extends T> type, EntityRendererProvider<T> provider) {
        entries.addByType(ClientRegistries.ENTITY_RENDERER, BuiltInRegistries.ENTITY_TYPE, type, provider);
    }

    /** {@code registerBlockEntityRenderer(type, provider)}: keyed by the block entity type's id. */
    public <T extends BlockEntity, S> void registerBlockEntityRenderer(BlockEntityType<? extends T> type,
            BlockEntityRendererProvider<T, S> provider) {
        entries.addByType(ClientRegistries.BLOCK_ENTITY_RENDERER, BuiltInRegistries.BLOCK_ENTITY_TYPE, type, provider);
    }
}
