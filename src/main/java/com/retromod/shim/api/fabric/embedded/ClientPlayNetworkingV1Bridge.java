/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.api.fabric.embedded;

import com.retromod.shim.api.fabric.embedded.RawChannels.Direction;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Collections;
import java.util.Set;

/** Old raw-channel client networking on Fabric API's typed payloads, for a host in either name set. */
public final class ClientPlayNetworkingV1Bridge {

    private static final String CLIENT_PLAY = "net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking";

    private ClientPlayNetworkingV1Bridge() {}

    // Redirect targets take Object, so one descriptor serves the intermediary and Mojang call sites.

    /** Old {@code registerGlobalReceiver(Identifier, PlayChannelHandler)}. */
    public static boolean registerGlobalReceiver(Object id, Object oldHandler) {
        RawChannelPayloads.ClientDelegate delegate = RawChannelPayloads.clientDelegate();
        if (delegate != null) return delegate.registerGlobalReceiver(id, oldHandler);
        return register(true, id, oldHandler);
    }

    /** Old {@code registerReceiver(Identifier, PlayChannelHandler)}, for the current connection. */
    public static boolean registerReceiver(Object id, Object oldHandler) {
        RawChannelPayloads.ClientDelegate delegate = RawChannelPayloads.clientDelegate();
        if (delegate != null) return delegate.registerReceiver(id, oldHandler);
        return register(false, id, oldHandler);
    }

    /** Old {@code unregisterGlobalReceiver(Identifier)}, which returned the old handler. */
    public static Object unregisterGlobalReceiver(Object id) {
        return unregister(true, id);
    }

    /** Old {@code unregisterReceiver(Identifier)}, which returned the old handler. */
    public static Object unregisterReceiver(Object id) {
        return unregister(false, id);
    }

    /** Old {@code send(Identifier, FriendlyByteBuf)}. */
    public static void send(Object id, Object buf) {
        RawChannelPayloads.ClientDelegate delegate = RawChannelPayloads.clientDelegate();
        if (delegate != null) {
            delegate.send(id, buf);
            return;
        }
        if (!RawChannels.claim(Direction.SERVERBOUND_PLAY, id)) {
            RawChannels.reportOnce(id + "#client-send", "Another mod registered channel {} with its own payload "
                    + "type, so an old mod's packet on it was dropped.", id);
            return;
        }
        RawChannels.call(clientPlay(), "send", null, RawChannels.payload(id, RawChannels.readable(buf)));
    }

    /** Old {@code createC2SPacket(Identifier, buf)}, and a 1.20.1 mod's own payload packet constructor. */
    public static Object createC2SPacket(Object id, Object buf) {
        Object payload;
        if (RawChannels.claim(Direction.SERVERBOUND_PLAY, id)) {
            payload = RawChannels.payload(id, RawChannels.readable(buf));
        } else {
            // On a channel another mod owns the packet carries a payload the server reads and ignores.
            RawChannels.reportOnce(id + "#client-create", "Another mod registered channel {} with its own payload "
                    + "type, so an old mod's packet on it was built empty and the server ignores it.", id);
            payload = RawChannels.discardedPayload(id);
        }
        // 26.x renamed createC2SPacket to createServerboundPacket.
        Method create = RawChannels.fitting(clientPlay(), "createC2SPacket", payload);
        if (create == null) create = RawChannels.fitting(clientPlay(), "createServerboundPacket", payload);
        if (create == null) throw new IllegalStateException("Fabric API has no serverbound payload packet factory");
        return RawChannels.invoke(create, null, payload);
    }

    /** Old {@code canSend(Identifier)}; the host's id form reads the server's channel list. */
    public static boolean canSend(Object id) {
        RawChannelPayloads.ClientDelegate delegate = RawChannelPayloads.clientDelegate();
        if (delegate != null) return delegate.canSend(id);
        return Boolean.TRUE.equals(RawChannels.call(clientPlay(), "canSend", null, id));
    }

    /** Old {@code getSendable() : Set} (channels we've registered for sending). */
    public static Set<Object> getSendable() {
        return Collections.emptySet();
    }

    /** Registers a host receiver for {@code id}, global or for this connection, that calls the old handler. */
    private static boolean register(boolean global, Object id, Object oldHandler) {
        if (!RawChannels.claim(Direction.CLIENTBOUND_PLAY, id)) {
            RawChannels.reportOnce(id + "#client-receive", "Another mod registered channel {} with its own payload "
                    + "type, so an old mod's receiver for it was not registered.", id);
            return false;
        }
        // The reply direction too, so a channel used both ways is registered before the connection.
        RawChannels.claim(Direction.SERVERBOUND_PLAY, id);
        Class<?> handlerType = RawChannels.hostClass(CLIENT_PLAY + "$PlayPayloadHandler");
        Object receiver = Proxy.newProxyInstance(handlerType.getClassLoader(), new Class<?>[]{handlerType},
                new ClientReceiver(id, oldHandler));
        Object registered = RawChannels.call(clientPlay(), global ? "registerGlobalReceiver" : "registerReceiver",
                null, RawChannels.type(id), receiver);
        return Boolean.TRUE.equals(registered);
    }

    /** Unregisters the receiver for {@code id} and returns the old mod's handler, or null. */
    private static Object unregister(boolean global, Object id) {
        Object removed = RawChannels.call(clientPlay(), global ? "unregisterGlobalReceiver" : "unregisterReceiver",
                null, id);
        if (removed == null) return null;
        if (Proxy.isProxyClass(removed.getClass()) && Proxy.getInvocationHandler(removed) instanceof ClientReceiver own) {
            return own.legacy;
        }
        // A receiver another mod registered goes back, and the old call gets null as for an empty channel.
        RawChannels.call(clientPlay(), global ? "registerGlobalReceiver" : "registerReceiver", null,
                RawChannels.type(id), removed);
        return null;
    }

    /** Calls an old client handler with the arguments it used to get. */
    private static void dispatch(Object id, Object legacy, Object payload, Object context) {
        Class<?> contextType = RawChannels.hostClass(CLIENT_PLAY + "$Context");
        Object client = RawChannels.call(contextType, "client", context);
        Object sender = RawChannels.call(contextType, "responseSender", context);
        Object connection = RawChannels.memberOfType(client, RawChannels.hostClass(
                "net.minecraft.client.multiplayer.ClientPacketListener", "net.minecraft.class_634"));
        RawChannels.receive(id, legacy, client, connection, RawChannels.buf(RawChannels.bytes(payload)), sender);
    }

    private static Class<?> clientPlay() {
        return RawChannels.hostClass(CLIENT_PLAY);
    }

    /** Backs one host receiver: its receive method runs the old handler, and it equals only itself. */
    private static final class ClientReceiver implements InvocationHandler {
        final Object id;
        final Object legacy;

        ClientReceiver(Object id, Object legacy) {
            this.id = id;
            this.legacy = legacy;
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            if (method.getName().equals("receive") && args != null && args.length == 2) {
                dispatch(id, legacy, args[0], args[1]);
                return null;
            }
            return switch (method.getName()) {
                case "hashCode" -> System.identityHashCode(proxy);
                case "equals" -> proxy == (args != null ? args[0] : null);
                case "toString" -> "RetromodClientChannelReceiver[" + id + "]";
                default -> method.isDefault() ? InvocationHandler.invokeDefault(proxy, method, args) : null;
            };
        }
    }
}
