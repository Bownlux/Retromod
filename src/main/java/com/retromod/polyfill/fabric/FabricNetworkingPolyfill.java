/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux
 */
package com.retromod.polyfill.fabric;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.polyfill.PolyfillProvider;

/**
 * Bridges old Fabric networking onto the post-1.20.5 CustomPayload API.
 *
 * 1.20.5 moved custom payloads from PacketByteBuf to PacketCodec and removed
 * PacketType/FabricPacket; 26.1 dropped the PlayChannelHandler interfaces for
 * PlayPayloadHandler. This adapts the old 5-param handlers to the new 2-param API
 * via FabricNetworkingBridge.
 */
public class FabricNetworkingPolyfill implements PolyfillProvider {

    @Override
    public String getName() {
        return "Fabric Networking API Changes";
    }

    @Override
    public String getCategory() {
        return "fabric_api";
    }

    @Override
    public String[] getRemovedClasses() {
        return new String[]{
            // Removed in 1.20.5: replaced by CustomPayload system
            "net/fabricmc/fabric/api/networking/v1/PacketType",
            "net/fabricmc/fabric/api/networking/v1/FabricPacket",

            // PlayChannelHandler removed from both server and client networking
            "net/fabricmc/fabric/api/networking/v1/ServerPlayNetworking$PlayChannelHandler",
            "net/fabricmc/fabric/api/client/networking/v1/ClientPlayNetworking$PlayChannelHandler"
        };
    }

    @Override
    public String[] getPolyfillClasses() {
        return new String[]{
            "com.retromod.polyfill.fabric.embedded.ServerPlayChannelHandler",
            "com.retromod.polyfill.fabric.embedded.ClientPlayChannelHandler",
            "com.retromod.polyfill.fabric.embedded.FabricNetworkingBridge"
        };
    }

    @Override
    public void registerPolyfills(RetromodTransformer transformer) {
        // Register embedded shim classes
        for (String cls : getPolyfillClasses()) {
            transformer.registerEmbeddedShim(cls);
        }
        // These redirects name 26.x classes. A Fabric host before 26.1 runs intermediary names, where
        // Pre1_20_5ServerNetworkingBridge links the same calls from the host's own shape.
        if (!RetromodVersion.isUnobfuscatedTarget(RetromodVersion.TARGET_MC_VERSION)) return;

        transformer.registerClassRedirect(
            "net/fabricmc/fabric/api/networking/v1/PacketType",
            "net/minecraft/network/protocol/common/custom/CustomPacketPayload$Type");

        transformer.registerClassRedirect(
            "net/fabricmc/fabric/api/networking/v1/FabricPacket",
            "net/minecraft/network/protocol/common/custom/CustomPacketPayload");

        // bridge interfaces carry the @FunctionalInterface so old-mod lambdas still build
        transformer.registerClassRedirect(
            "net/fabricmc/fabric/api/networking/v1/ServerPlayNetworking$PlayChannelHandler",
            "com/retromod/polyfill/fabric/embedded/ServerPlayChannelHandler");

        // FabricClientNetworkingV1Shim owns the client handler and its call redirects.
        // It selects an intermediary or Mojang synthetic SAM from the running host.
        // The old server calls go to the bridges through Fabric_1_21_11_to_26_1, which only Fabric mods take,
        // because some of them are keyed on vanilla classes that Forge and NeoForge mods call too.
    }
}
