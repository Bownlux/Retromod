/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.neoforge;

import com.retromod.core.RetromodTransformer;
import com.retromod.shim.common.RebuiltApiClasses;

import java.util.List;

/** NeoForge 26.4's client event and fluid extension changes that have a direct 26.4 equivalent, for old mods and Retromod's own classes. */
public final class LegacyNeoForgeClient264 {

    static final String EVENT = "net/neoforged/neoforge/client/event/";
    public static final String MEMBERS = RebuiltApiClasses.ROOT + "neoforge/client/event/LegacyClientEventMembers264";
    static final String OLD_FLUID_EXTENSIONS = "net/neoforged/neoforge/client/extensions/common/IClientFluidTypeExtensions";
    static final String FLUID_EXTENSIONS = "net/neoforged/neoforge/client/extensions/common/IClientFluidExtensions";
    private static final String TRACKER = "Lnet/minecraft/client/DeltaTracker;";

    private LegacyNeoForgeClient264() {}

    /** The NeoForge 26.4 shim calls this inside its host code window. */
    public static void register(RetromodTransformer t) {
        // A client fluid extension is registered per fluid now, with the same overlay and fog hooks.
        t.registerClassRedirect(OLD_FLUID_EXTENSIONS, FLUID_EXTENSIONS);
        RebuiltApiClasses.registerTree(t, MEMBERS);
        registerGuiReads(t);
        registerFluidModels(t);
        registerScrollButtons(t);
    }

    // The scroll event no longer carries the mouse buttons; they are read from the game's input library instead.
    private static void registerScrollButtons(RetromodTransformer t) {
        String scroll = EVENT + "InputEvent$MouseScrollingEvent";
        for (String button : List.of("Left", "Middle", "Right")) {
            read(t, scroll, "is" + button + "Down", "Z", "scroll" + button + "Down", scroll);
        }
    }

    // The GUI and screen events carry only the graphics extractor, which holds the mouse and the frame's timing.
    private static void registerGuiReads(RetromodTransformer t) {
        trackerReads(t, "RenderGuiEvent", List.of("", "$Pre", "$Post"), "guiDeltaTracker");
        trackerReads(t, "RenderGuiLayerEvent", List.of("", "$Pre", "$Post"), "layerDeltaTracker");
        trackerReads(t, "CustomizeGuiOverlayEvent", List.of("", "$BossEventProgress", "$Chat"), "overlayDeltaTracker");
        String render = EVENT + "ScreenEvent$Render";
        for (String suffix : List.of("", "$Pre", "$Post", "$Background", "$Foreground")) {
            read(t, render + suffix, "getMouseX", "I", "screenMouseX", render);
            read(t, render + suffix, "getMouseY", "I", "screenMouseY", render);
            read(t, render + suffix, "getPartialTick", "F", "screenPartialTick", render);
        }
    }

    private static void trackerReads(RetromodTransformer t, String event, List<String> suffixes, String helper) {
        for (String suffix : suffixes) {
            read(t, EVENT + event + suffix, "getPartialTick", TRACKER, helper, EVENT + event);
        }
    }

    private static void read(RetromodTransformer t, String owner, String name, String type, String helper, String base) {
        t.registerMethodRedirect(owner, name, "()" + type, MEMBERS, helper, "(L" + base + ";)" + type, true);
    }

    // 26.4 takes the fluid before the model, and dropped the two-fluid forms since a fluid's source and flowing forms are one.
    private static void registerFluidModels(RetromodTransformer t) {
        String event = EVENT + "RegisterFluidModelsEvent";
        String model = "Lnet/minecraft/client/renderer/block/FluidModel$Unbaked;";
        String fluid = "Lnet/minecraft/world/level/material/Fluid;";
        String supplier = "Ljava/util/function/Supplier;";
        for (String fluids : List.of(fluid, supplier, fluid + fluid, supplier + supplier)) {
            t.registerMethodRedirect(event, "register", "(" + model + fluids + ")V", MEMBERS, "register",
                    "(L" + event + ";" + model + fluids + ")V", true);
        }
    }
}
