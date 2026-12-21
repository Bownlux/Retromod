/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26.net;

import com.retromod.loaderapi.fabric.v26.HostLink;
import com.retromod.loaderapi.fabric.v26.HostLink.Member;
import com.retromod.loaderapi.fabric.v26.net.LegacyChannels.Flow;
import com.retromod.loaderapi.fabric.v26.net.LegacyChannels.Phase;
import com.retromod.loaderapi.fabric.v26.net.shared.LegacyPacketConsumer;
import com.retromod.loaderapi.fabric.v26.net.shared.LegacyPacketContext;

/** The old networking v0 packet registries on 26.x, served by the raw play channels of batch N1. */
public final class LegacyV0Networking {

    private static final String LOCAL_PLAYER = "net/minecraft/client/player/LocalPlayer";
    private static final String ENV_TYPE = "net/fabricmc/api/EnvType";
    static final Member SERVER_SENDER = Member.staticMethod(Endpoint.SERVER_PLAY.networking,
            "getSender", "(L" + HostNet.SERVER_PLAYER + ";)L" + HostNet.SENDER + ";");
    static final Member CLIENT_SENDER = Member.staticMethod(Endpoint.CLIENT_PLAY.networking,
            "getSender", "()L" + HostNet.SENDER + ";");

    private LegacyV0Networking() {}

    // ---- Server side: the old ServerSidePacketRegistry ---------------------------------------

    /** Old {@code ServerSidePacketRegistry.register}; a second consumer on a channel replaces the first, as v0 did. */
    public static void serverRegister(Object id, Object consumer) {
        register(Endpoint.SERVER_PLAY, id, consumer, serverDispatch(consumer));
    }

    /** Old {@code ServerSidePacketRegistry.unregister}. */
    public static void serverUnregister(Object id) {
        LegacyChannels.unregisterReceiver(Endpoint.SERVER_PLAY, null, id);
    }

    /** Old {@code ServerSidePacketRegistry.toPacket}: a clientbound packet on the channel. */
    public static Object serverPacket(Object id, Object buf) {
        return LegacyChannels.serverCreatePacket(id, buf);
    }

    /** Old {@code canPlayerReceive}; a player that is not a server player cannot receive. */
    public static boolean serverCanSend(Object player, Object id) {
        if (!HostNet.isInstance(HostNet.SERVER_PLAYER, player)) return false;
        return LegacyChannels.canSend(Endpoint.SERVER_PLAY, player, id);
    }

    /** Old {@code sendToPlayer(Player, Identifier, FriendlyByteBuf[, listener])}. */
    public static void serverSend(Object player, Object id, Object buf, Object listener) {
        requireServerPlayer(player);
        if (listener == null) {
            LegacyChannels.serverSend(player, id, buf);
        } else {
            LegacyPacketSenders.sendRawWithListener(serverSender(player), id, buf, listener);
        }
    }

    /** Old {@code sendToPlayer(Player, Packet[, listener])}. */
    public static void serverSendPacket(Object player, Object packet, Object listener) {
        requireServerPlayer(player);
        LegacyPacketSenders.sendPacketWithListener(serverSender(player), packet, listener);
    }

    // ---- Client side: the old ClientSidePacketRegistry ---------------------------------------

    /** Old {@code ClientSidePacketRegistry.register}; a second consumer on a channel replaces the first, as v0 did. */
    public static void clientRegister(Object id, Object consumer) {
        register(Endpoint.CLIENT_PLAY, id, consumer, clientDispatch(consumer));
    }

    /** Old {@code ClientSidePacketRegistry.unregister}. */
    public static void clientUnregister(Object id) {
        LegacyChannels.unregisterReceiver(Endpoint.CLIENT_PLAY, null, id);
    }

    /** Old {@code ClientSidePacketRegistry.toPacket}: a serverbound packet on the channel. */
    public static Object clientPacket(Object id, Object buf) {
        return LegacyChannels.clientCreatePacket(id, buf);
    }

    /** Old {@code canServerReceive}. */
    public static boolean clientCanSend(Object id) {
        return LegacyChannels.clientCanSend(id);
    }

    /** Old {@code sendToServer(Identifier, FriendlyByteBuf[, listener])}. */
    public static void clientSend(Object id, Object buf, Object listener) {
        if (listener == null) {
            LegacyChannels.clientSend(id, buf);
        } else {
            LegacyPacketSenders.sendRawWithListener(clientSender(), id, buf, listener);
        }
    }

    /** Old {@code sendToServer(Packet[, listener])}. */
    public static void clientSendPacket(Object packet, Object listener) {
        LegacyPacketSenders.sendPacketWithListener(clientSender(), packet, listener);
    }

    // ---- Receiving ---------------------------------------------------------------------------

    /** Registers a host receiver for an old consumer, replacing one this runtime registered before. */
    private static void register(Endpoint endpoint, Object id, Object consumer,
            ReceiverAdapters.Dispatch dispatch) {
        if (LegacyChannels.registerReceiver(endpoint, null, id, consumer, dispatch)) return;
        // Old v0 replaced a consumer registered twice; a channel another mod owns stays its own.
        if (LegacyChannels.unregisterReceiver(endpoint, null, id) != null) {
            LegacyChannels.registerReceiver(endpoint, null, id, consumer, dispatch);
        }
    }

    /** Hands a server payload to an old consumer with the sending player and the server as its task queue. */
    private static ReceiverAdapters.Dispatch serverDispatch(Object consumer) {
        return (payload, context) -> {
            Object player = HostNet.call(Endpoint.SERVER_PLAY.context("player", HostNet.SERVER_PLAYER), context);
            Object server = HostNet.call(Endpoint.SERVER_PLAY.context("server", HostNet.MINECRAFT_SERVER),
                    context);
            accept(consumer, new Context("SERVER", player, server), payload);
        };
    }

    /** Hands a client payload to an old consumer with the client's player and the client as its task queue. */
    private static ReceiverAdapters.Dispatch clientDispatch(Object consumer) {
        return (payload, context) -> {
            Object client = HostNet.call(Endpoint.CLIENT_PLAY.context("client", HostNet.MINECRAFT), context);
            Object player = HostNet.call(Endpoint.CLIENT_PLAY.context("player", LOCAL_PLAYER), context);
            accept(consumer, new Context("CLIENT", player, client), payload);
        };
    }

    private static void accept(Object consumer, Context context, Object payload) {
        Object buf = HostNet.newBuf(ReceiverAdapters.bytesOf(payload));
        if (!(consumer instanceof LegacyPacketConsumer typed)) {
            throw new IllegalStateException(consumer.getClass().getName() + " is not an old packet "
                    + "consumer that the loader API runtime translated, so it cannot receive this packet");
        }
        typed.acceptLegacyV0Packet(context, buf);
    }

    // ---- Small helpers -----------------------------------------------------------------------

    /** Old v0 refused a player that was not a server player, so this keeps that error. */
    private static void requireServerPlayer(Object player) {
        if (!HostNet.isInstance(HostNet.SERVER_PLAYER, player)) {
            throw new IllegalArgumentException("An old mod sent a packet to " + player + ", which is "
                    + "not a server player. Networking v0 could only send to server players.");
        }
    }

    private static Object serverSender(Object player) {
        return SenderRoles.remember(HostNet.call(SERVER_SENDER, player), Phase.PLAY, Flow.CLIENTBOUND);
    }

    private static Object clientSender() {
        return SenderRoles.remember(HostNet.call(CLIENT_SENDER), Phase.PLAY, Flow.SERVERBOUND);
    }

    /** The {@code PacketContext} one old consumer receives. */
    private record Context(String side, Object player, Object taskQueue) implements LegacyPacketContext {

        @Override
        public Object legacyV0Environment() {
            // Fabric Loader's EnvType, looked up so Retromod's jar does not link against the loader.
            @SuppressWarnings({"unchecked", "rawtypes"})
            Object value = HostLink.type(ENV_TYPE).map(type -> Enum.valueOf((Class) type, side)).orElse(null);
            return value;
        }

        @Override
        public Object legacyV0Player() {
            return player;
        }

        @Override
        public Object legacyV0TaskQueue() {
            return taskQueue;
        }
    }
}
