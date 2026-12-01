/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.neoforge.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;

import java.lang.reflect.Method;
import java.util.Optional;

/** Forge's {@code blockEntity.getRenderBoundingBox()}, which NeoForge asks of the block entity's renderer instead. */
public final class LegacyRenderBounds {

    // The old override a Forge mod's block entity may still declare, looked up once per class.
    private static final ClassValue<Optional<Method>> OWN_BOUNDS = new ClassValue<>() {
        @Override
        protected Optional<Method> computeValue(Class<?> type) {
            try {
                Method method = type.getMethod("getRenderBoundingBox");
                return AABB.class.isAssignableFrom(method.getReturnType()) ? Optional.of(method) : Optional.empty();
            } catch (NoSuchMethodException | SecurityException none) {
                return Optional.empty();
            }
        }
    };

    private LegacyRenderBounds() {}

    /** The block entity's own old box when it declares one, else the box its renderer draws in, else the block's own space. */
    public static AABB getRenderBoundingBox(BlockEntity blockEntity) {
        Optional<Method> own = OWN_BOUNDS.get(blockEntity.getClass());
        if (own.isPresent()) {
            try {
                return (AABB) own.get().invoke(blockEntity);
            } catch (ReflectiveOperationException | RuntimeException failed) {
                // A broken override answers as a block without one does.
            }
        }
        return superRenderBoundingBox(blockEntity);
    }

    /** {@code super.getRenderBoundingBox()} from a mod's own override: the renderer's box, never the override again. */
    public static AABB superRenderBoundingBox(BlockEntity blockEntity) {
        BlockEntityRenderer<?, ?> renderer = Minecraft.getInstance().getBlockEntityRenderDispatcher().getRenderer(blockEntity);
        return renderer != null ? renderer.getRenderBoundingBox(blockEntity) : new AABB(blockEntity.getBlockPos());
    }
}
