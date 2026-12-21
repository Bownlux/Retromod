/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.neoforge;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.shim.common.RebuiltApiClasses;
import org.objectweb.asm.tree.ClassNode;

import java.util.List;
import java.util.function.Function;

/** Keeps NeoForge 26.3 HUD layers and item overlays working on 26.4, which calls them without the frame's delta tracker. */
public final class LegacyNeoForgeTrackers264 {

    static final String GUI_LAYER = "net/neoforged/neoforge/client/gui/GuiLayer";
    static final String ITEM_EXTENSIONS = "net/neoforged/neoforge/client/extensions/common/IClientItemExtensions";
    static final String HELPER = RebuiltApiClasses.ROOT + "neoforge/client/gui/LegacyTrackedLayers";
    static final String GRAPHICS = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;";
    static final String TRACKER = "Lnet/minecraft/client/DeltaTracker;";
    static final String OLD_RENDER = "(" + GRAPHICS + TRACKER + ")V";
    static final String NEW_RENDER = "(" + GRAPHICS + ")V";
    static final String OVERLAY_ARGS = "Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/EquipmentSlot;"
            + "Lnet/minecraft/world/entity/player/Player;" + GRAPHICS;
    static final String OLD_OVERLAY = "(" + OVERLAY_ARGS + TRACKER + ")V";
    static final String FIRST_HOST = "26.4";

    private LegacyNeoForgeTrackers264() {}

    /** The NeoForge 26.4 shim calls this. */
    public static void register(RetromodTransformer t) {
        register(t, ClassResourceInspector::read);
    }

    static void register(RetromodTransformer t, Function<String, ClassNode> host) {
        // NeoForge 26.4.0.34 renamed the layer to HudLayer with the same render; the 26.4 step moves the name.
        if (!hostDropsTracker(LegacyNeoForgeBeta34.readHud(host, GUI_LAYER))) return;
        RebuiltApiClasses.registerTree(t, HELPER);
        // A layer lambda is built as a two-argument consumer and wrapped in a 26.4 layer that reads the timing itself.
        RetromodTransformer.LambdaAdapter layer = new RetromodTransformer.LambdaAdapter("java/util/function/BiConsumer",
                "accept", "(Ljava/lang/Object;Ljava/lang/Object;)V", HELPER, "layer", "(Ljava/util/function/BiConsumer;)L" + GUI_LAYER + ";");
        // NeoForge 26.4.0.34's step renames the interface before a lambda's is read, so the adapter answers to both names.
        for (String iface : List.of(GUI_LAYER, LegacyNeoForgeBeta34.HUD_RENAMES.get(GUI_LAYER))) {
            t.registerLambdaAdapter(iface, "render", OLD_RENDER, layer);
        }
        t.registerMethodRedirect(GUI_LAYER, "render", OLD_RENDER, HELPER, "render", "(L" + GUI_LAYER + ";" + GRAPHICS + TRACKER + ")V", true);
        t.registerMethodRedirect(ITEM_EXTENSIONS, "renderFirstPersonOverlay", OLD_OVERLAY, HELPER, "renderFirstPersonOverlay",
                "(L" + ITEM_EXTENSIONS + ";" + OVERLAY_ARGS + TRACKER + ")V", true);
        // A class that implements the old method gets the one NeoForge 26.4 calls.
        t.enablePostProcess(LegacyDroppedTrackerAdapter.FLAG);
    }

    /** Whether the host's layer takes only the graphics; offline or unreadable, by version. */
    static boolean hostDropsTracker(ClassNode layer) {
        if (layer == null) return RetromodVersion.compareMcVersions(RetromodVersion.TARGET_MC_VERSION, FIRST_HOST) >= 0;
        boolean takesTracker = layer.methods.stream().anyMatch(m -> m.name.equals("render") && m.desc.equals(OLD_RENDER));
        boolean takesGraphics = layer.methods.stream().anyMatch(m -> m.name.equals("render") && m.desc.equals(NEW_RENDER));
        return takesGraphics && !takesTracker;
    }
}
