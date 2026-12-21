/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package net.minecraft.client.renderer.entity;

public interface EntityRendererProvider<T> {
    Object create(Context context);

    class Context {
        private final EntityRenderDispatcher dispatcher;

        public Context(EntityRenderDispatcher dispatcher) {
            this.dispatcher = dispatcher;
        }

        public EntityRenderDispatcher getEntityRenderDispatcher() {
            return dispatcher;
        }
    }
}
