package oldmod;

import fixture.Wire;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.fabricmc.fabric.api.networking.v1.ServerLoginConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.class_2540;
import net.minecraft.class_2658;
import net.minecraft.class_2817;
import net.minecraft.class_2960;
import net.minecraft.class_3222;
import net.minecraft.class_3244;
import net.minecraft.server.MinecraftServer;

/** A 1.20.1 Fabric mod's networking, in the shapes Cardinal Components, Trinkets, AppleSkin and Architectury use. */
public final class OldChannels {
    private OldChannels() {}

    /** A server receiver that answers through its response sender. */
    public static boolean serverEcho(class_2960 request, class_2960 reply) {
        return ServerPlayNetworking.registerGlobalReceiver(request, (server, player, handler, buf, sender) -> {
            int value = buf.readInt();
            Wire.note("server got " + value + " with server " + (server != null) + ", player " + (player != null)
                    + ", connection " + (handler != null));
            sender.sendPacket(reply, Wire.buf(value + 1));
        });
    }

    /** A client receiver. */
    public static boolean clientListen(class_2960 channel) {
        return ClientPlayNetworking.registerGlobalReceiver(channel, (client, handler, buf, sender) -> {
            Wire.record("client got", buf);
        });
    }

    public static void clientSend(class_2960 channel, int value) {
        ClientPlayNetworking.send(channel, Wire.buf(value));
    }

    public static boolean clientCanSend(class_2960 channel) {
        return ClientPlayNetworking.canSend(channel);
    }

    /** Cardinal Components 5: builds the packet, casts it to the payload packet, sends it through the connection. */
    public static void ccaSync(class_3222 player, class_2960 channel, int value) {
        class_2658 packet = (class_2658) ServerPlayNetworking.createS2CPacket(channel, Wire.buf(value));
        player.field_13987.method_14364(packet);
    }

    /** AppleSkin: builds the vanilla packet itself. */
    public static void ownPacket(class_3222 player, class_2960 channel, int value) {
        player.field_13987.method_14364(new class_2658(channel, Wire.buf(value)));
    }

    /** Architectury 9: the client builds its own packet too. */
    public static Object ownClientPacket(class_2960 channel, int value) {
        return new class_2817(channel, Wire.buf(value));
    }

    /** Trinkets and Comforts: send to one player. */
    public static void send(class_3222 player, class_2960 channel, int value) {
        ServerPlayNetworking.send(player, channel, Wire.buf(value));
    }

    public static boolean serverCanSend(class_3222 player, class_2960 channel) {
        return ServerPlayNetworking.canSend(player, channel);
    }

    /** A receiver class, as Farmer's Delight and Entity Culling write theirs. */
    public static final class ClassHandler implements ServerPlayNetworking.PlayChannelHandler {
        @Override
        public void receive(MinecraftServer server, class_3222 player, class_3244 handler, class_2540 buf,
                PacketSender responseSender) {
            Wire.record("class handler got", buf);
        }
    }

    public static boolean serverClassHandler(class_2960 channel, ClassHandler handler) {
        return ServerPlayNetworking.registerGlobalReceiver(channel, handler);
    }

    public static Object serverUnregister(class_2960 channel) {
        return ServerPlayNetworking.unregisterGlobalReceiver(channel);
    }

    public static boolean serverPerConnection(class_3244 connection, class_2960 channel) {
        return ServerPlayNetworking.registerReceiver(connection, channel, (server, player, handler, buf, sender) ->
                Wire.record("connection receiver got", buf));
    }

    public static Object serverUnregisterPerConnection(class_3244 connection, class_2960 channel) {
        return ServerPlayNetworking.unregisterReceiver(connection, channel);
    }

    /** A receiver whose body calls a method the host removed. */
    public static boolean serverBroken(class_2960 channel) {
        return ServerPlayNetworking.registerGlobalReceiver(channel, (server, player, handler, buf, sender) -> {
            throw new NoSuchMethodError("net.minecraft.class_2540.method_10819()");
        });
    }

    /** A receiver with a bug of its own. */
    public static boolean serverThrows(class_2960 channel) {
        return ServerPlayNetworking.registerGlobalReceiver(channel, (server, player, handler, buf, sender) -> {
            throw new IllegalStateException("the mod's own bug");
        });
    }

    /** A receiver that reads inline and hands the rest to the game thread, as old receivers on the netty thread did. */
    public static boolean serverDefers(class_2960 channel, boolean reachesRemovedMember) {
        return ServerPlayNetworking.registerGlobalReceiver(channel, (server, player, handler, buf, sender) -> {
            int value = buf.readInt();
            server.execute(() -> {
                if (reachesRemovedMember) throw new NoSuchMethodError("net.minecraft.class_1799.method_7969()");
                Wire.note("deferred work got " + value);
            });
        });
    }

    /** The same on the client. */
    public static boolean clientDefers(class_2960 channel) {
        return ClientPlayNetworking.registerGlobalReceiver(channel, (client, handler, buf, sender) -> {
            int value = buf.readInt();
            client.execute(() -> {
                if (value < 0) throw new NoSuchMethodError("net.minecraft.class_634.method_29091()");
                Wire.note("client deferred work got " + value);
            });
        });
    }

    /** Old {@code getServer(connection)}. */
    public static Object serverOf(class_3244 connection) {
        return ServerPlayNetworking.getServer(connection);
    }

    /** A login start listener that queries the client on a raw channel. */
    public static ServerLoginConnectionEvents.QueryStart loginStart(class_2960 channel) {
        return (handler, server, sender, synchronizer) -> {
            Wire.note("login start with server " + (server != null));
            sender.sendPacket(channel, Wire.buf(3));
        };
    }
}
