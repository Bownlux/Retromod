/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package net.minecraft.world.level.block.state;

import net.minecraft.core.Holder;

public abstract class BlockBehaviour {
    public abstract static class BlockStateBase {
        private final Holder<Object> block;

        protected BlockStateBase(Holder<Object> block) {
            this.block = block;
        }

        public Holder<Object> typeHolder() {
            return block;
        }
    }
}
