package net.fabricmc.fabric.api.client.networking.v1;

import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.fabricmc.fabric.impl.networking.IntermediaryWire;
import net.minecraft.class_2596;
import net.minecraft.class_2817;
import net.minecraft.class_2960;
import net.minecraft.class_310;
import net.minecraft.class_746;
import net.minecraft.class_8710;

/** The 1.21.1 client play API: typed payloads only. */
public final class ClientPlayNetworking {
    private ClientPlayNetworking() {}

    public static <T extends class_8710> boolean registerGlobalReceiver(class_8710.class_9154<T> type, PlayPayloadHandler<T> handler) {
        return IntermediaryWire.register(IntermediaryWire.CLIENT, true, type, handler);
    }
    public static <T extends class_8710> boolean registerReceiver(class_8710.class_9154<T> type, PlayPayloadHandler<T> handler) {
        return IntermediaryWire.register(IntermediaryWire.CLIENT, false, type, handler);
    }
    public static PlayPayloadHandler<?> unregisterGlobalReceiver(class_2960 id) {
        return (PlayPayloadHandler<?>) IntermediaryWire.unregister(IntermediaryWire.CLIENT, true, id);
    }
    public static PlayPayloadHandler<?> unregisterReceiver(class_2960 id) {
        return (PlayPayloadHandler<?>) IntermediaryWire.unregister(IntermediaryWire.CLIENT, false, id);
    }
    public static boolean canSend(class_2960 id) { return IntermediaryWire.canSend(IntermediaryWire.CLIENT, id); }
    public static boolean canSend(class_8710.class_9154<?> type) { return canSend(type.comp_2242()); }
    public static <T extends class_8710> class_2596<?> createC2SPacket(T payload) { return new class_2817(payload); }
    public static PacketSender getSender() { return IntermediaryWire.CLIENT_SENDER; }
    public static void send(class_8710 payload) { IntermediaryWire.sendFromClient(new class_2817(payload)); }

    @FunctionalInterface
    public interface PlayPayloadHandler<T extends class_8710> {
        void receive(T payload, Context context);
    }

    public interface Context {
        class_310 client();
        class_746 player();
        PacketSender responseSender();
    }
}
