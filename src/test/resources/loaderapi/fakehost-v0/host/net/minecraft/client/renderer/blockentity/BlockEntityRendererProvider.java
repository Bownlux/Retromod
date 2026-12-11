/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package net.minecraft.client.renderer.blockentity;

public interface BlockEntityRendererProvider<T> {
    Object create(Context context);

    class Context {
        private final BlockEntityRenderDispatcher dispatcher;

        public Context(BlockEntityRenderDispatcher dispatcher) {
            this.dispatcher = dispatcher;
        }

        public BlockEntityRenderDispatcher blockEntityRenderDispatcher() {
            return dispatcher;
        }
    }
}
