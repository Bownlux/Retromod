/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26.content.shared;

import com.retromod.loaderapi.fabric.v26.content.LegacyPickBlocks;

/** The old {@code BlockPickInteractionAware}, erased so every mod shares one type. */
public interface LegacyBlockPickInteractionAware {

    // Runs when the first block class that implements this type initializes, which the default method below causes.
    Object PICK_LISTENER = LegacyPickBlocks.install();

    // Named for this type alone, so one class can implement it beside other shared types.
    Object legacyPickedStack(Object state, Object level, Object pos, Object player, Object hitResult);

    /** Whether the host pick event reaches this block; a default method, so implementing classes initialize this type. */
    default boolean legacyPickListened() {
        return PICK_LISTENER != null;
    }
}
