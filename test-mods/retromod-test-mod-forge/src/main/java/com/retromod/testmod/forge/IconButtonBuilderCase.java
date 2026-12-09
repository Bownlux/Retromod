/*
 * Retromod Test Mod (Forge)
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.forge;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.SpriteIconButton;
import net.minecraft.network.chat.Component;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import org.slf4j.LoggerFactory;

/** #451: an icon button builder made with its public constructor, which 26.2 made private. Client only. */
final class IconButtonBuilderCase {

    private static final String BUILDER = "An icon button builder made with its old public constructor (first client tick)";
    private static boolean checked;

    private IconButtonBuilderCase() {}

    static void register() {
        try {
            MinecraftForge.EVENT_BUS.addListener(IconButtonBuilderCase::onClientTick);
        } catch (Throwable t) {
            log("Icon button builder check registers (construction)", "fail: " + t.getClass().getSimpleName() + ": " + t.getMessage());
        }
    }

    private static void onClientTick(TickEvent.ClientTickEvent event) {
        if (checked || Minecraft.getInstance().getWindow() == null) return;
        checked = true;
        try {
            log(BUILDER, Builder.make() != null ? "success" : "fail: the builder was null");
        } catch (NoClassDefFoundError missing) {
            // Icon buttons came in 1.20.2, so only an older host may lack the class.
            log(BUILDER, hostBefore1_20_2() ? "skipped: this host has no icon buttons"
                    : "fail: NoClassDefFoundError: " + missing.getMessage());
        } catch (Throwable t) {
            // Without the bridge 26.2 and newer throw IllegalAccessError here.
            log(BUILDER, "fail: " + t.getClass().getSimpleName() + ": " + t.getMessage());
        }
    }

    /** Whether the running Minecraft is older than 1.20.2, read number by number. */
    private static boolean hostBefore1_20_2() {
        String version;
        try {
            version = net.minecraftforge.versions.mcp.MCPVersion.getMCVersion();
        } catch (Throwable unreadable) {
            return false;
        }
        String[] parts = version.split("\\.");
        int[] host = new int[3];
        for (int i = 0; i < Math.min(3, parts.length); i++) {
            String digits = parts[i].replaceAll("\\D.*", "");
            host[i] = digits.isEmpty() ? 0 : Integer.parseInt(digits);
        }
        if (host[0] != 1) return host[0] < 1;
        return host[1] < 20 || (host[1] == 20 && host[2] < 2);
    }

    /** Holds the call, so a host without the class fails only this case. */
    private static final class Builder {
        static Object make() {
            return new SpriteIconButton.Builder(Component.literal("Item interactions mod settings"), button -> {}, true);
        }
    }

    private static void log(String what, String result) {
        LoggerFactory.getLogger("Retromod-Test-Forge").info("[Retromod-Test-Forge] {}: {}", what, result);
    }
}
