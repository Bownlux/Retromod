/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.fabric.pick;

import net.fabricmc.fabric.api.event.Event;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.HitResult;

/** Fabric API's old {@code ClientPickBlockApplyCallback}: changes the stack a pick block settled on. */
@FunctionalInterface
public interface LegacyClientPickBlockApplyCallback {

    Event<LegacyClientPickBlockApplyCallback> EVENT = LegacyPickEvents.APPLY;

    ItemStack pick(Player player, HitResult result, ItemStack stack);
}
