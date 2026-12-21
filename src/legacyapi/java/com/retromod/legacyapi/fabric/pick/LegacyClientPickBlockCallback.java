/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.fabric.pick;

import net.fabricmc.fabric.api.event.Event;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.HitResult;

/** Fabric API's 1.16 {@code ClientPickBlockCallback}: may change the stack in its container, or return false to cancel. */
@FunctionalInterface
public interface LegacyClientPickBlockCallback {

    Event<LegacyClientPickBlockCallback> EVENT = LegacyPickEvents.PICK;

    boolean pick(Player player, HitResult result, Container container);

    /** The stack being picked. */
    final class Container {
        private ItemStack stack;

        public Container(ItemStack stack) {
            this.stack = stack;
        }

        public ItemStack getStack() {
            return stack;
        }

        public void setStack(ItemStack stack) {
            this.stack = stack;
        }
    }
}
