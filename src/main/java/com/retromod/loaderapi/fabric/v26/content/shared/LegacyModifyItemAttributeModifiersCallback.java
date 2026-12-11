/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26.content.shared;

import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;

/** The old {@code ModifyItemAttributeModifiersCallback}, erased so every mod shares one type. */
@FunctionalInterface
public interface LegacyModifyItemAttributeModifiersCallback {

    /** The old {@code EVENT}: listeners register, but nothing fires it, because 1.20.5 made attribute modifiers an item component. */
    Event<LegacyModifyItemAttributeModifiersCallback> EVENT = EventFactory.createArrayBacked(
            LegacyModifyItemAttributeModifiersCallback.class, callbacks -> (stack, slot, modifiers) -> {
                for (LegacyModifyItemAttributeModifiersCallback callback : callbacks) {
                    callback.legacyModifyAttributeModifiers(stack, slot, modifiers);
                }
            });

    // Named for this type alone, so one class can implement it beside other shared types.
    void legacyModifyAttributeModifiers(Object stack, Object slot, Object modifiers);
}
