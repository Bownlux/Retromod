/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.fabric;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A translated 1.20.1 mod's old raw channels between a fake Fabric 1.21.1 server and client, each in
 * its own class loader: each side encodes with its own payload registry and the other decodes (#443).
 */
// The fake game threads are plain queues run on the test thread; the limit only guards against a regression that blocks.
@Timeout(60)
class OldChannelsOnIntermediaryHostTest {

    private static final String MOD = "oldmod.OldChannels";
    private static final String WIRE = "net.fabricmc.fabric.impl.networking.IntermediaryWire";

    private IntermediaryHost server;
    private IntermediaryHost client;

    @BeforeEach
    void start() throws Exception {
        server = IntermediaryHost.start();
        client = IntermediaryHost.start();
    }

    @AfterEach
    void stop() throws Exception {
        server.close();
        client.close();
    }

    @Test
    @DisplayName("A client packet reaches the server receiver, and its answer through the response sender reaches the client")
    void serverAndClientExchangePackets() throws Throwable {
        assertEquals(true, server.call(MOD, "serverEcho", server.id("oldmod:echo"), server.id("oldmod:reply")));
        assertEquals(true, client.call(MOD, "clientListen", client.id("oldmod:reply")));
        handshake();
        assertEquals(true, client.call(MOD, "clientCanSend", client.id("oldmod:echo")),
                "the server's register list names the old channel, so canSend answers from it");

        client.call(MOD, "clientSend", client.id("oldmod:echo"), 7);
        List<byte[]> toServer = client.takeFrames("TO_SERVER");
        assertEquals(1, toServer.size());
        assertArrayEquals(frame("oldmod:echo", 7), toServer.get(0),
                "the wire carries the channel id and the mod's own bytes, as before 1.20.5");
        server.call(WIRE, "deliverToServer", toServer.get(0));
        assertEquals(List.of("server got 7 with server true, player true, connection true"), server.events());

        List<byte[]> toClient = server.takeFrames("TO_CLIENT");
        assertEquals(1, toClient.size());
        client.call(WIRE, "deliverToClient", toClient.get(0));
        assertEquals(List.of("client got 8"), client.events());
    }

    @Test
    @DisplayName("Cardinal Components' built packet, AppleSkin's own packet and Trinkets' send all reach the client")
    void serverSendShapesArrive() throws Throwable {
        Object player = server.field(WIRE, "PLAYER");
        Object sync = server.id("oldmod:sync");
        client.call(MOD, "clientListen", client.id("oldmod:sync"));
        handshake();
        assertEquals(true, server.call(MOD, "serverCanSend", player, sync));

        server.call(MOD, "ccaSync", player, sync, 42);
        server.call(MOD, "ownPacket", player, sync, 43);
        server.call(MOD, "send", player, sync, 44);

        for (byte[] frame : server.takeFrames("TO_CLIENT")) client.call(WIRE, "deliverToClient", frame);
        assertEquals(List.of("client got 42", "client got 43", "client got 44"), client.events());
    }

    @Test
    @DisplayName("A client's own payload packet carries the raw bytes to the server")
    void clientOwnPacketArrives() throws Throwable {
        Object channel = server.id("oldmod:own");
        server.call(MOD, "serverPerConnection", server.field(WIRE, "CONNECTION"), channel);

        Object packet = client.call(MOD, "ownClientPacket", client.id("oldmod:own"), 9);
        assertEquals("net.minecraft.class_2817", packet.getClass().getName());
        client.call(WIRE, "sendFromClient", packet);
        for (byte[] frame : client.takeFrames("TO_SERVER")) server.call(WIRE, "deliverToServer", frame);
        assertEquals(List.of("connection receiver got 9"), server.events());
    }

    @Test
    @DisplayName("A receiver class gets its packets, and unregistering gives back the old handler")
    void receiverClassAndUnregister() throws Throwable {
        Object channel = server.id("oldmod:class");
        Object handler = server.create("oldmod.OldChannels$ClassHandler");
        assertEquals(true, server.call(MOD, "serverClassHandler", channel, handler));
        client.call(MOD, "clientSend", client.id("oldmod:class"), 5);
        for (byte[] frame : client.takeFrames("TO_SERVER")) server.call(WIRE, "deliverToServer", frame);
        assertEquals(List.of("class handler got 5"), server.events());

        assertSame(handler, server.call(MOD, "serverUnregister", channel));
        Object connection = server.field(WIRE, "CONNECTION");
        Object other = server.id("oldmod:connection");
        assertEquals(true, server.call(MOD, "serverPerConnection", connection, other));
        assertNotNull(server.call(MOD, "serverUnregisterPerConnection", connection, other),
                "the per-connection lambda comes back from unregisterReceiver");
    }

    @Test
    @DisplayName("A receiver that cannot run on this host drops its packet instead of failing the connection")
    void brokenReceiverDropsItsPacket() throws Throwable {
        server.call(MOD, "serverBroken", server.id("oldmod:broken"));
        client.call(MOD, "clientSend", client.id("oldmod:broken"), 1);
        for (byte[] frame : client.takeFrames("TO_SERVER")) {
            assertDoesNotThrow(() -> server.call(WIRE, "deliverToServer", frame));
        }
        assertEquals(List.of("server received oldmod:broken"), server.log());
        assertEquals(List.of(), server.events());
    }

    @Test
    @DisplayName("A receiver's own exception reaches the host, which logs it with its stack as for any receiver")
    void receiverExceptionReachesTheHost() throws Throwable {
        server.call(MOD, "serverThrows", server.id("oldmod:throws"));
        client.call(MOD, "clientSend", client.id("oldmod:throws"), 1);
        for (byte[] frame : client.takeFrames("TO_SERVER")) {
            IllegalStateException thrown = assertThrows(IllegalStateException.class,
                    () -> server.call(WIRE, "deliverToServer", frame));
            assertEquals("the mod's own bug", thrown.getMessage());
        }
    }

    @Test
    @DisplayName("Work a receiver hands to the server thread keeps the guard, so a removed member drops only that packet's work")
    void deferredServerWorkKeepsTheGuard() throws Throwable {
        server.call(MOD, "serverDefers", server.id("oldmod:deferred-broken"), true);
        server.call(MOD, "serverDefers", server.id("oldmod:deferred"), false);
        client.call(MOD, "clientSend", client.id("oldmod:deferred-broken"), 1);
        client.call(MOD, "clientSend", client.id("oldmod:deferred"), 2);
        for (byte[] frame : client.takeFrames("TO_SERVER")) server.call(WIRE, "deliverToServer", frame);
        assertEquals(List.of(), server.events(), "the receivers deferred their work to the next tick");

        assertDoesNotThrow(() -> server.call(WIRE, "runServerTasks"),
                "the game's task loop catches only exceptions, so an error here would stop the server");
        assertEquals(List.of("deferred work got 2"), server.events());
        assertTrue(server.log().stream().noneMatch(line -> line.startsWith("task failed")), String.valueOf(server.log()));
    }

    @Test
    @DisplayName("Work a client receiver hands to the client thread keeps the guard too")
    void deferredClientWorkKeepsTheGuard() throws Throwable {
        client.call(MOD, "clientDefers", client.id("oldmod:client-deferred"));
        Object player = server.field(WIRE, "PLAYER");
        server.call(MOD, "send", player, server.id("oldmod:client-deferred"), -1);
        server.call(MOD, "send", player, server.id("oldmod:client-deferred"), 5);
        for (byte[] frame : server.takeFrames("TO_CLIENT")) client.call(WIRE, "deliverToClient", frame);
        assertDoesNotThrow(() -> client.call(WIRE, "runClientTasks"));
        assertEquals(List.of("client deferred work got 5"), client.events());
    }

    @Test
    @DisplayName("Old getServer(connection) reaches the server through the player, and on 1.21.11 through its level")
    void getServerOnBothShapes() throws Throwable {
        assertSame(server.field(WIRE, "MINECRAFT_SERVER"), server.call(MOD, "serverOf", server.field(WIRE, "CONNECTION")));
        try (IntermediaryHost later = IntermediaryHost.start("1.21.11")) {
            assertTrue(java.lang.reflect.Modifier.isPrivate(later.type("net.minecraft.class_3222")
                    .getDeclaredField("field_13995").getModifiers()), "1.21.11 made the player's server field private");
            assertSame(later.field(WIRE, "MINECRAFT_SERVER"), later.call(MOD, "serverOf", later.field(WIRE, "CONNECTION")));
        }
    }

    @Test
    @DisplayName("On the 1.21.11 shape a client packet still reaches the server receiver and its answer comes back")
    void exchangeOn12111Shape() throws Throwable {
        try (IntermediaryHost later = IntermediaryHost.start("1.21.11"); IntermediaryHost laterClient = IntermediaryHost.start("1.21.11")) {
            later.call(MOD, "serverEcho", later.id("oldmod:echo"), later.id("oldmod:reply"));
            laterClient.call(MOD, "clientListen", laterClient.id("oldmod:reply"));
            laterClient.call(MOD, "clientSend", laterClient.id("oldmod:echo"), 30);
            for (byte[] frame : laterClient.takeFrames("TO_SERVER")) later.call(WIRE, "deliverToServer", frame);
            for (byte[] frame : later.takeFrames("TO_CLIENT")) laterClient.call(WIRE, "deliverToClient", frame);
            assertEquals(List.of("server got 30 with server true, player true, connection true"), later.events());
            assertEquals(List.of("client got 31"), laterClient.events());
        }
    }

    @Test
    @DisplayName("In one game, as in single player, the server and client bridges share one raw payload type")
    void integratedServerSharesTheChannel() throws Throwable {
        Object request = server.id("oldmod:echo");
        Object reply = server.id("oldmod:reply");
        assertEquals(true, server.call(MOD, "clientListen", reply), "the client bridge registers first");
        assertEquals(true, server.call(MOD, "serverEcho", request, reply), "the server bridge shares its payload type");
        server.call(MOD, "clientSend", request, 20);
        for (byte[] frame : server.takeFrames("TO_SERVER")) server.call(WIRE, "deliverToServer", frame);
        for (byte[] frame : server.takeFrames("TO_CLIENT")) server.call(WIRE, "deliverToClient", frame);
        assertEquals(List.of("server got 20 with server true, player true, connection true", "client got 21"),
                server.events());
    }

    @Test
    @DisplayName("A channel another mod registered with its own payload type is sent as a payload the client ignores")
    void anotherModsChannelIsLeftAlone() throws Throwable {
        Object taken = server.id("othermod:taken");
        registerForeign(server, taken);
        assertDoesNotThrow(() -> server.call(MOD, "ccaSync", server.field(WIRE, "PLAYER"), taken, 1));
        List<byte[]> frames = server.takeFrames("TO_CLIENT");
        assertArrayEquals(idOnly("retromod:discarded"), frames.get(0),
                "the packet is an id no registry knows, alone, so the other mod's codec never sees it");
        client.call(WIRE, "deliverToClient", frames.get(0));
        assertEquals(List.of("client discarded retromod:discarded"), client.log());
    }

    @Test
    @DisplayName("A serverbound raw payload keeps the size limit it had before 1.20.5; a clientbound one does not take it")
    void serverboundPayloadKeepsItsOldSize() throws Throwable {
        server.call(MOD, "serverEcho", server.id("oldmod:size"), server.id("oldmod:reply"));
        server.call(WIRE, "deliverToServer", sized("oldmod:size", 32767, 3));
        assertEquals(List.of("server got 3 with server true, player true, connection true"), server.events());
        assertThrows(IllegalArgumentException.class, () -> server.call(WIRE, "deliverToServer", sized("oldmod:size", 32768, 4)));

        client.call(MOD, "clientListen", client.id("oldmod:big"));
        client.call(WIRE, "deliverToClient", sized("oldmod:big", 40000, 5));
        assertEquals(List.of("client got 5"), client.events());
    }

    @Test
    @DisplayName("A 1.20.1 login start listener runs with the LoginPacketSender and still sends its raw query")
    void loginStartListenerRuns() throws Throwable {
        Object listener = server.call(MOD, "loginStart", server.id("oldmod:login"));
        Class<?> queryStart = server.type("net.fabricmc.fabric.api.networking.v1.ServerLoginConnectionEvents$QueryStart");
        Method onLoginStart = queryStart.getMethods()[0];
        onLoginStart.invoke(listener, server.create("net.minecraft.class_3248"), server.field(WIRE, "MINECRAFT_SERVER"),
                server.field(WIRE, "LOGIN_SENDER"), null);
        assertEquals(List.of("login start with server true"), server.events());
        assertEquals(List.of("login oldmod:login 4"), server.log());
    }

    /** Each side learns what the other receives, as the register packets tell it. */
    @SuppressWarnings("unchecked")
    private void handshake() throws Throwable {
        Set<String> serverChannels = (Set<String>) server.call(WIRE, "receiverChannels", "server");
        Set<String> clientChannels = (Set<String>) client.call(WIRE, "receiverChannels", "client");
        client.call(WIRE, "announce", "client", serverChannels);
        server.call(WIRE, "announce", "server", clientChannels);
    }

    /** A frame as the fake wire writes it: the id's length and text, then the payload bytes. */
    private static byte[] frame(String id, int value) {
        byte[] head = idOnly(id);
        byte[] out = java.util.Arrays.copyOf(head, head.length + 4);
        for (int i = 0; i < 4; i++) out[head.length + i] = (byte) (value >>> (24 - 8 * i));
        return out;
    }

    /** A frame whose payload is {@code size} bytes, starting with {@code value}. */
    private static byte[] sized(String id, int size, int value) {
        byte[] head = frame(id, value);
        return java.util.Arrays.copyOf(head, head.length - 4 + size);
    }

    private static byte[] idOnly(String id) {
        byte[] name = id.getBytes(StandardCharsets.UTF_8);
        byte[] out = new byte[4 + name.length];
        for (int i = 0; i < 4; i++) out[i] = (byte) (name.length >>> (24 - 8 * i));
        System.arraycopy(name, 0, out, 4, name.length);
        return out;
    }

    /** Registers {@code id} the way another mod would, with a codec that fails on any payload but its own. */
    private static void registerForeign(IntermediaryHost host, Object id) throws Throwable {
        Class<?> codec = host.type("net.minecraft.class_9139");
        Object strictCodec = Proxy.newProxyInstance(codec.getClassLoader(), new Class<?>[]{codec}, (proxy, method, args) -> {
            if (method.isDefault()) return InvocationHandler.invokeDefault(proxy, method, args);
            return switch (method.getName()) {
                case "hashCode" -> System.identityHashCode(proxy);
                case "equals" -> proxy == args[0];
                case "toString" -> "another mod's codec";
                default -> throw new ClassCastException("another mod's codec cannot handle " + java.util.Arrays.toString(args));
            };
        });
        Object type = host.type("net.minecraft.class_8710$class_9154").getConstructors()[0].newInstance(id);
        Object registry = host.field("net.fabricmc.fabric.impl.networking.PayloadTypeRegistryImpl", "PLAY_S2C");
        for (Method register : registry.getClass().getMethods()) {
            if (register.getName().equals("register")) register.invoke(registry, type, strictCodec);
        }
    }
}
