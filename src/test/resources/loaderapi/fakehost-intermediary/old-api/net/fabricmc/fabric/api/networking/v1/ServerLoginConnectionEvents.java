package net.fabricmc.fabric.api.networking.v1;

import net.minecraft.class_3248;
import net.minecraft.server.MinecraftServer;

/** 1.20.1: the login start event hands a PacketSender; compile only. */
public final class ServerLoginConnectionEvents {
    private ServerLoginConnectionEvents() {}

    @FunctionalInterface
    public interface QueryStart {
        void onLoginStart(class_3248 handler, MinecraftServer server, PacketSender sender,
                ServerLoginNetworking.LoginSynchronizer synchronizer);
    }
}
