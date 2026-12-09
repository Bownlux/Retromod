package net.fabricmc.fabric.api.client.networking.v1;

import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.minecraft.class_2540;
import net.minecraft.class_2596;
import net.minecraft.class_2960;
import net.minecraft.class_310;
import net.minecraft.class_634;

/** The 1.20.1 raw channel API; compile only. */
public final class ClientPlayNetworking {
    private ClientPlayNetworking() {}

    public static boolean registerGlobalReceiver(class_2960 channel, PlayChannelHandler handler) { throw new UnsupportedOperationException(); }
    public static boolean registerReceiver(class_2960 channel, PlayChannelHandler handler) { throw new UnsupportedOperationException(); }
    public static PlayChannelHandler unregisterGlobalReceiver(class_2960 channel) { throw new UnsupportedOperationException(); }
    public static PlayChannelHandler unregisterReceiver(class_2960 channel) { throw new UnsupportedOperationException(); }
    public static boolean canSend(class_2960 channel) { throw new UnsupportedOperationException(); }
    public static class_2596<?> createC2SPacket(class_2960 channel, class_2540 buf) { throw new UnsupportedOperationException(); }
    public static void send(class_2960 channel, class_2540 buf) { throw new UnsupportedOperationException(); }

    @FunctionalInterface
    public interface PlayChannelHandler {
        void receive(class_310 client, class_634 handler, class_2540 buf, PacketSender responseSender);
    }
}
