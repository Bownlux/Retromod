/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26.net;

import com.retromod.loaderapi.fabric.v26.HostLink.Member;
import com.retromod.loaderapi.fabric.v26.HostSurface;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The networking v0 registries and PlayerStream against a fake 26.x server and client in one JVM. */
class LegacyV0NetworkingTest {

    private static final String SHARED = "com.retromod.loaderapi.fabric.v26.net.shared.";
    private static final String SERVER_REGISTRY = SHARED + "LegacyServerSidePacketRegistry";
    private static final String CLIENT_REGISTRY = SHARED + "LegacyClientSidePacketRegistry";
    private static final String WIRE = "net.fabricmc.fabric.impl.networking.FakeWire";

    private FakeHost host;

    @BeforeEach
    void start() throws Exception {
        host = FakeHost.start();
    }

    @AfterEach
    void stop() throws Exception {
        host.close();
    }

    @Test
    @DisplayName("A v0 consumer on each side receives the other side's packet with the player and task queue of its side")
    void consumersReceiveEachOthersPackets() throws Throwable {
        Object ping = host.id("retromod-test:v0-ping");
        Object pong = host.id("retromod-test:v0-pong");
        Object server = instance(SERVER_REGISTRY);
        Object client = instance(CLIENT_REGISTRY);
        invoke(server, "registerLegacyV0", ping, consumer((context, buf) -> {
            record("server got", buf);
            note("server player " + (call(context, "legacyV0Player") == host.field(WIRE, "PLAYER")));
            note("server queue " + call(context, "legacyV0TaskQueue").getClass().getSimpleName());
            invoke(server, "sendLegacyV0ToPlayer", call(context, "legacyV0Player"), pong, buf(12));
        }));
        invoke(client, "registerLegacyV0", pong, consumer((context, buf) -> {
            record("client got", buf);
            note("client queue " + call(context, "legacyV0TaskQueue").getClass().getSimpleName());
        }));

        assertEquals(true, invoke(client, "canServerReceiveLegacyV0", ping));
        invoke(client, "sendLegacyV0ToServer", ping, buf(5));

        assertEquals(List.of("server got 5", "server player true", "server queue MinecraftServer",
                "client got 12", "client queue Minecraft"), host.events());
    }

    @Test
    @DisplayName("Registering a channel twice replaces the consumer, as networking v0 did, and unregister stops it")
    void secondRegistrationReplacesTheFirst() throws Throwable {
        Object id = host.id("retromod-test:v0-twice");
        Object server = instance(SERVER_REGISTRY);
        invoke(server, "registerLegacyV0", id, consumer((context, buf) -> record("first", buf)));
        invoke(server, "registerLegacyV0", id, consumer((context, buf) -> record("second", buf)));
        Object client = instance(CLIENT_REGISTRY);
        invoke(client, "sendLegacyV0ToServer", id, buf(1));
        invoke(server, "unregisterLegacyV0", id);
        assertEquals(false, invoke(client, "canServerReceiveLegacyV0", id), "the channel has no receiver now");
        assertEquals(List.of("second 1"), host.events());
    }

    @Test
    @DisplayName("toPacket builds a packet for the other side, and a packet send goes through the host sender")
    void packetsAreBuiltAndSent() throws Throwable {
        Object id = host.id("retromod-test:v0-packet");
        Object server = instance(SERVER_REGISTRY);
        Object packet = invoke(server, "toLegacyV0Packet", id, buf(3));
        assertNotNull(packet, "a clientbound packet");
        invoke(server, "sendLegacyV0PacketToPlayer", host.field(WIRE, "PLAYER"), packet);
        Object client = instance(CLIENT_REGISTRY);
        assertNotNull(invoke(client, "toLegacyV0Packet", id, buf(4)), "a serverbound packet");
    }

    @Test
    @DisplayName("A send to something that is not a server player fails as networking v0 failed")
    void sendToANonPlayerFails() throws Throwable {
        Object server = instance(SERVER_REGISTRY);
        Object id = host.id("retromod-test:v0-nobody");
        assertThrows(IllegalArgumentException.class, () -> invoke(server, "sendLegacyV0ToPlayer", "nobody", id, buf(1)));
        assertEquals(false, invoke(server, "canPlayerReceiveLegacyV0", "nobody", id));
    }

    @ParameterizedTest(name = "on {0}")
    @ValueSource(strings = {"26.1", "26.2", "26.3", "26.4"})
    @DisplayName("The Fabric API members the v0 helpers call are on every indexed host")
    void fabricMembersExist(String line) {
        HostSurface surface = HostSurface.forLine(line);
        List<String> missing = new ArrayList<>();
        for (Member member : List.of(LegacyV0Networking.SERVER_SENDER, LegacyV0Networking.CLIENT_SENDER,
                LegacyPlayerStreams.ALL, LegacyPlayerStreams.IN_LEVEL, LegacyPlayerStreams.TRACKING_ENTITY,
                LegacyPlayerStreams.TRACKING_BLOCK_ENTITY, LegacyPlayerStreams.TRACKING_CHUNK,
                LegacyPlayerStreams.TRACKING_BLOCK, LegacyPlayerStreams.AROUND_POINT,
                LegacyPlayerStreams.AROUND_BLOCK)) {
            if (surface.member(member.owner(), member.name(), member.desc()) == HostSurface.Presence.MISSING) {
                missing.add(member.owner() + "." + member.name() + member.desc());
            }
        }
        assertEquals(List.of(), missing, "on " + line);
    }

    // ---- fixtures ----

    @FunctionalInterface
    private interface Body {
        void run(Object context, Object buf) throws Throwable;
    }

    /** A consumer of the shared type, built in the host's class loader as a translated lambda would be. */
    private Object consumer(Body body) throws ClassNotFoundException {
        Class<?> type = host.type(SHARED + "LegacyPacketConsumer");
        return Proxy.newProxyInstance(host.loader(), new Class<?>[]{type}, (proxy, method, args) -> {
            if (method.getDeclaringClass() == Object.class) {
                return switch (method.getName()) {
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    default -> "consumer";
                };
            }
            body.run(args[0], args[1]);
            return null;
        });
    }

    private Object instance(String registry) throws ReflectiveOperationException {
        return host.field(registry, "INSTANCE");
    }

    /** Calls a public method by name and argument count, unwrapping what it threw. */
    private static Object invoke(Object target, String name, Object... args) throws Throwable {
        for (Method method : target.getClass().getMethods()) {
            if (method.getName().equals(name) && method.getParameterCount() == args.length) {
                // The context is a private record, so its public methods need opening for reflection.
                method.setAccessible(true);
                try {
                    return method.invoke(target, args);
                } catch (InvocationTargetException e) {
                    throw e.getCause();
                }
            }
        }
        throw new NoSuchMethodException(name);
    }

    private static Object call(Object target, String name) throws Throwable {
        return invoke(target, name);
    }

    private Object buf(int value) throws Throwable {
        return host.call("fixture.Recorder", "buf", value);
    }

    private void record(String label, Object buf) throws Throwable {
        host.call("fixture.Recorder", "record", label, buf);
    }

    private void note(String text) throws Throwable {
        host.call("fixture.Recorder", "note", text);
    }
}
