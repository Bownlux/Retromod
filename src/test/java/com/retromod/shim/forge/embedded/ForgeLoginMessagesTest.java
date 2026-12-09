/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.forge.embedded;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.AbstractMap;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;

/** Forge 1.20.1 login messages, sent by a configuration task while a NeoForge client configures. */
class ForgeLoginMessagesTest {

    // ---- stand-ins for the host types -------------------------------------------------

    public interface Payload { Object type(); }

    public record PayloadType(Object id) {}

    public interface Codec {
        Object decode(Object buffer);
        void encode(Object buffer, Object value);
    }

    public interface Handler { void handle(Object payload, Object context); }

    public enum Flow { SERVERBOUND, CLIENTBOUND }

    public enum Protocol { CONFIGURATION, PLAY }

    public enum Thread { MAIN, NETWORK }

    public static final class Buffer {
        final Deque<Object> values = new ArrayDeque<>();
        public int readVarInt() { return (Integer) values.pop(); }
        public Buffer writeVarInt(int value) { values.add(value); return this; }
    }

    public static final class Registrar {
        String phases;
        Object type;
        Codec codec;
        Handler handler;
        public Registrar optional() { return this; }
        public Registrar executesOn(Thread value) { return this; }
        public Registrar playBidirectional(Object type, Object codec, Object handler) {
            return take("play", type, codec, handler);
        }
        public Registrar commonBidirectional(Object type, Object codec, Object handler) {
            return take("common", type, codec, handler);
        }
        private Registrar take(String phases, Object type, Object codec, Object handler) {
            this.phases = phases;
            this.type = type;
            this.codec = (Codec) codec;
            this.handler = (Handler) handler;
            return this;
        }
    }

    public static final class PayloadEvent {
        final List<Registrar> registrars = new ArrayList<>();
        public Registrar registrar(String version) {
            Registrar registrar = new Registrar();
            registrars.add(registrar);
            return registrar;
        }
    }

    public static final class Distributor {}

    /** NeoForge's ICustomConfigurationTask: its start runs the task with a payload sender. */
    public interface Task {
        void run(Consumer<Object> sender);
        Object type();
        default void start(Consumer<Object> sender) { run(sender); }
    }

    public static final class PacketListener {
        final Protocol protocol;
        PacketListener(Protocol protocol) { this.protocol = protocol; }
        public Protocol protocol() { return protocol; }
    }

    public static final class Connection {
        final boolean memory;
        final Protocol protocol;
        Connection(boolean memory, Protocol protocol) { this.memory = memory; this.protocol = protocol; }
        public boolean isMemoryConnection() { return memory; }
        public PacketListener getPacketListener() { return new PacketListener(protocol); }
    }

    public static final class ConfigurationListener {
        final Connection connection;
        final boolean clientHasChannel;
        final List<Object> finished = new ArrayList<>();
        ConfigurationListener(Connection connection, boolean clientHasChannel) {
            this.connection = connection;
            this.clientHasChannel = clientHasChannel;
        }
        public Connection getConnection() { return connection; }
        public boolean hasChannel(PayloadType type) { return clientHasChannel; }
        public void finishCurrentTask(Object type) { finished.add(type); }
    }

    public static final class TaskEvent {
        final ConfigurationListener listener;
        final List<Object> tasks = new ArrayList<>();
        TaskEvent(ConfigurationListener listener) { this.listener = listener; }
        public ConfigurationListener getListener() { return listener; }
        public void register(Task task) { tasks.add(task); }
    }

    public interface PayloadContext {
        CompletableFuture<Void> enqueueWork(Runnable work);
        Object player();
        Flow flow();
        Connection connection();
    }

    // ---- the mod's side ----------------------------------------------------------------

    /** A login message; Forge 1.20.1 bound login messages to IntSupplier, their login index. */
    public static final class SyncFlags implements IntSupplier {
        int loginIndex;
        int flags;
        public SyncFlags() { this(7); }
        SyncFlags(int flags) { this.flags = flags; }
        @Override
        public int getAsInt() { return loginIndex; }
    }

    record Ping(int value) {}

    private final List<Object[]> handled = new ArrayList<>();
    private NetworkShim.SimpleChannelWrapper channel;

    @BeforeEach
    void reset() {
        NetworkShim.resetForTesting();
        channel = (NetworkShim.SimpleChannelWrapper) NetworkShim.newSimpleChannel("testmod:handshake", () -> "1", null, null);
    }

    @AfterEach
    void cleanUp() {
        NetworkShim.resetForTesting();
    }

    @Test
    @DisplayName("a channel with login messages registers for configuration too, and one without stays play only")
    void loginChannelsRegisterForConfiguration() {
        loginMessage(local -> List.of(new AbstractMap.SimpleEntry<>("flags", new SyncFlags(3))));
        NetworkShim.SimpleChannelWrapper plain = (NetworkShim.SimpleChannelWrapper) NetworkShim.newSimpleChannel(
                "testmod:main", () -> "1", null, null);
        plain.registerMessage(0, Ping.class, (ping, buffer) -> {}, buffer -> new Ping(0), (ping, context) -> {});

        PayloadEvent event = registerPayloads();

        List<String> phases = event.registrars.stream().map(registrar -> registrar.type + "=" + registrar.phases).sorted().toList();
        assertEquals(List.of("PayloadType[id=testmod:handshake]=common", "PayloadType[id=testmod:main]=play"), phases);
    }

    @Test
    @DisplayName("the task sends each login message with its login index to a client that has the channel, then ends")
    void taskSendsLoginMessagesAndEnds() {
        List<Boolean> localFlags = new ArrayList<>();
        loginMessage(local -> {
            localFlags.add(local);
            return List.of(new AbstractMap.SimpleEntry<>("first", new SyncFlags(3)),
                    new AbstractMap.SimpleEntry<>("second", new SyncFlags(4)));
        });
        registerPayloads();
        ConfigurationListener listener = new ConfigurationListener(new Connection(false, Protocol.CONFIGURATION), true);

        List<Object> sent = runTask(listener);

        assertEquals(List.of(false), localFlags, "a remote connection is not local");
        assertEquals(2, sent.size());
        SyncFlags first = (SyncFlags) message(sent.get(0));
        SyncFlags second = (SyncFlags) message(sent.get(1));
        assertEquals(List.of(3, 4), List.of(first.flags, second.flags));
        assertEquals(List.of(1, 2), List.of(first.loginIndex, second.loginIndex), "Forge numbered login messages");
        assertEquals(List.of("task-type"), listener.finished, "the task ends itself so configuration goes on");
    }

    @Test
    @DisplayName("markAsLoginPacket sends one message built with the public no-argument constructor")
    void markedLoginPacketUsesTheDefaultConstructor() {
        NetworkShim.MessageBuilder<SyncFlags> builder = channel.messageBuilder(SyncFlags.class, 1);
        builder.encoder((flags, buffer) -> ((Buffer) buffer).values.add(flags.flags))
                .decoder(buffer -> new SyncFlags((Integer) ((Buffer) buffer).values.pop()))
                .consumer((flags, context) -> {})
                .markAsLoginPacket()
                .noResponse()
                .add();
        registerPayloads();

        List<Object> sent = runTask(new ConfigurationListener(new Connection(true, Protocol.CONFIGURATION), true));

        assertEquals(1, sent.size());
        assertEquals(7, ((SyncFlags) message(sent.get(0))).flags);
    }

    @Test
    @DisplayName("a client without the channel gets no login message, and a failing builder still ends the task")
    void absentChannelAndFailuresStillEndTheTask() {
        loginMessage(local -> {
            throw new IllegalStateException("mod failed to build its login list");
        });
        registerPayloads();

        ConfigurationListener vanilla = new ConfigurationListener(new Connection(false, Protocol.CONFIGURATION), false);
        assertTrue(runTask(vanilla).isEmpty());
        assertEquals(1, vanilla.finished.size());

        ConfigurationListener modded = new ConfigurationListener(new Connection(false, Protocol.CONFIGURATION), true);
        assertTrue(runTask(modded).isEmpty());
        assertEquals(1, modded.finished.size(), "the builder's failure must not hold the client in configuration");
    }

    @Test
    @DisplayName("a login list or connection that hits a removed class costs only its channel, and the task still ends")
    void linkageErrorsCostOnlyTheirChannel() {
        loginMessage(local -> {
            throw new NoClassDefFoundError("net/minecraft/world/level/RemovedClass");
        });
        NetworkShim.SimpleChannelWrapper other = (NetworkShim.SimpleChannelWrapper) NetworkShim.newSimpleChannel(
                "testmod:other", () -> "1", null, null);
        loginMessage(other, local -> List.of(new AbstractMap.SimpleEntry<>("flags", new SyncFlags(9))), (flags, context) -> {});
        registerPayloads();
        ConfigurationListener listener = new ConfigurationListener(new Connection(true, Protocol.CONFIGURATION), true);

        List<Object> sent = assertDoesNotThrow(() -> runTask(listener));

        assertEquals(List.of(9), sent.stream().map(payload -> ((SyncFlags) message(payload)).flags).toList());
        assertEquals(List.of("task-type"), listener.finished);

        ConfigurationListener unreadable = new ConfigurationListener(null, true);
        assertTrue(assertDoesNotThrow(() -> runTask(unreadable)).isEmpty());
        assertEquals(List.of("task-type"), unreadable.finished, "a connection that cannot be read still ends the task");
    }

    @Test
    @DisplayName("an encoder that hits a removed member keeps its messages from a remote client, and a local one gets them")
    void failingEncoderIsCaughtBeforeSending() {
        NetworkShim.MessageBuilder<SyncFlags> message = channel.messageBuilder(SyncFlags.class, 1);
        message.encoder((flags, buffer) -> {
                    throw new NoSuchMethodError("FriendlyByteBuf.writeRemoved");
                })
                .decoder(buffer -> new SyncFlags(0))
                .buildLoginPacketList(local -> List.of(new AbstractMap.SimpleEntry<>("flags", new SyncFlags(3))))
                .consumer((flags, context) -> {})
                .add();
        registerPayloads();
        NetworkShim.scratchBuffers = loader -> new Buffer();

        ConfigurationListener remote = new ConfigurationListener(new Connection(false, Protocol.CONFIGURATION), true);
        assertTrue(runTask(remote).isEmpty(), "the network thread would have ended the connection in this encoder");
        assertEquals(1, remote.finished.size());

        ConfigurationListener local = new ConfigurationListener(new Connection(true, Protocol.CONFIGURATION), true);
        assertEquals(1, runTask(local).size(), "a local client gets the message itself, which is never encoded");
    }

    @Test
    @DisplayName("a login handler that hits a removed member is skipped while the client configures, and throws in play")
    void failingLoginHandlerIsSkippedWhileConfiguring() {
        loginMessage(channel, local -> List.of(), (flags, context) -> {
            throw new NoSuchMethodError("Minecraft.removedMethod");
        });
        Registrar registrar = registerPayloads().registrars.get(0);

        assertDoesNotThrow(() -> registrar.handler.handle(decoded(registrar, 5),
                context(Flow.CLIENTBOUND, Protocol.CONFIGURATION, null)));
        assertThrows(NoSuchMethodError.class, () -> registrar.handler.handle(decoded(registrar, 6),
                context(Flow.CLIENTBOUND, Protocol.PLAY, null)), "a play message fails as it did before");
    }

    @Test
    @DisplayName("no task registers when no channel has login messages")
    void noTaskWithoutLoginMessages() {
        channel.registerMessage(0, Ping.class, (ping, buffer) -> {}, buffer -> new Ping(0), (ping, context) -> {});
        registerPayloads();
        TaskEvent event = new TaskEvent(new ConfigurationListener(new Connection(false, Protocol.CONFIGURATION), true));

        NetworkShim.registerLoginTask(event);

        assertTrue(event.tasks.isEmpty());
    }

    @Test
    @DisplayName("while the client configures, a login message's context reports a login direction and no sender")
    void configurationMessagesReportLoginDirections() {
        loginMessage(local -> List.of(new AbstractMap.SimpleEntry<>("flags", new SyncFlags(5))));
        PayloadEvent event = registerPayloads();
        Registrar registrar = event.registrars.get(0);
        Buffer buffer = new Buffer();
        buffer.writeVarInt(1);
        buffer.values.add(5);

        registrar.handler.handle(registrar.codec.decode(buffer), context(Flow.CLIENTBOUND, Protocol.CONFIGURATION, null));
        buffer.writeVarInt(1);
        buffer.values.add(6);
        registrar.handler.handle(registrar.codec.decode(buffer), context(Flow.SERVERBOUND, Protocol.CONFIGURATION, "steve"));
        buffer.writeVarInt(1);
        buffer.values.add(8);
        registrar.handler.handle(registrar.codec.decode(buffer), context(Flow.SERVERBOUND, Protocol.PLAY, "steve"));

        assertEquals(NetworkShim.NetworkDirection.LOGIN_TO_CLIENT, handled.get(0)[1]);
        assertEquals(NetworkShim.NetworkDirection.LOGIN_TO_SERVER, handled.get(1)[1]);
        assertNull(handled.get(1)[2], "Forge had no player during login");
        assertEquals(NetworkShim.NetworkDirection.PLAY_TO_SERVER, handled.get(2)[1]);
        assertEquals("steve", handled.get(2)[2]);
    }

    @Test
    @DisplayName("HandshakeHandler.indexFirst hands the mod's login handler the message and its context")
    void handshakeHandlerPassesThrough() {
        List<Object> seen = new ArrayList<>();
        NetworkShim.HandshakeConsumer<SyncFlags> handler = (handshake, message, context) -> {
            seen.add(handshake);
            seen.add(message);
            seen.add(context.get());
        };
        SyncFlags message = new SyncFlags(1);
        NetworkShim.Context context = new NetworkShim.Context("payload context");

        NetworkShim.HandshakeHandler.indexFirst(handler).accept(message, () -> context);

        assertNotNull(seen.get(0), "the mod's handler gets a handshake to ignore, as Forge passed one");
        assertSame(message, seen.get(1));
        assertSame(context, seen.get(2));
    }

    // ---- helpers ------------------------------------------------------------------------

    private void loginMessage(Function<Boolean, ?> builder) {
        loginMessage(channel, builder, (flags, context) -> {
            NetworkShim.Context forge = (NetworkShim.Context) ((Supplier<?>) context).get();
            handled.add(new Object[]{flags, forge.getDirection(), forge.getSender()});
        });
    }

    private static void loginMessage(NetworkShim.SimpleChannelWrapper target, Function<Boolean, ?> builder,
            BiConsumer<SyncFlags, Object> handler) {
        NetworkShim.MessageBuilder<SyncFlags> message = target.messageBuilder(SyncFlags.class, 1);
        message.encoder((flags, buffer) -> ((Buffer) buffer).values.add(flags.flags))
                .decoder(buffer -> new SyncFlags((Integer) ((Buffer) buffer).values.pop()))
                .loginIndex(flags -> flags.loginIndex, (flags, index) -> flags.loginIndex = index)
                .buildLoginPacketList(builder)
                .consumer(handler)
                .add();
    }

    /** A message with this value as the client decodes it. */
    private static Object decoded(Registrar registrar, int value) {
        Buffer buffer = new Buffer();
        buffer.writeVarInt(1);
        buffer.values.add(value);
        return registrar.codec.decode(buffer);
    }

    private PayloadEvent registerPayloads() {
        PayloadEvent event = new PayloadEvent();
        NetworkShim.registerPayloads(event, new NetworkShim.PayloadBridge(
                getClass().getClassLoader(), Payload.class, PayloadType.class, Codec.class,
                Handler.class, PayloadContext.class, Thread.class, Distributor.class, null));
        return event;
    }

    private static List<Object> runTask(ConfigurationListener listener) {
        TaskEvent event = new TaskEvent(listener);
        NetworkShim.registerLoginTask(event, Task.class, "task-type");
        assertEquals(1, event.tasks.size());
        Task task = (Task) event.tasks.get(0);
        assertEquals("task-type", task.type());
        List<Object> sent = new ArrayList<>();
        task.start(sent::add);
        return sent;
    }

    /** The mod's message a sent payload carries, read from the payload's own handler. */
    private static Object message(Object payload) {
        try {
            Object carried = java.lang.reflect.Proxy.getInvocationHandler(payload);
            java.lang.reflect.Method message = carried.getClass().getDeclaredMethod("message");
            message.setAccessible(true);
            return message.invoke(carried);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("a sent login message must be one of NetworkShim's payloads", e);
        }
    }

    private static PayloadContext context(Flow flow, Protocol protocol, Object player) {
        Connection connection = new Connection(false, protocol);
        return new PayloadContext() {
            public CompletableFuture<Void> enqueueWork(Runnable work) {
                work.run();
                return CompletableFuture.completedFuture(null);
            }
            public Object player() { return player; }
            public Flow flow() { return flow; }
            public Connection connection() { return connection; }
        };
    }
}
