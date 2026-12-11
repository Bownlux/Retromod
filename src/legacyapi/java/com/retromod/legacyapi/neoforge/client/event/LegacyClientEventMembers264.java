/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.neoforge.client.event;

import java.util.function.Supplier;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.block.FluidModel;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.neoforge.client.event.CustomizeGuiOverlayEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RegisterFluidModelsEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import org.lwjgl.sdl.SDLMouse;

/** Client event members NeoForge 26.4 dropped or reordered, answered with its own or the game's members; used on 26.4 hosts only. */
public final class LegacyClientEventMembers264 {

    private LegacyClientEventMembers264() {}

    // 26.4's GUI events carry only the graphics extractor, which now holds the mouse and the frame's timing.

    /** {@code RenderGuiEvent.getPartialTick()}: the game's delta tracker, which the event used to hand out. */
    public static DeltaTracker guiDeltaTracker(RenderGuiEvent event) {
        return event.getGuiGraphics().deltaTracker();
    }

    /** {@code RenderGuiLayerEvent.getPartialTick()}. */
    public static DeltaTracker layerDeltaTracker(RenderGuiLayerEvent event) {
        return event.getGuiGraphics().deltaTracker();
    }

    /** {@code CustomizeGuiOverlayEvent.getPartialTick()}. */
    public static DeltaTracker overlayDeltaTracker(CustomizeGuiOverlayEvent event) {
        return event.getGuiGraphics().deltaTracker();
    }

    /** {@code ScreenEvent.Render.getMouseX()}. */
    public static int screenMouseX(ScreenEvent.Render event) {
        return event.getGuiGraphics().mouseX();
    }

    /** {@code ScreenEvent.Render.getMouseY()}. */
    public static int screenMouseY(ScreenEvent.Render event) {
        return event.getGuiGraphics().mouseY();
    }

    /** {@code ScreenEvent.Render.getPartialTick()}, the tick the screen's render call took. */
    public static float screenPartialTick(ScreenEvent.Render event) {
        return event.getGuiGraphics().partialTicks();
    }

    // 26.4's scroll event dropped the button state, and the game reads its buttons from SDL; masks are SDL_BUTTON_MASK.

    /** {@code InputEvent.MouseScrollingEvent.isLeftDown()}. */
    public static boolean scrollLeftDown(InputEvent.MouseScrollingEvent event) {
        return (SDLMouse.SDL_GetMouseState(null, null) & 1) != 0;
    }

    /** {@code InputEvent.MouseScrollingEvent.isMiddleDown()}. */
    public static boolean scrollMiddleDown(InputEvent.MouseScrollingEvent event) {
        return (SDLMouse.SDL_GetMouseState(null, null) & 2) != 0;
    }

    /** {@code InputEvent.MouseScrollingEvent.isRightDown()}. */
    public static boolean scrollRightDown(InputEvent.MouseScrollingEvent event) {
        return (SDLMouse.SDL_GetMouseState(null, null) & 4) != 0;
    }

    // 26.4 takes the fluid first, and a fluid's source and flowing forms are one fluid.

    /** {@code register(model, fluid)}. */
    public static void register(RegisterFluidModelsEvent event, FluidModel.Unbaked model, Fluid fluid) {
        event.register(fluid, model);
    }

    /** {@code register(model, fluid)} with the fluid from a supplier. */
    public static void register(RegisterFluidModelsEvent event, FluidModel.Unbaked model, Supplier<? extends Fluid> fluid) {
        event.register(fluid, model);
    }

    /** {@code register(model, source, flowing)}: one model for both forms, registered once when they are one fluid. */
    public static void register(RegisterFluidModelsEvent event, FluidModel.Unbaked model, Fluid source, Fluid flowing) {
        event.register(source, model);
        // 26.4 refuses a second model for the same fluid.
        if (flowing != source) event.register(flowing, model);
    }

    /** {@code register(model, source, flowing)} with suppliers. */
    public static void register(RegisterFluidModelsEvent event, FluidModel.Unbaked model, Supplier<? extends Fluid> source,
            Supplier<? extends Fluid> flowing) {
        register(event, model, source.get(), flowing.get());
    }
}
