package net.fabricmc.fabric.api.networking.v1;

import net.fabricmc.fabric.impl.networking.IntermediaryWire;
import net.minecraft.class_2596;
import net.minecraft.class_2658;
import net.minecraft.class_2960;
import net.minecraft.class_3222;
import net.minecraft.class_3244;
import net.minecraft.class_8710;
import net.minecraft.server.MinecraftServer;

/** The 1.21.1 server play API: typed payloads only. */
public final class ServerPlayNetworking {
    private ServerPlayNetworking() {}

    public static <T extends class_8710> boolean registerGlobalReceiver(class_8710.class_9154<T> type, PlayPayloadHandler<T> handler) {
        return IntermediaryWire.register(IntermediaryWire.SERVER, true, type, handler);
    }
    public static <T extends class_8710> boolean registerReceiver(class_3244 connection, class_8710.class_9154<T> type, PlayPayloadHandler<T> handler) {
        return IntermediaryWire.register(IntermediaryWire.SERVER, false, type, handler);
    }
    public static PlayPayloadHandler<?> unregisterGlobalReceiver(class_2960 id) {
        return (PlayPayloadHandler<?>) IntermediaryWire.unregister(IntermediaryWire.SERVER, true, id);
    }
    public static PlayPayloadHandler<?> unregisterReceiver(class_3244 connection, class_2960 id) {
        return (PlayPayloadHandler<?>) IntermediaryWire.unregister(IntermediaryWire.SERVER, false, id);
    }
    public static boolean canSend(class_3222 player, class_2960 id) { return IntermediaryWire.canSend(IntermediaryWire.SERVER, id); }
    public static boolean canSend(class_3222 player, class_8710.class_9154<?> type) { return canSend(player, type.comp_2242()); }
    public static boolean canSend(class_3244 connection, class_2960 id) { return IntermediaryWire.canSend(IntermediaryWire.SERVER, id); }
    public static boolean canSend(class_3244 connection, class_8710.class_9154<?> type) { return canSend(connection, type.comp_2242()); }
    public static <T extends class_8710> class_2596<?> createS2CPacket(T payload) { return new class_2658(payload); }
    public static PacketSender getSender(class_3222 player) { return IntermediaryWire.SERVER_SENDER; }
    public static void send(class_3222 player, class_8710 payload) { IntermediaryWire.sendFromServer(new class_2658(payload)); }

    @FunctionalInterface
    public interface PlayPayloadHandler<T extends class_8710> {
        void receive(T payload, Context context);
    }

    public interface Context {
        MinecraftServer server();
        class_3222 player();
        PacketSender responseSender();
    }
}
