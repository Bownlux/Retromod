/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26.content.shared;

import com.retromod.loaderapi.fabric.v26.content.LegacyBlockEntitySync;

/** The old networking-blockentity v0 {@code BlockEntityClientSerializable}, for every mod. */
public interface LegacyBlockEntityClientSerializable {

    // A block entity keeps its own toClientTag and fromClientTag; calls to them through this type
    // go to LegacyBlockEntitySync, so the interface declares no method a class would have to match.

    /** Old {@code sync()}: tells the clients that watch this block entity that it changed. */
    default void sync() {
        LegacyBlockEntitySync.sync(this);
    }
}
