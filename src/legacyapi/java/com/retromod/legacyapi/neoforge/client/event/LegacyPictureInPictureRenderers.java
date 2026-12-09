/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.neoforge.client.event;

import com.retromod.shim.common.embedded.RenderBuffersBridge;
import java.util.function.Function;
import net.minecraft.client.gui.render.pip.PictureInPictureRenderer;
import net.neoforged.neoforge.client.event.RegisterPictureInPictureRenderersEvent;

/** Registers an old picture-in-picture factory, which took the buffer source, with NeoForge 26.2's supplier event. */
public final class LegacyPictureInPictureRenderers {

    private LegacyPictureInPictureRenderers() {}

    /** The old {@code register(type, factory)}; the factory gets the shared stand-in for the buffer source 26.2 removed. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static void register(RegisterPictureInPictureRenderersEvent event, Class type, Function factory) {
        event.register(type, () -> (PictureInPictureRenderer) factory.apply(RenderBuffersBridge.sharedBufferSource(null)));
    }
}
