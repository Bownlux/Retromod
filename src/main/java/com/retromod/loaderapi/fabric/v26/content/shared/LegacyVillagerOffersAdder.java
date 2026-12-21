/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26.content.shared;

/** Fabric API 1.21's {@code TradeOfferHelper.VillagerOffersAdder}, erased so every mod shares one type. */
@FunctionalInterface
public interface LegacyVillagerOffersAdder {
    // Named for this type alone, so one class can implement it beside other shared types.
    void legacyOnRegister(Object factories, boolean rebalanced);
}
