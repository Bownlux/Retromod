package net.fabricmc.fabric.impl.networking;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.LoginPacketSender;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.class_2540;
import net.minecraft.class_2596;
import net.minecraft.class_2658;
import net.minecraft.class_2817;
import net.minecraft.class_2960;
import net.minecraft.class_310;
import net.minecraft.class_3222;
import net.minecraft.class_3244;
import net.minecraft.class_746;
import net.minecraft.class_7648;
import net.minecraft.class_8710;
import net.minecraft.class_8711;
import net.minecraft.class_9129;
import net.minecraft.server.MinecraftServer;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * One side of a connection in this class loader. A test runs a server and a client in two loaders
 * and moves the encoded frames between them, so each side encodes and decodes with its own registry.
 */
@SuppressWarnings({"unchecked", "rawtypes"})
public final class IntermediaryWire {
    public static final String SERVER = "server";
    public static final String CLIENT = "client";

    public static final MinecraftServer MINECRAFT_SERVER = new MinecraftServer();
    public static final class_3222 PLAYER = new class_3222(MINECRAFT_SERVER);
    public static final class_3244 CONNECTION = new class_3244();
    public static final PacketSender SERVER_SENDER = new ServerPlayNetworkAddon();
    public static final PacketSender CLIENT_SENDER = new ClientPlayNetworkAddon();
    public static final LoginPacketSender LOGIN_SENDER = new ServerLoginNetworkAddon();

    /** Frames each side wrote, in order: the channel id, then the payload as its registered codec wrote it. */
    public static final List<byte[]> TO_CLIENT = new ArrayList<>();
    public static final List<byte[]> TO_SERVER = new ArrayList<>();
    /** What happened on this side, one line per event. */
    public static final List<String> LOG = new ArrayList<>();

    private static final Map<String, Map<class_2960, Object>> RECEIVERS = new HashMap<>();
    private static final Map<String, Set<class_2960>> ANNOUNCED = new HashMap<>();

    static {
        PLAYER.field_13987 = CONNECTION;
        CONNECTION.field_14140 = PLAYER;
    }

    private IntermediaryWire() {}

    /** Registers a receiver, refusing a channel with no payload type as Fabric API 0.116 does. */
    public static boolean register(String side, boolean global, class_8710.class_9154<?> type, Object handler) {
        if (receiveRegistry(side).get(type.comp_2242()) == null) {
            throw new IllegalArgumentException("Cannot register handler as no payload type has been registered with name \""
                    + type.comp_2242() + "\" for " + side);
        }
        return receivers(side, global).putIfAbsent(type.comp_2242(), handler) == null;
    }

    public static Object unregister(String side, boolean global, class_2960 id) {
        return receivers(side, global).remove(id);
    }

    /** The channels this side receives, as its register packet would list them. */
    public static Set<String> receiverChannels(String side) {
        Set<String> ids = new TreeSet<>();
        for (class_2960 id : receivers(side, true).keySet()) ids.add(id.toString());
        for (class_2960 id : receivers(side, false).keySet()) ids.add(id.toString());
        return ids;
    }

    /** What the other side said it receives. */
    public static void announce(String side, Set<String> ids) {
        Set<class_2960> channels = ANNOUNCED.computeIfAbsent(side, k -> new HashSet<>());
        for (String id : ids) {
            String[] parts = id.split(":", 2);
            channels.add(class_2960.method_60655(parts[0], parts[1]));
        }
    }

    public static boolean canSend(String side, class_2960 id) {
        return ANNOUNCED.getOrDefault(side, Set.of()).contains(id);
    }

    /** Runs the server's queued tasks, as its next tick would. */
    public static void runServerTasks() { MINECRAFT_SERVER.runTasks(); }

    /** Runs the client's queued tasks, as its next frame would. */
    public static void runClientTasks() { class_310.method_1551().runTasks(); }

    public static void sendFromServer(class_2596<?> packet) {
        if (!(packet instanceof class_2658 payloadPacket)) throw new IllegalStateException("not a payload packet: " + packet);
        TO_CLIENT.add(encode(PayloadTypeRegistryImpl.PLAY_S2C, payloadPacket.comp_1646()));
    }

    public static void sendFromClient(class_2596<?> packet) {
        if (!(packet instanceof class_2817 payloadPacket)) throw new IllegalStateException("not a payload packet: " + packet);
        TO_SERVER.add(encode(PayloadTypeRegistryImpl.PLAY_C2S, payloadPacket.comp_1647()));
    }

    /** Reads one frame the server wrote and hands its payload to this side's client receiver. */
    public static void deliverToClient(byte[] frame) {
        Object payload = decode(PayloadTypeRegistryImpl.PLAY_S2C, frame, "client");
        if (payload == null) return;
        class_2960 id = ((class_8710) payload).method_56479().comp_2242();
        Object handler = receiver(CLIENT, id);
        LOG.add((handler == null ? "client dropped " : "client received ") + id);
        if (handler == null) return;
        ((ClientPlayNetworking.PlayPayloadHandler) handler).receive((class_8710) payload, new ClientPlayNetworking.Context() {
            public class_310 client() { return class_310.method_1551(); }
            public class_746 player() { return new class_746(); }
            public PacketSender responseSender() { return CLIENT_SENDER; }
        });
    }

    /** Reads one frame the client wrote and hands its payload to this side's server receiver. */
    public static void deliverToServer(byte[] frame) {
        Object payload = decode(PayloadTypeRegistryImpl.PLAY_C2S, frame, "server");
        if (payload == null) return;
        class_2960 id = ((class_8710) payload).method_56479().comp_2242();
        Object handler = receiver(SERVER, id);
        LOG.add((handler == null ? "server dropped " : "server received ") + id);
        if (handler == null) return;
        ((ServerPlayNetworking.PlayPayloadHandler) handler).receive((class_8710) payload, new ServerPlayNetworking.Context() {
            public MinecraftServer server() { return MINECRAFT_SERVER; }
            public class_3222 player() { return PLAYER; }
            public PacketSender responseSender() { return SERVER_SENDER; }
        });
    }

    // The vanilla payload codec looks the id up in the side's registry; one it does not know is written
    // as the id alone only for a discarded payload, and any other payload fails to encode.
    private static byte[] encode(PayloadTypeRegistryImpl registry, class_8710 payload) {
        class_2960 id = payload.method_56479().comp_2242();
        ByteBuf out = Unpooled.buffer();
        byte[] name = id.toString().getBytes(StandardCharsets.UTF_8);
        out.writeInt(name.length);
        out.writeBytes(name);
        class_8710.class_9155 entry = registry.get(id);
        if (entry == null && !(payload instanceof class_8711)) {
            throw new IllegalStateException("Failed to encode packet: no payload type " + id);
        }
        if (entry != null) entry.comp_2244().encode(new class_9129(out, null), payload);
        byte[] frame = new byte[out.readableBytes()];
        out.readBytes(frame);
        return frame;
    }

    private static Object decode(PayloadTypeRegistryImpl registry, byte[] frame, String side) {
        ByteBuf in = Unpooled.wrappedBuffer(frame);
        byte[] name = new byte[in.readInt()];
        in.readBytes(name);
        String[] parts = new String(name, StandardCharsets.UTF_8).split(":", 2);
        class_2960 id = class_2960.method_60655(parts[0], parts[1]);
        class_8710.class_9155 entry = registry.get(id);
        if (entry == null) {
            LOG.add(side + " discarded " + id);
            return null;
        }
        Object payload = entry.comp_2244().decode(new class_9129(in, null));
        if (in.readableBytes() != 0) throw new IllegalStateException("The codec for " + id + " left bytes unread");
        return payload;
    }

    private static Object receiver(String side, class_2960 id) {
        Object connection = receivers(side, false).get(id);
        return connection != null ? connection : receivers(side, true).get(id);
    }

    private static Map<class_2960, Object> receivers(String side, boolean global) {
        return RECEIVERS.computeIfAbsent(side + (global ? " global" : " connection"), k -> new HashMap<>());
    }

    private static PayloadTypeRegistryImpl receiveRegistry(String side) {
        return SERVER.equals(side) ? PayloadTypeRegistryImpl.PLAY_C2S : PayloadTypeRegistryImpl.PLAY_S2C;
    }

    /** A packet sent during login: a raw channel and its bytes. */
    public record LoginPacket(class_2960 channel, int size) implements class_2596<Object> {}

    /** The server's play sender, named like Fabric API's own addon. */
    static final class ServerPlayNetworkAddon implements PacketSender {
        public class_2596<?> createPacket(class_8710 payload) { return new class_2658(payload); }
        public void sendPacket(class_2596<?> packet, class_7648 callback) {
            sendFromServer(packet);
            if (callback != null) callback.method_45083();
        }
    }

    /** The client's play sender. */
    static final class ClientPlayNetworkAddon implements PacketSender {
        public class_2596<?> createPacket(class_8710 payload) { return new class_2817(payload); }
        public void sendPacket(class_2596<?> packet, class_7648 callback) { sendFromClient(packet); }
    }

    /** Login still sends raw channels; a payload there is refused, as on Fabric API 0.116. */
    static final class ServerLoginNetworkAddon implements LoginPacketSender {
        public class_2596<?> createPacket(class_8710 payload) {
            throw new UnsupportedOperationException("Cannot send CustomPayload during login");
        }
        public class_2596<?> createPacket(class_2960 channel, class_2540 buf) { return new LoginPacket(channel, buf.readableBytes()); }
        public void sendPacket(class_2596<?> packet, class_7648 callback) {
            if (packet instanceof LoginPacket login) LOG.add("login " + login.channel() + " " + login.size());
        }
    }
}
