package net.fabricmc.fabric.api.networking.v1;

import net.minecraft.class_2540;
import net.minecraft.class_2596;
import net.minecraft.class_2960;
import net.minecraft.class_3222;
import net.minecraft.class_3244;
import net.minecraft.server.MinecraftServer;

/** The 1.20.1 raw channel API; compile only. */
public final class ServerPlayNetworking {
    private ServerPlayNetworking() {}

    public static boolean registerGlobalReceiver(class_2960 channel, PlayChannelHandler handler) { throw new UnsupportedOperationException(); }
    public static boolean registerReceiver(class_3244 connection, class_2960 channel, PlayChannelHandler handler) { throw new UnsupportedOperationException(); }
    public static PlayChannelHandler unregisterGlobalReceiver(class_2960 channel) { throw new UnsupportedOperationException(); }
    public static PlayChannelHandler unregisterReceiver(class_3244 connection, class_2960 channel) { throw new UnsupportedOperationException(); }
    public static boolean canSend(class_3222 player, class_2960 channel) { throw new UnsupportedOperationException(); }
    public static class_2596<?> createS2CPacket(class_2960 channel, class_2540 buf) { throw new UnsupportedOperationException(); }
    public static void send(class_3222 player, class_2960 channel, class_2540 buf) { throw new UnsupportedOperationException(); }
    public static MinecraftServer getServer(class_3244 connection) { throw new UnsupportedOperationException(); }

    @FunctionalInterface
    public interface PlayChannelHandler {
        void receive(MinecraftServer server, class_3222 player, class_3244 handler, class_2540 buf, PacketSender responseSender);
    }
}
