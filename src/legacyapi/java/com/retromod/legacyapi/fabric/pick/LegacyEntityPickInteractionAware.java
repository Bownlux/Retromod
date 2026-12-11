/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.fabric.pick;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.HitResult;

/** Fabric API's old {@code EntityPickInteractionAware}: an entity that names the stack a pick block takes from it. */
public interface LegacyEntityPickInteractionAware {

    // Naming the events ships them with a mod that uses no other old pick API, and starts them with the first entity
    // class that implements this: the default method below makes the JVM initialize this interface along with it.
    Object PICK_EVENTS = LegacyPickEvents.GATHER;

    // Old entities always override this. The pick events find them by this method, so any mod's copy of this type works.
    default ItemStack getPickedStack(Player player, HitResult result) {
        return ItemStack.EMPTY;
    }
}
