/*
 * Retromod Test Mod (NeoForge)
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.neoforge;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.SpriteIconButton;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.LoggerFactory;

/** #451: an icon button builder made with its public constructor, which 26.2 made private. Client only. */
final class IconButtonBuilderCase {

    private static final String BUILDER = "An icon button builder made with its old public constructor (first client tick)";
    private static boolean checked;

    private IconButtonBuilderCase() {}

    static void register() {
        try {
            NeoForge.EVENT_BUS.addListener(IconButtonBuilderCase::onClientTick);
        } catch (Throwable t) {
            log("Icon button builder check registers (construction)", "fail: " + t.getClass().getSimpleName() + ": " + t.getMessage());
        }
    }

    private static void onClientTick(ClientTickEvent.Post event) {
        if (checked || Minecraft.getInstance().getWindow() == null) return;
        checked = true;
        try {
            SpriteIconButton.Builder builder = new SpriteIconButton.Builder(Component.literal("Item interactions mod settings"), button -> {}, true);
            log(BUILDER, builder != null ? "success" : "fail: the builder was null");
        } catch (Throwable t) {
            // Without the bridge 26.2 and newer throw IllegalAccessError here.
            log(BUILDER, "fail: " + t.getClass().getSimpleName() + ": " + t.getMessage());
        }
    }

    private static void log(String what, String result) {
        LoggerFactory.getLogger("Retromod-Test-NeoForge").info("[Retromod-Test-NeoForge] {}: {}", what, result);
    }
}
