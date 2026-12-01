/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.forge.embedded;

import com.retromod.shim.forge.embedded.ForgeChannelDeliveryTest.Builder;
import com.retromod.shim.forge.embedded.ForgeChannelDeliveryTest.Channel;
import com.retromod.shim.forge.embedded.ForgeChannelDeliveryTest.Distributor;
import com.retromod.shim.forge.embedded.ForgeChannelDeliveryTest.Point;
import com.retromod.shim.forge.embedded.ForgeChannelDeliveryTest.Target;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntSupplier;

import static org.junit.jupiter.api.Assertions.*;

/** Forge 1.20.1 login messages on Forge 26.x, sent by a task Forge runs while each client configures. */
class ForgeLoginTaskTest {

    // ---- stand-ins for Forge 26.x's configuration API, with the same member names --------------

    /** Forge's GatherLoginConfigurationTasksEvent, whose listeners sit on a static bus. */
    public static final class LoginEvent {
        public static final Bus BUS = new Bus();
        final List<Object> tasks = new ArrayList<>();

        public void addTask(SimpleTask task) {
            tasks.add(task);
        }
    }

    public static final class Bus {
        final List<Consumer<Object>> listeners = new ArrayList<>();

        public void addListener(Consumer<Object> listener) {
            listeners.add(listener);
        }
    }

    public record TaskType(String id) {}

    /** Forge's SimpleConfigurationTask: a type, and what runs with the task's context. */
    public static final class SimpleTask {
        final TaskType type;
        final Consumer<Object> run;

        public SimpleTask(TaskType type, Consumer<Object> run) {
            this.type = type;
            this.run = run;
        }
    }

    public static final class Connection {
        final boolean memory;

        Connection(boolean memory) {
            this.memory = memory;
        }

        public boolean isMemoryConnection() {
            return memory;
        }
    }

    /** Forge's ConfigurationTaskContext: the connection, and the packets the task sends over it. */
    public static final class TaskContext {
        final Connection connection;
        final List<Packet> sent = new ArrayList<>();

        TaskContext(Connection connection) {
            this.connection = connection;
        }

        public Connection getConnection() {
            return connection;
        }

        public void send(Packet packet) {
            sent.add(packet);
        }
    }

    public record Packet(String direction, Object channel, Object message) {}

    /** Forge's NetworkDirection, whose constants build a channel's packet. */
    public static final class Directions {
        public static final Directions CONFIGURATION_TO_CLIENT = new Directions("CONFIGURATION_TO_CLIENT");
        private final String name;

        Directions(String name) {
            this.name = name;
        }

        public Packet buildPacket(Object channel, Object message) {
            return new Packet(name, channel, message);
        }
    }

    // ---- the mod's side ----------------------------------------------------------------

    public static final class Hello implements IntSupplier {
        final int value;
        int loginIndex;

        public Hello() {
            this(7);
        }

        Hello(int value) {
            this.value = value;
        }

        @Override
        public int getAsInt() {
            return loginIndex;
        }
    }

    private NetworkShim.ForgeChannels forge;
    private NetworkShim.SimpleChannelWrapper channel;

    @BeforeEach
    void listen() throws ReflectiveOperationException {
        NetworkShim.resetForTesting();
        LoginEvent.BUS.listeners.clear();
        forge = new NetworkShim.ForgeChannels(Builder.class, Distributor.class, Target.class, Point.class, Directions.class);
        NetworkShim.useForgeChannelsForTesting(forge);
        forge.listenForLogin(new NetworkShim.ForgeChannels.LoginTaskClasses(LoginEvent.class, TaskType.class, SimpleTask.class));
        channel = (NetworkShim.SimpleChannelWrapper) NetworkShim.newSimpleChannel("testmod:login", () -> "1", null, null);
    }

    @AfterEach
    void reset() {
        NetworkShim.resetForTesting();
        LoginEvent.BUS.listeners.clear();
    }

    @Test
    @DisplayName("each configuring client gets the task, which sends every login message as a configuration packet")
    void taskSendsConfigurationPackets() {
        loginMessage(channel, local -> List.of(entry(new Hello(3)), entry(new Hello(4))), (hello, buffer) -> {});
        SimpleTask task = gatherTask();
        TaskContext context = new TaskContext(new Connection(false));

        task.run.accept(context);

        assertEquals(new TaskType(NetworkShim.LOGIN_TASK), task.type);
        assertEquals(List.of("CONFIGURATION_TO_CLIENT", "CONFIGURATION_TO_CLIENT"),
                context.sent.stream().map(Packet::direction).toList());
        assertSame(channel.forgeChannel(), context.sent.get(0).channel());
        List<Hello> sent = context.sent.stream().map(packet -> (Hello) packet.message()).toList();
        assertEquals(List.of(3, 4), sent.stream().map(hello -> hello.value).toList());
        assertEquals(List.of(1, 2), sent.stream().map(hello -> hello.loginIndex).toList(), "Forge numbered login messages");
    }

    @Test
    @DisplayName("a client without the channel gets nothing, and a login list that hits a removed class costs only its channel")
    void absentChannelsAndLinkageErrors() {
        loginMessage(channel, local -> {
            throw new NoClassDefFoundError("net/minecraft/world/level/RemovedClass");
        }, (hello, buffer) -> {});
        NetworkShim.SimpleChannelWrapper other = (NetworkShim.SimpleChannelWrapper) NetworkShim.newSimpleChannel(
                "testmod:other", () -> "1", null, null);
        loginMessage(other, local -> List.of(entry(new Hello(9))), (hello, buffer) -> {});
        SimpleTask task = gatherTask();

        TaskContext context = new TaskContext(new Connection(true));
        assertDoesNotThrow(() -> task.run.accept(context));
        assertEquals(List.of(9), context.sent.stream().map(packet -> ((Hello) packet.message()).value).toList());

        ((Channel) other.forgeChannel()).remotePresent = false;
        TaskContext vanilla = new TaskContext(new Connection(true));
        task.run.accept(vanilla);
        assertTrue(vanilla.sent.isEmpty(), "Forge sent no login message to a client without the channel");

        assertDoesNotThrow(() -> task.run.accept(new TaskContext(null)), "a connection that cannot be read sends nothing");
    }

    @Test
    @DisplayName("an encoder that hits a removed member keeps its messages from a remote client, and a local one gets them")
    void failingEncoderIsCaughtBeforeSending() {
        loginMessage(channel, local -> List.of(entry(new Hello(3))), (hello, buffer) -> {
            throw new NoSuchMethodError("FriendlyByteBuf.writeRemoved");
        });
        NetworkShim.scratchBuffers = loader -> new Object();
        SimpleTask task = gatherTask();

        TaskContext remote = new TaskContext(new Connection(false));
        task.run.accept(remote);
        assertTrue(remote.sent.isEmpty(), "Forge encodes on the network thread, where this encoder would end the connection");

        TaskContext local = new TaskContext(new Connection(true));
        task.run.accept(local);
        assertEquals(1, local.sent.size(), "a local client gets the message itself, which is never encoded");
    }

    // ---- helpers ------------------------------------------------------------------------

    private static void loginMessage(NetworkShim.SimpleChannelWrapper target, Function<Boolean, ?> builder,
            java.util.function.BiConsumer<Hello, Object> encoder) {
        target.messageBuilder(Hello.class, 0)
                .encoder(encoder)
                .decoder(buffer -> new Hello())
                .loginIndex(hello -> hello.loginIndex, (hello, index) -> hello.loginIndex = index)
                .buildLoginPacketList(builder)
                .consumer((hello, context) -> {})
                .add();
    }

    private static AbstractMap.SimpleEntry<String, Hello> entry(Hello hello) {
        return new AbstractMap.SimpleEntry<>("hello", hello);
    }

    /** The task Retromod adds when Forge gathers a connection's configuration tasks. */
    private static SimpleTask gatherTask() {
        LoginEvent event = new LoginEvent();
        LoginEvent.BUS.listeners.forEach(listener -> listener.accept(event));
        assertEquals(1, event.tasks.size(), "Retromod adds one task for every channel's login messages");
        return (SimpleTask) event.tasks.get(0);
    }
}
