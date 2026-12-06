package net.fabricmc.fabric.api.networking.v1;

import net.minecraft.class_3248;
import net.minecraft.server.MinecraftServer;

public final class ServerLoginConnectionEvents {
    private ServerLoginConnectionEvents() {}

    /** 1.20.5 made the sender a LoginPacketSender. */
    @FunctionalInterface
    public interface QueryStart {
        void onLoginStart(class_3248 handler, MinecraftServer server, LoginPacketSender sender,
                ServerLoginNetworking.LoginSynchronizer synchronizer);
    }
}
