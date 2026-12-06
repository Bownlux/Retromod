/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package net.fabricmc.fabric.api.client.rendering.v1.world;

import net.fabricmc.fabric.api.event.Event;

/** Compile-time stand-in for Fabric API 1.21.9 to 1.21.11's world render events, with the one extraction event the test uses; not packaged. */
public final class WorldRenderEvents {

    public static final Event<EndExtraction> END_EXTRACTION = null;

    private WorldRenderEvents() {}

    @FunctionalInterface
    public interface EndExtraction {
        void endExtraction(WorldExtractionContext context);
    }
}
