/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux
 */
package com.retromod.polyfill.fabric.embedded;

import com.retromod.shim.api.fabric.embedded.ClientPlayNetworkingV1Bridge;
import com.retromod.shim.api.fabric.embedded.RawChannels;
import com.retromod.shim.api.fabric.embedded.RawChannels.Direction;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

/** Old raw-channel server networking and {@code PacketSender} sends on Fabric API's typed payloads. */
public class FabricNetworkingBridge {

    /** Lets the loader API runtime take over this bridge while it is on. */
    public interface Delegate {
        boolean registerServerGlobalReceiver(Object channelId, Object handler);

        boolean registerClientGlobalReceiver(Object channelId, Object handler);

        void serverSend(Object player, Object channelId, Object buf);

        void clientSend(Object channelId, Object buf);
    }

    private static volatile Delegate delegate;

    /** Installs the runtime's channels; every entry point then forwards to them. */
    public static void installDelegate(Delegate runtime) {
        delegate = runtime;
    }

    private static final String NETWORKING = "net.fabricmc.fabric.api.networking.v1.";
    private static final String SERVER_PLAY = NETWORKING + "ServerPlayNetworking";

    // ---- The old ServerPlayNetworking members --------------------------------------------------

    /** Old {@code ServerPlayNetworking.registerGlobalReceiver(Identifier, PlayChannelHandler)}. */
    public static boolean registerServerGlobalReceiver(Object channelId, Object handler) {
        Delegate runtime = delegate;
        if (runtime != null) return runtime.registerServerGlobalReceiver(channelId, handler);
        return registerServer(null, channelId, handler);
    }

    /** Old {@code ServerPlayNetworking.registerReceiver(ServerGamePacketListenerImpl, Identifier, PlayChannelHandler)}. */
    public static boolean registerServerReceiver(Object listener, Object channelId, Object handler) {
        return registerServer(listener, channelId, handler);
    }

    /** Old {@code ServerPlayNetworking.unregisterGlobalReceiver(Identifier)}, which returned the old handler. */
    public static Object unregisterServerGlobalReceiver(Object channelId) {
        return unregisterServer(null, channelId);
    }

    /** Old {@code ServerPlayNetworking.unregisterReceiver(ServerGamePacketListenerImpl, Identifier)}. */
    public static Object unregisterServerReceiver(Object listener, Object channelId) {
        return unregisterServer(listener, channelId);
    }

    /** Old {@code ServerPlayNetworking.getServer(ServerGamePacketListenerImpl)}. */
    public static Object serverOf(Object listener) {
        return serverOfPlayer(RawChannels.memberOfType(listener, RawChannels.hostClass(
                "net.minecraft.server.level.ServerPlayer", "net.minecraft.class_3222")));
    }

    /** Old {@code ServerPlayNetworking.send(ServerPlayer, Identifier, FriendlyByteBuf)}. */
    public static void serverSend(Object player, Object channelId, Object buf) {
        Delegate runtime = delegate;
        if (runtime != null) {
            runtime.serverSend(player, channelId, buf);
            return;
        }
        Object payload = rawPayload(Direction.CLIENTBOUND_PLAY, channelId, buf);
        if (payload != null) RawChannels.call(serverPlay(), "send", null, player, payload);
    }

    /** Old {@code ServerPlayNetworking.createS2CPacket(Identifier, buf)}, and a 1.20.1 mod's own payload packet constructor. */
    public static Object serverCreatePacket(Object channelId, Object buf) {
        Object payload = rawPayloadOrDiscarded(Direction.CLIENTBOUND_PLAY, channelId, buf);
        // 26.x renamed createS2CPacket to createClientboundPacket.
        Method create = RawChannels.fitting(serverPlay(), "createS2CPacket", payload);
        if (create == null) create = RawChannels.fitting(serverPlay(), "createClientboundPacket", payload);
        if (create == null) throw new IllegalStateException("Fabric API has no clientbound payload packet factory");
        return RawChannels.invoke(create, null, payload);
    }

    // ---- The old PacketSender members ----------------------------------------------------------

    /** Old {@code PacketSender.sendPacket(Identifier, FriendlyByteBuf)}. */
    public static void senderSendRaw(Object sender, Object channelId, Object buf) {
        senderSendRawWithListener(sender, channelId, buf, null);
    }

    /** Old {@code PacketSender.sendPacket(Identifier, FriendlyByteBuf, listener)}, with either listener type. */
    public static void senderSendRawWithListener(Object sender, Object channelId, Object buf, Object listener) {
        // Login still sends raw channels, through LoginPacketSender's own members.
        Class<?> login = RawChannels.hostClass(NETWORKING + "LoginPacketSender");
        if (login.isInstance(sender)) {
            Method withListener = listener == null ? null
                    : RawChannels.fitting(login, "sendPacket", channelId, buf, listener);
            if (withListener != null) {
                RawChannels.invoke(withListener, sender, channelId, buf, listener);
                return;
            }
            if (listener != null) dropListener(channelId);
            RawChannels.call(login, "sendPacket", sender, channelId, buf);
            return;
        }
        Object payload = rawPayload(directionOf(sender), channelId, buf);
        if (payload == null) return;
        Class<?> senderType = RawChannels.hostClass(NETWORKING + "PacketSender");
        Method withListener = listener == null ? null : RawChannels.fitting(senderType, "sendPacket", payload, listener);
        if (withListener != null) {
            RawChannels.invoke(withListener, sender, payload, listener);
            return;
        }
        // A listener of a type the host no longer takes cannot be called; the packet still goes.
        if (listener != null) dropListener(channelId);
        RawChannels.call(senderType, "sendPacket", sender, payload);
    }

    /** Old {@code PacketSender.createPacket(Identifier, FriendlyByteBuf)}. */
    public static Object senderCreateRawPacket(Object sender, Object channelId, Object buf) {
        Class<?> login = RawChannels.hostClass(NETWORKING + "LoginPacketSender");
        if (login.isInstance(sender)) return RawChannels.call(login, "createPacket", sender, channelId, buf);
        Object payload = rawPayloadOrDiscarded(directionOf(sender), channelId, buf);
        return RawChannels.call(RawChannels.hostClass(NETWORKING + "PacketSender"), "createPacket", sender, payload);
    }

    // ---- The old client members, for jars that reach the client through this bridge -----------

    /** Old {@code ClientPlayNetworking.registerGlobalReceiver(Identifier, PlayChannelHandler)}. */
    public static boolean registerClientGlobalReceiver(Object channelId, Object handler) {
        Delegate runtime = delegate;
        if (runtime != null) return runtime.registerClientGlobalReceiver(channelId, handler);
        return ClientPlayNetworkingV1Bridge.registerGlobalReceiver(channelId, handler);
    }

    /** Old {@code ClientPlayNetworking.send(Identifier, FriendlyByteBuf)}. */
    public static void clientSend(Object channelId, Object buf) {
        Delegate runtime = delegate;
        if (runtime != null) {
            runtime.clientSend(channelId, buf);
            return;
        }
        ClientPlayNetworkingV1Bridge.send(channelId, buf);
    }

    /** Kept for jars translated when 1.20.4's {@code createS2CPacket} built no packet on these hosts. */
    public static void dropServerPacket(Object channelId, Object buf) {
        RawChannels.reportOnce(channelId + "#dropped", "A mod translated by an earlier Retromod build did not send "
                + "its packet on channel {}. Translate it again to send it.", channelId);
    }

    // ---- Receivers -----------------------------------------------------------------------------

    /** Registers a host receiver for {@code channelId} that hands each payload to the old handler. */
    private static boolean registerServer(Object listener, Object channelId, Object handler) {
        if (!RawChannels.claim(Direction.SERVERBOUND_PLAY, channelId)) {
            RawChannels.reportOnce(channelId + "#receive", "Another mod registered channel {} with its own payload "
                    + "type, so an old mod's receiver for it was not registered.", channelId);
            return false;
        }
        // The reply direction too, so a channel used both ways is registered before anyone connects.
        RawChannels.claim(Direction.CLIENTBOUND_PLAY, channelId);
        Class<?> handlerType = RawChannels.hostClass(SERVER_PLAY + "$PlayPayloadHandler");
        Object receiver = Proxy.newProxyInstance(handlerType.getClassLoader(), new Class<?>[]{handlerType},
                new ServerReceiver(channelId, handler));
        Object type = RawChannels.type(channelId);
        Object registered = listener == null
                ? RawChannels.call(serverPlay(), "registerGlobalReceiver", null, type, receiver)
                : RawChannels.call(serverPlay(), "registerReceiver", null, listener, type, receiver);
        return Boolean.TRUE.equals(registered);
    }

    /** Unregisters the receiver for {@code channelId} and returns the old mod's handler, or null. */
    private static Object unregisterServer(Object listener, Object channelId) {
        Object removed = listener == null
                ? RawChannels.call(serverPlay(), "unregisterGlobalReceiver", null, channelId)
                : RawChannels.call(serverPlay(), "unregisterReceiver", null, listener, channelId);
        if (removed == null) return null;
        if (Proxy.isProxyClass(removed.getClass()) && Proxy.getInvocationHandler(removed) instanceof ServerReceiver own) {
            return own.legacy;
        }
        // A receiver another mod registered goes back, and the old call gets null as for an empty channel.
        Object type = RawChannels.type(channelId);
        if (listener == null) {
            RawChannels.call(serverPlay(), "registerGlobalReceiver", null, type, removed);
        } else {
            RawChannels.call(serverPlay(), "registerReceiver", null, listener, type, removed);
        }
        return null;
    }

    /** Calls an old server handler with the arguments it used to get. */
    private static void dispatch(Object channelId, Object legacy, Object payload, Object context) {
        Class<?> contextType = RawChannels.hostClass(SERVER_PLAY + "$Context");
        Object player = RawChannels.call(contextType, "player", context);
        Object sender = RawChannels.call(contextType, "responseSender", context);
        // Fabric API for 1.20.5 has no server() on the context yet; the player knows its server there.
        Object server = RawChannels.fitting(contextType, "server") != null
                ? RawChannels.call(contextType, "server", context) : serverOfPlayer(player);
        Object connection = RawChannels.memberOfType(player, RawChannels.hostClass(
                "net.minecraft.server.network.ServerGamePacketListenerImpl", "net.minecraft.class_3244"));
        RawChannels.receive(channelId, legacy, server, player, connection, RawChannels.buf(RawChannels.bytes(payload)),
                sender);
    }

    /** A player's server: its own public field up to 1.21.8, its level's from 1.21.9, which made that field private. */
    private static Object serverOfPlayer(Object player) {
        Class<?> serverType = RawChannels.hostClass("net.minecraft.server.MinecraftServer");
        Object server = RawChannels.memberOfType(player, serverType);
        if (server != null) return server;
        Object level = RawChannels.memberOfType(player, RawChannels.hostClass(
                "net.minecraft.server.level.ServerLevel", "net.minecraft.class_3218"));
        return RawChannels.memberOfType(level, serverType);
    }

    /** Backs one host receiver: its receive method runs the old handler, and it equals only itself. */
    private static final class ServerReceiver implements InvocationHandler {
        final Object channelId;
        final Object legacy;

        ServerReceiver(Object channelId, Object legacy) {
            this.channelId = channelId;
            this.legacy = legacy;
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            if (method.getName().equals("receive") && args != null && args.length == 2) {
                dispatch(channelId, legacy, args[0], args[1]);
                return null;
            }
            return switch (method.getName()) {
                case "hashCode" -> System.identityHashCode(proxy);
                case "equals" -> proxy == (args != null ? args[0] : null);
                case "toString" -> "RetromodChannelReceiver[" + channelId + "]";
                default -> method.isDefault() ? InvocationHandler.invokeDefault(proxy, method, args) : null;
            };
        }
    }

    // ---- Payloads ------------------------------------------------------------------------------

    /** A raw payload for {@code buf} on {@code channelId}, or null when another mod owns the channel there. */
    private static Object rawPayload(Direction direction, Object channelId, Object buf) {
        if (!RawChannels.claim(direction, channelId)) {
            RawChannels.reportOnce(channelId + "#send", "Another mod registered channel {} with its own payload "
                    + "type, so an old mod's packet on it was dropped.", channelId);
            return null;
        }
        return RawChannels.payload(channelId, RawChannels.readable(buf));
    }

    /** A raw payload for {@code buf} on {@code channelId}, or a discarded one when another mod owns the channel there. */
    private static Object rawPayloadOrDiscarded(Direction direction, Object channelId, Object buf) {
        if (RawChannels.claim(direction, channelId)) {
            return RawChannels.payload(channelId, RawChannels.readable(buf));
        }
        // Old Fabric API built a packet whatever the channel, and a mod may send it without a null check.
        RawChannels.reportOnce(channelId + "#create", "Another mod registered channel {} with its own payload type, "
                + "so an old mod's packet on it was built empty and the other side ignores it.", channelId);
        return RawChannels.discardedPayload(channelId);
    }

    /** The registry a sender's packets go to. */
    private static Direction directionOf(Object sender) {
        // Fabric API's own senders are its networking addons, one class per phase and side.
        String addons = "net.fabricmc.fabric.impl.networking.";
        if (isInstance(addons + "server.ServerPlayNetworkAddon", sender)) return Direction.CLIENTBOUND_PLAY;
        if (isInstance(addons + "server.ServerConfigurationNetworkAddon", sender)) return Direction.CLIENTBOUND_CONFIGURATION;
        if (isInstance(addons + "client.ClientPlayNetworkAddon", sender)) return Direction.SERVERBOUND_PLAY;
        if (isInstance(addons + "client.ClientConfigurationNetworkAddon", sender)) return Direction.SERVERBOUND_CONFIGURATION;
        // A sender another mod wraps says its phase and side in its class name at best, as in ClientConfigurationSender.
        String name = sender.getClass().getSimpleName();
        boolean toServer = name.startsWith("Client");
        if (name.contains("Configuration")) {
            return toServer ? Direction.SERVERBOUND_CONFIGURATION : Direction.CLIENTBOUND_CONFIGURATION;
        }
        return toServer ? Direction.SERVERBOUND_PLAY : Direction.CLIENTBOUND_PLAY;
    }

    private static boolean isInstance(String className, Object value) {
        Class<?> type = RawChannels.optionalHostClass(className);
        return type != null && type.isInstance(value);
    }

    private static void dropListener(Object channelId) {
        RawChannels.reportOnce(channelId + "#listener", "An old mod's packet on channel {} was sent without its send "
                + "listener, because this Minecraft version takes another listener type.", channelId);
    }

    private static Class<?> serverPlay() {
        return RawChannels.hostClass(SERVER_PLAY);
    }
}
