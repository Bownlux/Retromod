/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.fabric.pick;

import net.fabricmc.fabric.api.event.Event;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.HitResult;

/** Fabric API's old {@code ClientPickBlockGatherCallback}: a non-empty stack replaces what a pick block would take. */
@FunctionalInterface
public interface LegacyClientPickBlockGatherCallback {

    Event<LegacyClientPickBlockGatherCallback> EVENT = LegacyPickEvents.GATHER;

    ItemStack pick(Player player, HitResult result);
}
