/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux
 *
 * Bridges Forge's SimpleChannel networking to NeoForge's codec-based PayloadRegistrar.
 */
package com.retromod.shim.forge.embedded;

import com.retromod.shim.common.embedded.LegacyPublicMethods;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.*;

/**
 * Stand-in for Forge's {@code NetworkRegistry} and {@code SimpleChannel} on NeoForge.
 *
 * <p>Each Forge channel becomes one NeoForge payload type with the channel's id. A packet carries
 * the Forge message id as a VarInt, then whatever the mod's own encoder writes, so the mod's
 * encoder, decoder, and handler run unchanged. Registration happens when NeoForge locks its network
 * registry, after every mod has loaded, so channels a mod creates during construction, setup, or
 * IMC are all included.
 *
 * <p>Retromod is compiled without Minecraft or NeoForge, so every host type is reached through
 * reflection, and the payload, codec, and handler are interface proxies.
 */
public final class NetworkShim {

    private static final Logger LOGGER = LoggerFactory.getLogger("Retromod");

    private static final Map<String, SimpleChannelWrapper> CHANNELS = new ConcurrentHashMap<>();
    private static volatile PayloadBridge bridge;
    // Forge 26.x still has its own SimpleChannel, so there a channel registers each message on it.
    private static volatile ForgeChannels forgeChannels;
    private static volatile boolean forgeChecked;
    // Login message failures already logged, so each joining client does not repeat them.
    private static final Set<String> LOGIN_FAILURES = ConcurrentHashMap.newKeySet();
    // Makes the scratch buffer a remote client's login messages are first encoded into; tests swap it.
    static volatile Function<ClassLoader, Object> scratchBuffers = NetworkShim::friendlyBuffer;

    private NetworkShim() {}

    /** Mirrors NetworkRegistry.newSimpleChannel. */
    public static Object newSimpleChannel(Object channelId,
            Supplier<String> networkProtocolVersion,
            Predicate<String> clientAcceptedVersions,
            Predicate<String> serverAcceptedVersions) {
        String version = networkProtocolVersion == null ? "1" : networkProtocolVersion.get();
        SimpleChannelWrapper channel = CHANNELS.computeIfAbsent(String.valueOf(channelId),
                key -> new SimpleChannelWrapper(channelId, version));
        ForgeChannels forge = forgeChannels();
        if (forge != null) {
            channel.openOnForge(forge);
        } else if (bridge != null) {
            LOGGER.warn("Forge network channel {} was created after NeoForge registered its "
                    + "network payloads, so its messages cannot be sent.", channelId);
        }
        return channel;
    }

    /** Forge's version string for a peer that does not have the channel. */
    private static final String ABSENT = "ABSENT \ud83e\udd14";

    /** Forge's version string for a peer that may run without Forge's networking. */
    public static final String ACCEPTVANILLA = "ALLOWVANILLA \ud83d\udc93\ud83d\udc93\ud83d\udc93";

    /** NeoForge's and Forge's {@code LogicalSide}; a host has one of them. */
    private static final String[] LOGICAL_SIDES = {"net.neoforged.fml.LogicalSide", "net.minecraftforge.fml.LogicalSide"};

    /** The host's {@code LogicalSide} constant named {@code side}. */
    static Object logicalSide(String side) {
        return logicalSide(side, NetworkShim.class.getClassLoader(), LOGICAL_SIDES);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    static Object logicalSide(String side, ClassLoader loader, String... candidates) {
        for (String name : candidates) {
            try {
                return Enum.valueOf((Class) Class.forName(name, false, loader), side);
            } catch (ClassNotFoundException otherLoader) {
                // The other loader's name; try the next.
            }
        }
        throw new IllegalStateException("Retromod found no LogicalSide on this loader to answer Forge's NetworkDirection");
    }

    /** Mirrors NetworkRegistry.acceptMissingOr(version): the exact version, or a peer without the channel. */
    public static Predicate<String> acceptMissingOr(String version) {
        return acceptMissingOr(version::equals);
    }

    /** Mirrors NetworkRegistry.acceptMissingOr(test). */
    public static Predicate<String> acceptMissingOr(Predicate<String> test) {
        return remote -> ABSENT.equals(remote) || test.test(remote);
    }

    /** Mirrors Forge 1.20.1's {@code NetworkRegistry.ChannelBuilder}, which opens the same channel as newSimpleChannel. */
    public static final class ChannelBuilder {
        private final Object channelId;
        private Supplier<String> version = () -> "1";
        private Predicate<String> clientAccepted = remote -> true;
        private Predicate<String> serverAccepted = remote -> true;

        private ChannelBuilder(Object channelId) {
            this.channelId = channelId;
        }

        public static ChannelBuilder named(Object channelId) {
            return new ChannelBuilder(channelId);
        }

        public ChannelBuilder networkProtocolVersion(Supplier<String> version) {
            this.version = version;
            return this;
        }

        public ChannelBuilder clientAcceptedVersions(Predicate<String> accepted) {
            this.clientAccepted = accepted;
            return this;
        }

        public ChannelBuilder serverAcceptedVersions(Predicate<String> accepted) {
            this.serverAccepted = accepted;
            return this;
        }

        public SimpleChannelWrapper simpleChannel() {
            return (SimpleChannelWrapper) newSimpleChannel(channelId, version, clientAccepted, serverAccepted);
        }

        // Forge 1.20.2 and newer: an int version and version tests. NeoForge negotiates channels
        // itself and registers every bridged channel as optional, so the tests are kept, not run.

        public ChannelBuilder networkProtocolVersion(int version) {
            this.version = () -> Integer.toString(version);
            return this;
        }

        public ChannelBuilder acceptedVersions(VersionTest test) {
            return this;
        }

        public ChannelBuilder clientAcceptedVersions(VersionTest test) {
            return this;
        }

        public ChannelBuilder serverAcceptedVersions(VersionTest test) {
            return this;
        }

        public ChannelBuilder optional() {
            return this;
        }

        public ChannelBuilder optionalClient() {
            return this;
        }

        public ChannelBuilder optionalServer() {
            return this;
        }

        /** Forge 1.21's payload channel, whose payloads register with NeoForge as they are. */
        public PayloadChannel payloadChannel() {
            return new PayloadChannel(channelId, version.get());
        }
    }

    /**
     * Forge 1.21's {@code PayloadConnection}, {@code PayloadProtocol} and {@code PayloadFlow} in one
     * builder: {@code payloadChannel().play().bidirectional().add(type, codec, handler).build()}.
     * Forge's payloads are Minecraft's own custom payloads, so NeoForge takes each type and codec as
     * it is, and the mod's handler gets the context.
     */
    public static final class PayloadChannel {
        private final Object channelId;
        private final String version;
        private final List<DirectPayload> payloads = new ArrayList<>();
        private boolean configuration;
        private String flow = "Bidirectional";

        PayloadChannel(Object channelId, String version) {
            this.channelId = channelId;
            this.version = version;
        }

        public PayloadChannel play() {
            configuration = false;
            return this;
        }

        /** Payloads for every phase; NeoForge registers them for play, where mods send them. */
        public PayloadChannel any() {
            return play();
        }

        public PayloadChannel configuration() {
            configuration = true;
            return this;
        }

        public Object bidirectional() {
            flow = "Bidirectional";
            return this;
        }

        public Object clientbound() {
            flow = "ToClient";
            return this;
        }

        public Object serverbound() {
            flow = "ToServer";
            return this;
        }

        /** A payload handled on the network thread, as Forge's {@code add} is. */
        public PayloadChannel add(Object type, Object codec, BiConsumer<Object, Object> handler) {
            payloads.add(new DirectPayload(type, codec, handler, configuration, flow, false));
            return this;
        }

        /** A payload handled on the main thread. */
        public PayloadChannel addMain(Object type, Object codec, BiConsumer<Object, Object> handler) {
            payloads.add(new DirectPayload(type, codec, handler, configuration, flow, true));
            return this;
        }

        public SimpleChannelWrapper build() {
            PayloadChannelWrapper channel = new PayloadChannelWrapper(channelId, version, List.copyOf(payloads));
            CHANNELS.put(String.valueOf(channelId), channel);
            if (bridge != null) {
                LOGGER.warn("Forge payload channel {} was built after NeoForge registered its network payloads, "
                        + "so its payloads cannot be sent.", channelId);
            }
            return channel;
        }
    }

    /** One payload type of a Forge 1.21 payload channel. */
    record DirectPayload(Object type, Object codec, BiConsumer<Object, Object> handler, boolean configuration,
            String flow, boolean mainThread) {}

    /** A built payload channel: it sends a mod's payloads as they are, with no message id around them. */
    static final class PayloadChannelWrapper extends SimpleChannelWrapper {
        private final List<DirectPayload> payloads;
        private final Map<Object, Object> clientHandlers = new ConcurrentHashMap<>();

        PayloadChannelWrapper(Object channelId, String version, List<DirectPayload> payloads) {
            super(channelId, version);
            this.payloads = payloads;
        }

        List<DirectPayload> payloads() {
            return payloads;
        }

        void rememberClientHandler(Object type, Object handler) {
            clientHandlers.put(type, handler);
        }

        void registerClientHandlers(Object event) {
            clientHandlers.forEach((type, handler) -> {
                try {
                    PayloadBridge.method(event.getClass(), "register", 2, false).invoke(event, type, handler);
                } catch (ReflectiveOperationException | RuntimeException e) {
                    LOGGER.warn("Retromod could not register the client side of Forge payload {}: {}", type, e.toString());
                }
            });
        }

        @Override
        Object payload(Object message) {
            return message;
        }
    }

    /** Forge 1.20.2's {@code Channel.VersionTest}. */
    public interface VersionTest {
        VersionTest ACCEPT_MISSING = (status, version) -> status == Status.MISSING;
        VersionTest ACCEPT_VANILLA = (status, version) -> status == Status.VANILLA;

        static VersionTest exact(int version) {
            return (status, remote) -> status == Status.PRESENT && remote == version;
        }

        boolean accepts(Status status, int version);

        default VersionTest negate() {
            return (status, version) -> !accepts(status, version);
        }

        default VersionTest and(VersionTest other) {
            return (status, version) -> accepts(status, version) && other.accepts(status, version);
        }

        default VersionTest or(VersionTest other) {
            return (status, version) -> accepts(status, version) || other.accepts(status, version);
        }

        /** Whether the remote side has the channel, lacks it, or is vanilla. */
        enum Status {
            PRESENT,
            MISSING,
            VANILLA
        }
    }

    /**
     * Subscribes to NeoForge's payload registration on the active mod's event bus. Called from
     * Retromod's own NeoForge constructor; does nothing on a host without the payload API.
     */
    public static void listenForPayloadRegistration() {
        try {
            ClassLoader loader = Thread.currentThread().getContextClassLoader();
            Class<?> event = Class.forName(
                    "net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent", false, loader);
            Class<?> loadingContext = Class.forName("net.neoforged.fml.ModLoadingContext", false, loader);
            Object context = loadingContext.getMethod("get").invoke(null);
            Object container = loadingContext.getMethod("getActiveContainer").invoke(context);
            Object bus = LegacyPublicMethods.method(container.getClass(), "getEventBus").invoke(container);
            Method addListener = Class.forName("net.neoforged.bus.api.IEventBus", false, loader)
                    .getMethod("addListener", Class.class, Consumer.class);
            Consumer<Object> listener = NetworkShim::registerPayloads;
            addListener.invoke(bus, event, listener);
            // Each connecting client's configuration gets a task that sends the old login messages.
            try {
                Class<?> tasks = Class.forName(
                        "net.neoforged.neoforge.network.event.RegisterConfigurationTasksEvent", false, loader);
                Consumer<Object> taskListener = NetworkShim::registerLoginTask;
                addListener.invoke(bus, tasks, taskListener);
            } catch (ReflectiveOperationException | RuntimeException e) {
                LOGGER.warn("Retromod could not listen for NeoForge's connection configuration, so a connecting "
                        + "client does not get old Forge login messages: {}", e.toString());
            }

            // From 1.21.11 NeoForge also wants a client-side handler for every payload the server
            // can send, registered through its own client event, and refuses to start without it.
            try {
                Class<?> clientEvent = Class.forName(
                        "net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent",
                        false, loader);
                Consumer<Object> clientListener = NetworkShim::registerClientHandlers;
                addListener.invoke(bus, clientEvent, clientListener);
            } catch (ClassNotFoundException olderHost) {
                // 1.21.1 registers both sides through playBidirectional.
            }
        } catch (ClassNotFoundException e) {
            LOGGER.debug("No NeoForge payload registration on this host; Forge channels stay inert");
        } catch (ReflectiveOperationException | RuntimeException e) {
            LOGGER.warn("Retromod could not listen for NeoForge payload registration, so "
                    + "transformed Forge mods cannot send network messages: {}", e.toString());
        }
    }

    /** {@code RegisterPayloadHandlersEvent} listener: registers every collected Forge channel. */
    public static void registerPayloads(Object event) {
        try {
            registerPayloads(event, PayloadBridge.resolve(event.getClass().getClassLoader()));
        } catch (ReflectiveOperationException e) {
            LOGGER.warn("Retromod could not reach NeoForge's payload API, so transformed Forge "
                    + "mods cannot send network messages: {}", e.toString());
        }
    }

    static void registerPayloads(Object event, PayloadBridge payloads) {
        bridge = payloads;
        for (SimpleChannelWrapper channel : CHANNELS.values()) {
            try {
                if (channel instanceof PayloadChannelWrapper direct) {
                    payloads.registerDirect(event, direct);
                    continue;
                }
                payloads.register(event, channel);
                LOGGER.debug("Registered Forge network channel {} with {} message type(s)",
                        channel.channelId, channel.registrations.size());
            } catch (ReflectiveOperationException | RuntimeException e) {
                LOGGER.warn("Retromod could not register Forge network channel {}: {}",
                        channel.channelId, e.toString());
            }
        }
    }

    static final String LOGIN_TASK = "retromod:forge_login_messages";

    /** {@code RegisterConfigurationTasksEvent} listener: adds the login message task when a channel has any. */
    public static void registerLoginTask(Object event) {
        if (bridge == null || CHANNELS.values().stream().noneMatch(SimpleChannelWrapper::hasLoginMessages)) return;
        try {
            ClassLoader loader = event.getClass().getClassLoader();
            Class<?> task = Class.forName("net.neoforged.neoforge.network.configuration.ICustomConfigurationTask", false, loader);
            Object type = Class.forName("net.minecraft.server.network.ConfigurationTask$Type", false, loader)
                    .getConstructor(String.class).newInstance(LOGIN_TASK);
            registerLoginTask(event, task, type);
        } catch (ReflectiveOperationException | RuntimeException e) {
            LOGGER.warn("Retromod could not add the configuration task that sends old Forge login messages, so a "
                    + "connecting client does not get them: {}", e.toString());
        }
    }

    /** Registers the task, an implementation of {@code taskInterface} answering {@code type}, with the event. */
    static void registerLoginTask(Object event, Class<?> taskInterface, Object type) {
        Object listener = PayloadBridge.callTyped(event, "getListener", null);
        PayloadBridge.callTyped(event, "register", requireBridge().loginTask(taskInterface, type, listener));
    }

    /** {@code RegisterClientPayloadHandlersEvent} listener: the client side of every channel. */
    public static void registerClientHandlers(Object event) {
        for (SimpleChannelWrapper channel : CHANNELS.values()) {
            if (channel instanceof PayloadChannelWrapper direct) {
                direct.registerClientHandlers(event);
                continue;
            }
            if (channel.payloadType() == null || channel.payloadHandler == null) continue;
            try {
                PayloadBridge.method(event.getClass(), "register", 2, false)
                        .invoke(event, channel.payloadType(), channel.payloadHandler);
            } catch (ReflectiveOperationException | RuntimeException e) {
                LOGGER.warn("Retromod could not register the client side of Forge network channel {}: {}",
                        channel.channelId, e.toString());
            }
        }
    }

    static void resetForTesting() {
        CHANNELS.clear();
        bridge = null;
        forgeChannels = null;
        forgeChecked = false;
        VanillaTargets.serverForTesting = null;
        LOGIN_FAILURES.clear();
        scratchBuffers = NetworkShim::friendlyBuffer;
    }

    /** Logs a login message failure once, so each joining client does not repeat it. */
    static void warnLoginFailure(String failure, Throwable failed) {
        if (LOGIN_FAILURES.add(failure)) LOGGER.warn("Retromod {}: {}", failure, failed.toString());
    }

    /** An empty heap {@code FriendlyByteBuf}, or null where the host has none. */
    private static Object friendlyBuffer(ClassLoader loader) {
        try {
            Class<?> bytes = Class.forName("io.netty.buffer.ByteBuf", false, loader);
            Object buffer = Class.forName("io.netty.buffer.Unpooled", false, loader).getMethod("buffer").invoke(null);
            return Class.forName("net.minecraft.network.FriendlyByteBuf", false, loader).getConstructor(bytes).newInstance(buffer);
        } catch (ReflectiveOperationException | LinkageError absent) {
            return null;
        }
    }

    /** A channel's login messages for one connection, each first encoded once when the client is remote. */
    static List<Object> checkedLoginMessages(SimpleChannelWrapper channel, boolean local, ClassLoader loader) {
        List<Object> messages = channel.loginMessages(local);
        // A remote client's message is encoded later on the network thread, where a failure ends the connection.
        Object scratch = local ? null : scratchBuffers.apply(loader);
        if (scratch != null) {
            for (Object message : messages) channel.registrationFor(message.getClass()).encode(message, scratch);
        }
        return messages;
    }

    /** Runs a received message's handler; one that hits a removed class or member while the client configures is dropped. */
    static void handleReceived(PacketRegistration<?> registration, Object message, Context context) {
        try {
            registration.handle(message, context);
        } catch (LinkageError failed) {
            // A login handler never ran before Retromod sent login messages, and its failure would end the connection.
            if (!context.configuring()) throw failed;
            warnLoginFailure("could not handle the Forge login message " + registration.messageType().getName()
                    + ", so it is skipped", failed);
        }
    }

    private static PayloadBridge requireBridge() {
        PayloadBridge current = bridge;
        if (current == null) {
            throw new IllegalStateException("Forge network messages cannot be sent before "
                    + "NeoForge registers its network payloads.");
        }
        return current;
    }

    /** Forge 26.x's channel API, or null on NeoForge and on hosts without it. */
    static ForgeChannels forgeChannels() {
        if (!forgeChecked) {
            forgeChannels = ForgeChannels.resolve(NetworkShim.class.getClassLoader());
            forgeChecked = true;
        }
        return forgeChannels;
    }

    static void useForgeChannelsForTesting(ForgeChannels channels) {
        forgeChannels = channels;
        forgeChecked = true;
    }

    /** Mirrors Forge's SimpleChannel. */
    public static class SimpleChannelWrapper {
        private final Object channelId;
        private final String protocolVersion;
        private final Map<Integer, PacketRegistration<?>> registrations = new ConcurrentHashMap<>();
        private final Map<Class<?>, PacketRegistration<?>> byType = new ConcurrentHashMap<>();
        private volatile Object payloadType;
        private volatile Object payloadHandler;
        private volatile ForgeChannels forge;
        private volatile Object forgeChannel;
        private final List<LoginMessages<?>> loginMessages = new java.util.concurrent.CopyOnWriteArrayList<>();
        // Whether NeoForge took this channel's payload for the configuration phase too.
        private volatile boolean configurable;

        public SimpleChannelWrapper(Object channelId, String protocolVersion) {
            this.channelId = channelId;
            this.protocolVersion = protocolVersion;
        }

        /** Keeps a message type's login messages for the configuration task, which Forge 26.x is told to run. */
        void addLoginMessages(LoginMessages<?> messages) {
            loginMessages.add(messages);
            if (forge != null) forge.listenForLogin();
        }

        boolean hasLoginMessages() {
            return !loginMessages.isEmpty();
        }

        /** Every login message this channel sends a connecting client, numbered from 1 as Forge's login did. */
        List<Object> loginMessages(boolean local) {
            List<Object> messages = new ArrayList<>();
            for (LoginMessages<?> type : loginMessages) messages.addAll(type.build(local, messages.size() + 1));
            return messages;
        }

        Object forgeChannel() {
            return forgeChannel;
        }

        /** Mirrors SimpleChannel.registerMessage. */
        public <T> Object registerMessage(int id, Class<T> messageType,
                BiConsumer<T, Object> encoder,
                Function<Object, T> decoder,
                BiConsumer<T, Object> messageConsumer) {
            PacketRegistration<T> registration =
                    new PacketRegistration<>(id, messageType, encoder, decoder, messageConsumer);
            registrations.put(id, registration);
            byType.put(messageType, registration);
            if (forge != null) forge.add(forgeChannel, registration);
            return null;
        }

        /** Opens this channel on Forge 26.x's own channel API. */
        void openOnForge(ForgeChannels channels) {
            if (forge != null) return;
            forgeChannel = channels.open(channelId, protocolVersion);
            forge = channels;
        }

        /** The Optional&lt;NetworkDirection&gt; overload; NeoForge registers both ways. */
        public <T> Object registerMessage(int id, Class<T> messageType,
                BiConsumer<T, Object> encoder,
                Function<Object, T> decoder,
                BiConsumer<T, Object> messageConsumer,
                Optional<?> direction) {
            return registerMessage(id, messageType, encoder, decoder, messageConsumer);
        }

        public <T> MessageBuilder<T> messageBuilder(Class<T> type, int id) {
            return new MessageBuilder<>(this, type, id);
        }

        /** Forge 1.20.2's form, which numbers messages in the order they are added. */
        public <T> MessageBuilder<T> messageBuilder(Class<T> type) {
            return new MessageBuilder<>(this, type, nextId());
        }

        public <T> MessageBuilder<T> messageBuilder(Class<T> type, NetworkDirection direction) {
            return messageBuilder(type);
        }

        /** Forge 1.20.2's {@code build()}, which ends registration; NeoForge registers the channel later. */
        public SimpleChannelWrapper build() {
            return this;
        }

        /** The lowest id no message has, as Forge numbers a message added without one. */
        private synchronized int nextId() {
            int id = 0;
            while (registrations.containsKey(id)) id++;
            return id;
        }

        /** The direction-qualified overload (MCreator's addNetworkMessage). */
        public <T> MessageBuilder<T> messageBuilder(Class<T> type, int id, Object direction) {
            return new MessageBuilder<>(this, type, id);
        }

        /** The same overload once {@code NetworkDirection} has moved to the stand-in below. */
        public <T> MessageBuilder<T> messageBuilder(Class<T> type, int id, NetworkDirection direction) {
            return new MessageBuilder<>(this, type, id);
        }

        public void sendToServer(Object message) {
            if (forge != null) {
                forge.sendToServer(forgeChannel, message);
                return;
            }
            requireBridge().sendToServer(payload(message));
        }

        /** {@code send(PacketDistributor.PLAYER.with(() -> player), message)} and the other targets. */
        public void send(Object target, Object message) {
            if (!(target instanceof PacketDistributor.PacketTarget packetTarget)) {
                throw new IllegalArgumentException("Unsupported Forge packet target: " + target);
            }
            // A mod's own distributor takes the built packet, as Forge handed it one.
            if (packetTarget.argument() instanceof PacketDistributor.Custom) {
                packetTarget.send(toVanillaPacket(message, packetTarget.getDirection()));
                return;
            }
            if (forge != null) {
                forge.send(forgeChannel, packetTarget, message);
                return;
            }
            requireBridge().send(packetTarget, payload(message));
        }

        /** Forge 1.20.2's {@code send(message, PacketDistributor.PLAYER.with(player))}: the message comes first. */
        public void send(Object message, PacketDistributor.PacketTarget target) {
            send((Object) target, message);
        }

        /**
         * Forge 1.20.2's {@code send(message, connection)}. A client connection sends to the server;
         * the shim passes Minecraft's connection as Object and the mod's call is retyped to it.
         */
        public void sendToConnection(Object message, Object connection) {
            boolean serverbound = isClientConnection(connection);
            sendTo(message, connection, serverbound ? NetworkDirection.PLAY_TO_SERVER : NetworkDirection.PLAY_TO_CLIENT);
        }

        /** Whether a connection is the client's own, whose packets go to the server. */
        private static boolean isClientConnection(Object connection) {
            try {
                Object side = PayloadBridge.method(connection.getClass(), "getReceiving", 0, false).invoke(connection);
                return side instanceof Enum<?> flow && flow.name().equals("CLIENTBOUND");
            } catch (ReflectiveOperationException | RuntimeException e) {
                return false;
            }
        }

        /** {@code sendTo(message, connection, direction)}: writes the packet to one connection. */
        public void sendTo(Object message, Object connection, NetworkDirection direction) {
            if (forge != null) {
                forge.sendToConnection(forgeChannel, message, connection);
                return;
            }
            requireBridge().sendToConnection(connection, payload(message),
                    direction == NetworkDirection.PLAY_TO_SERVER
                            || direction == NetworkDirection.LOGIN_TO_SERVER);
        }

        /** {@code reply(message, context)}: answers on the connection the request came from. */
        public void reply(Object message, Context context) {
            if (forge != null) {
                forge.reply(forgeChannel, message, context.payloadContext);
                return;
            }
            requireBridge().reply(context.payloadContext, payload(message));
        }

        /** Forge's {@code toVanillaPacket(message, direction)}: the packet that carries it; the mod's call casts it back. */
        public Object toVanillaPacket(Object message, NetworkDirection direction) {
            if (forge != null) return forge.toVanillaPacket(forgeChannel, message, direction);
            return requireBridge().packet(payload(message), direction.toServer());
        }

        /** NeoForge negotiates channels itself, so a remote that connected has this one. */
        public boolean isRemotePresent(Object connection) {
            return true;
        }

        public Object getResourceLocation() {
            return channelId;
        }

        public List<PacketRegistration<?>> getRegistrations() {
            return new ArrayList<>(registrations.values());
        }

        PacketRegistration<?> registration(int id) {
            PacketRegistration<?> registration = registrations.get(id);
            if (registration == null) {
                throw new IllegalStateException("Forge network channel " + channelId
                        + " received unknown message id " + id);
            }
            return registration;
        }

        Object payload(Object message) {
            PacketRegistration<?> registration = registrationFor(message.getClass());
            return requireBridge().payload(this, registration, message);
        }

        private PacketRegistration<?> registrationFor(Class<?> messageType) {
            for (Class<?> type = messageType; type != null; type = type.getSuperclass()) {
                PacketRegistration<?> registration = byType.get(type);
                if (registration != null) return registration;
            }
            throw new IllegalArgumentException("Forge network channel " + channelId
                    + " has no message registered for " + messageType.getName());
        }

        Object payloadType() {
            return payloadType;
        }

        void bindPayloadType(Object type) {
            payloadType = type;
        }

        String protocolVersion() {
            return protocolVersion;
        }

        Object channelId() {
            return channelId;
        }
    }

    /**
     * Stand-in for Forge's {@code NetworkDirection}, which NeoForge deleted. Mods read its constants
     * to pass to {@code registerMessage} and {@code messageBuilder}, so the class has to exist even
     * though NeoForge registers both ways.
     */
    public enum NetworkDirection {
        PLAY_TO_SERVER(true),
        PLAY_TO_CLIENT(false),
        LOGIN_TO_SERVER(true),
        LOGIN_TO_CLIENT(false);

        private final boolean toServer;

        NetworkDirection(boolean toServer) {
            this.toServer = toServer;
        }

        /** Forge's {@code getReceptionSide()}: the host's side that reads the message; the mod's call casts it back. */
        public Object getReceptionSide() {
            return logicalSide(receptionSideName());
        }

        /** Forge's {@code getOriginationSide()}: the side that sends it. */
        public Object getOriginationSide() {
            return logicalSide(originationSideName());
        }

        String receptionSideName() {
            return toServer ? "SERVER" : "CLIENT";
        }

        String originationSideName() {
            return toServer ? "CLIENT" : "SERVER";
        }

        boolean toServer() {
            return toServer;
        }
    }

    /**
     * Stand-in for Forge's {@code NetworkEvent.Context}, backed by NeoForge's payload context.
     * {@code getSender} and {@code getNetworkManager} return Object here because Retromod cannot
     * name Minecraft types; the shim casts the result back at the mod's call site.
     */
    public static final class Context {
        private final Object payloadContext;
        private final ForgeChannels forge;

        Context(Object payloadContext) {
            this(payloadContext, null);
        }

        Context(Object payloadContext, ForgeChannels forge) {
            this.payloadContext = payloadContext;
            this.forge = forge;
        }

        public CompletableFuture<Void> enqueueWork(Runnable work) {
            if (forge != null) return forge.enqueueWork(payloadContext, work);
            return requireBridge().enqueueWork(payloadContext, work);
        }

        /** The sending player on the server, and null on the client, as in Forge. */
        public Object getSender() {
            if (getDirection() != NetworkDirection.PLAY_TO_SERVER) return null;
            return forge != null ? forge.contextCall(payloadContext, "getSender")
                    : requireBridge().player(payloadContext);
        }

        public Object getNetworkManager() {
            return forge != null ? forge.contextCall(payloadContext, "getConnection")
                    : requireBridge().connection(payloadContext);
        }

        /** Forge 1.20.2's {@code getConnection()}; the mod's call is retyped to Minecraft's connection. */
        public Object getConnection() {
            return getNetworkManager();
        }

        public boolean isServerSide() {
            return getDirection().toServer();
        }

        public boolean isClientSide() {
            return !isServerSide();
        }

        /** The way the message went, and a login direction while the client configures, where login messages travel. */
        public NetworkDirection getDirection() {
            boolean serverbound = forge != null
                    ? Boolean.TRUE.equals(forge.contextCall(payloadContext, "isServerSide"))
                    : requireBridge().isServerbound(payloadContext);
            if (configuring()) return serverbound ? NetworkDirection.LOGIN_TO_SERVER : NetworkDirection.LOGIN_TO_CLIENT;
            return serverbound ? NetworkDirection.PLAY_TO_SERVER : NetworkDirection.PLAY_TO_CLIENT;
        }

        private boolean configuring() {
            try {
                Object listener = PayloadBridge.callTyped(getNetworkManager(), "getPacketListener", null);
                Object protocol = PayloadBridge.callTyped(listener, "protocol", null);
                return protocol instanceof Enum<?> phase && phase.name().equals("CONFIGURATION");
            } catch (IllegalStateException unreadable) {
                // A connection whose phase cannot be read is in play, as every bridged message was before.
                return false;
            }
        }

        /** Forge keeps the handled flag; NeoForge treats a handler that returns as handled. */
        public void setPacketHandled(boolean handled) {
            if (forge != null) forge.contextCall(payloadContext, "setPacketHandled", handled);
        }

        public boolean getPacketHandled() {
            return forge == null || Boolean.TRUE.equals(forge.contextCall(payloadContext, "getPacketHandled"));
        }
    }

    /** Fluent packet registration builder. */
    /** Forge's {@code SimpleChannel.MessageBuilder.ToBooleanBiFunction}. */
    public interface ToBooleanBiFunction<T, U> {
        boolean applyAsBool(T first, U second);
    }

    public static class MessageBuilder<T> {
        private final SimpleChannelWrapper channel;
        private final Class<T> type;
        private final int id;
        private BiConsumer<T, Object> encoder;
        private Function<Object, T> decoder;
        private BiConsumer<T, Object> consumer;
        private Function<Boolean, ?> loginPackets;
        private BiConsumer<T, Integer> loginIndexSetter;

        public MessageBuilder(SimpleChannelWrapper channel, Class<T> type, int id) {
            this.channel = channel;
            this.type = type;
            this.id = id;
        }

        public MessageBuilder<T> encoder(BiConsumer<T, Object> encoder) {
            this.encoder = encoder;
            return this;
        }

        public MessageBuilder<T> decoder(Function<Object, T> decoder) {
            this.decoder = decoder;
            return this;
        }

        public MessageBuilder<T> consumer(BiConsumer<T, Object> consumer) {
            this.consumer = consumer;
            return this;
        }

        /** Forge's main-thread variant (the one MCreator's scaffold uses). */
        public MessageBuilder<T> consumerMainThread(BiConsumer<T, Object> consumer) {
            return consumer(consumer);
        }

        /** Forge's network-thread variant. NeoForge runs every bridged handler on the main thread. */
        public MessageBuilder<T> consumerNetworkThread(BiConsumer<T, Object> consumer) {
            return consumer(consumer);
        }

        /**
         * Forge's handler that reports whether it handled the packet. NeoForge marks every bridged
         * packet handled, so the answer is not needed.
         */
        public MessageBuilder<T> consumer(ToBooleanBiFunction<T, Object> handler) {
            return consumer((BiConsumer<T, Object>) handler::applyAsBool);
        }

        /** The network-thread spelling of {@link #consumer(ToBooleanBiFunction)}. */
        public MessageBuilder<T> consumerNetworkThread(ToBooleanBiFunction<T, Object> handler) {
            return consumer(handler);
        }

        public void add() {
            channel.registerMessage(id, type, encoder, decoder, consumer);
            if (loginPackets != null) channel.addLoginMessages(new LoginMessages<>(loginPackets, loginIndexSetter));
        }

        // Forge 1.20.2 hands the handler its context directly, not through a supplier. The mod's
        // calls to consumer, consumerMainThread and consumerNetworkThread are sent here.

        public MessageBuilder<T> contextConsumer(BiConsumer<T, Object> handler) {
            return consumer((BiConsumer<T, Object>) (message, source) -> handler.accept(message, contextOf(source)));
        }

        public MessageBuilder<T> contextConsumer(ToBooleanBiFunction<T, Object> handler) {
            return contextConsumer((BiConsumer<T, Object>) handler::applyAsBool);
        }

        private static Object contextOf(Object source) {
            return source instanceof Supplier<?> supplier ? supplier.get() : source;
        }

        /** Forge 1.20.2's {@code codec(StreamCodec)}: its encode and decode take the buffer first. */
        @SuppressWarnings("unchecked")
        public MessageBuilder<T> codec(Object streamCodec) {
            encoder((message, buffer) -> PayloadBridge.call(streamCodec, "encode", buffer, message));
            decoder(buffer -> (T) PayloadBridge.call(streamCodec, "decode", buffer));
            return this;
        }

        /** Forge 1.20.2's {@code add()}, which returns the channel for the next message. */
        public SimpleChannelWrapper added() {
            add();
            return channel;
        }

        // Forge 1.20.1 sent login messages while a player connected. NeoForge and Forge 26.x configure a
        // connection with tasks instead, so a task Retromod adds sends them while the client configures.

        /** Forge's {@code loginIndex(getter, setter)}: the setter numbers each login message as it is sent. */
        public MessageBuilder<T> loginIndex(Function<T, Integer> getter, BiConsumer<T, Integer> setter) {
            this.loginIndexSetter = setter;
            return this;
        }

        /** Forge's {@code buildLoginPacketList(builder)}: the messages a connecting client gets, by whether it is local. */
        public MessageBuilder<T> buildLoginPacketList(Function<Boolean, ?> builder) {
            this.loginPackets = builder;
            return this;
        }

        /** Forge's {@code markAsLoginPacket()}: one message from the type's no-argument constructor. */
        public MessageBuilder<T> markAsLoginPacket() {
            this.loginPackets = local -> List.of(LoginMessages.newMessage(type));
            return this;
        }

        /** Forge's {@code noResponse()}. The configuration task never waits for an answer, so it changes nothing. */
        public MessageBuilder<T> noResponse() {
            return this;
        }
    }

    /** One message type's login messages: what builds them, and Forge's index setter they pass through. */
    record LoginMessages<T>(Function<Boolean, ?> builder, BiConsumer<T, Integer> indexSetter) {

        /** The messages for a connection, in the builder's order; Forge's list holds name and message pairs. */
        @SuppressWarnings("unchecked")
        List<Object> build(boolean local, int firstIndex) {
            List<Object> messages = new ArrayList<>();
            Object built = builder.apply(local);
            if (built == null) return messages;
            for (Object entry : (Iterable<?>) built) {
                Object message = entry instanceof Map.Entry<?, ?> pair ? pair.getValue() : entry;
                if (indexSetter != null) indexSetter.accept((T) message, firstIndex + messages.size());
                messages.add(message);
            }
            return messages;
        }

        /** Forge's default login message, from the type's public no-argument constructor. */
        static Object newMessage(Class<?> type) {
            try {
                return type.getConstructor().newInstance();
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("Inaccessible no-arg constructor for login message " + type.getName(), e);
            }
        }
    }

    /** Stand-in for Forge 1.20.1's {@code HandshakeHandler}, which only passes itself to a mod's login handlers. */
    public static final class HandshakeHandler {
        private static final HandshakeHandler INSTANCE = new HandshakeHandler();

        private HandshakeHandler() {}

        /** Forge's {@code indexFirst(handler)}: the mod's login handler, with the handshake in front. */
        public static <M extends IntSupplier> BiConsumer<M, Supplier<Context>> indexFirst(HandshakeConsumer<M> next) {
            return (message, context) -> next.accept(INSTANCE, message, context);
        }

        /** Forge's {@code biConsumerFor(handler)}, the same without Forge's index check. */
        public static <M extends IntSupplier> BiConsumer<M, Supplier<Context>> biConsumerFor(HandshakeConsumer<M> next) {
            return indexFirst(next);
        }
    }

    /** Forge 1.20.1's {@code HandshakeHandler.HandshakeConsumer}. */
    @FunctionalInterface
    public interface HandshakeConsumer<M extends IntSupplier> {
        // The bound keeps Forge's erasure, accept(HandshakeHandler, IntSupplier, Supplier), which a mod's lambda implements.
        void accept(HandshakeHandler handler, M message, Supplier<Context> context);
    }

    public record PacketRegistration<T>(
        int id,
        Class<T> messageType,
        BiConsumer<T, Object> encoder,
        Function<Object, T> decoder,
        BiConsumer<T, Object> consumer
    ) {
        @SuppressWarnings("unchecked")
        void encode(Object message, Object buffer) {
            ((BiConsumer<Object, Object>) (BiConsumer<?, Object>) encoder).accept(message, buffer);
        }

        @SuppressWarnings("unchecked")
        void handle(Object message, Context context) {
            if (consumer == null) return;
            Supplier<Context> supplier = () -> context;
            ((BiConsumer<Object, Object>) (BiConsumer<?, Object>) consumer).accept(message, supplier);
        }
    }

    /**
     * Stand-in for Forge's {@code PacketDistributor}. Each constant names a kind of target, and
     * {@code with} or {@code noArg} binds the argument the mod supplies.
     */
    public static final class PacketDistributor {
        public static final PacketDistributor PLAYER = new PacketDistributor("PLAYER");
        public static final PacketDistributor DIMENSION = new PacketDistributor("DIMENSION");
        public static final PacketDistributor NEAR = new PacketDistributor("NEAR");
        public static final PacketDistributor ALL = new PacketDistributor("ALL");
        public static final PacketDistributor SERVER = new PacketDistributor("SERVER");
        public static final PacketDistributor TRACKING_ENTITY = new PacketDistributor("TRACKING_ENTITY");
        public static final PacketDistributor TRACKING_ENTITY_AND_SELF =
                new PacketDistributor("TRACKING_ENTITY_AND_SELF");
        public static final PacketDistributor TRACKING_CHUNK = new PacketDistributor("TRACKING_CHUNK");
        public static final PacketDistributor NMLIST = new PacketDistributor("NMLIST");

        private static final String CUSTOM = "CUSTOM";

        private final String kind;
        // A mod's own distributor: what builds its packet consumer, and the way its packets go.
        private final BiFunction<Object, Object, Object> functor;
        private final NetworkDirection direction;

        private PacketDistributor(String kind) {
            this(kind, null, "SERVER".equals(kind) ? NetworkDirection.PLAY_TO_SERVER : NetworkDirection.PLAY_TO_CLIENT);
        }

        /** Forge's constructor for a mod's own distributor: {@code functor} turns the bound argument into a packet consumer. */
        @SuppressWarnings("unchecked")
        public PacketDistributor(BiFunction<?, ?, ?> functor, NetworkDirection allowedDirection) {
            this(CUSTOM, (BiFunction<Object, Object, Object>) functor, allowedDirection);
        }

        private PacketDistributor(String kind, BiFunction<Object, Object, Object> functor, NetworkDirection direction) {
            this.kind = kind;
            this.functor = functor;
            this.direction = direction;
        }

        /** Forge 1.20.1's form; a mod's own functor from then takes the Supplier. */
        public PacketTarget with(Supplier<?> argument) {
            if (functor != null) return custom(argument);
            return new PacketTarget(kind, argument.get());
        }

        /** Forge 1.20.2's form, which takes the player, entity, chunk, or point itself, and so does its functor. */
        public PacketTarget with(Object argument) {
            if (functor != null) return custom(argument);
            return new PacketTarget(kind, argument);
        }

        public PacketTarget noArg() {
            // Both eras share this call, so a functor gets an empty Supplier: 1.20.1 functors read it, later ones ignore it.
            if (functor != null) return custom((Supplier<?>) () -> null);
            return new PacketTarget(kind, null);
        }

        @SuppressWarnings("unchecked")
        private PacketTarget custom(Object functorArgument) {
            return new PacketTarget(CUSTOM, new Custom((Consumer<Object>) functor.apply(this, functorArgument), direction));
        }

        /** A mod's own target: the packet consumer its distributor built, and the way the packets go. */
        record Custom(Consumer<Object> packets, NetworkDirection direction) {}

        /** A bound target: the kind of send and the player, entity, chunk, or point it names. */
        public record PacketTarget(String kind, Object argument) {
            /** Forge's {@code getDirection()}: to the server for SERVER, to clients for the rest, as built for a mod's own. */
            public NetworkDirection getDirection() {
                if (argument instanceof Custom custom) return custom.direction();
                return "SERVER".equals(kind) ? NetworkDirection.PLAY_TO_SERVER : NetworkDirection.PLAY_TO_CLIENT;
            }

            /** Forge's {@code send(Packet)}: one built packet to this target; the mod's call passes it as Object. */
            public void send(Object packet) {
                if (argument instanceof Custom custom) {
                    custom.packets().accept(packet);
                    return;
                }
                ForgeChannels forge = forgeChannels();
                if (forge != null) {
                    forge.sendPacket(this, packet);
                    return;
                }
                VanillaTargets.send(this, packet);
            }
        }

        /**
         * Forge's {@code TargetPoint}. Forge passes the radius squared; NeoForge takes the radius.
         * Built through {@link #of} because its constructors name Minecraft types.
         */
        public record TargetPoint(Object excluded, double x, double y, double z, double r2,
                Object dimension) {
            public static TargetPoint of(Object excluded, double x, double y, double z, double r2,
                    Object dimension) {
                return new TargetPoint(excluded, x, y, z, r2, dimension);
            }

            public static TargetPoint of(double x, double y, double z, double r2, Object dimension) {
                return new TargetPoint(null, x, y, z, r2, dimension);
            }

            public static Supplier<TargetPoint> p(double x, double y, double z, double r2,
                    Object dimension) {
                TargetPoint point = of(x, y, z, r2, dimension);
                return () -> point;
            }
        }
    }

    /** The host types and calls a Forge channel needs, resolved once from NeoForge's loader. */
    static final class PayloadBridge {
        private final ClassLoader loader;
        private final Class<?> payloadInterface;
        private final Class<?> payloadType;
        private final Class<?> streamCodec;
        private final Class<?> payloadHandler;
        private final Class<?> handlerThread;
        private final Class<?> payloadContext;
        private final Class<?> distributor;
        private final Class<?> clientDistributor;

        PayloadBridge(ClassLoader loader, Class<?> payloadInterface, Class<?> payloadType,
                Class<?> streamCodec, Class<?> payloadHandler, Class<?> payloadContext,
                Class<?> handlerThread, Class<?> distributor, Class<?> clientDistributor) {
            this.loader = loader;
            this.payloadInterface = payloadInterface;
            this.payloadType = payloadType;
            this.streamCodec = streamCodec;
            this.payloadHandler = payloadHandler;
            this.payloadContext = payloadContext;
            this.handlerThread = handlerThread;
            this.distributor = distributor;
            this.clientDistributor = clientDistributor;
        }

        static PayloadBridge resolve(ClassLoader loader) throws ClassNotFoundException {
            Class<?> payload = Class.forName(
                    "net.minecraft.network.protocol.common.custom.CustomPacketPayload", false, loader);
            return new PayloadBridge(loader, payload,
                    Class.forName(payload.getName() + "$Type", false, loader),
                    Class.forName("net.minecraft.network.codec.StreamCodec", false, loader),
                    Class.forName("net.neoforged.neoforge.network.handling.IPayloadHandler", false, loader),
                    Class.forName("net.neoforged.neoforge.network.handling.IPayloadContext", false, loader),
                    Class.forName("net.neoforged.neoforge.network.registration.HandlerThread", false, loader),
                    Class.forName("net.neoforged.neoforge.network.PacketDistributor", false, loader),
                    optionalClass("net.neoforged.neoforge.client.network.ClientPacketDistributor", loader));
        }

        private static Class<?> optionalClass(String name, ClassLoader loader) {
            try {
                return Class.forName(name, false, loader);
            } catch (ClassNotFoundException e) {
                return null;
            }
        }

        /** Registers one Forge channel as a bidirectional, optional, main-thread payload. */
        @SuppressWarnings({"unchecked", "rawtypes"})
        void register(Object event, SimpleChannelWrapper channel) throws ReflectiveOperationException {
            Object type = payloadType.getConstructors()[0].newInstance(channel.channelId());
            channel.bindPayloadType(type);

            Object registrar = LegacyPublicMethods.method(event.getClass(), "registrar", String.class)
                    .invoke(event, channel.protocolVersion());
            registrar = LegacyPublicMethods.method(registrar.getClass(), "optional").invoke(registrar);
            registrar = LegacyPublicMethods.method(registrar.getClass(), "executesOn", handlerThread)
                    .invoke(registrar, Enum.valueOf((Class) handlerThread, "MAIN"));

            Object codec = proxy(streamCodec, new CodecHandler(this, channel));
            Object handler = proxy(payloadHandler, new HandlerHandler(this));
            channel.payloadHandler = handler;
            // A channel with login messages also travels while a client configures, where they are sent.
            boolean configurable = channel.hasLoginMessages();
            String register = configurable ? "commonBidirectional" : "playBidirectional";
            method(registrar.getClass(), register, 3, false).invoke(registrar, type, codec, handler);
            channel.configurable = configurable;
        }

        /** The configuration task that sends every channel's login messages to a client that has the channel. */
        @SuppressWarnings("unchecked")
        Object loginTask(Class<?> taskInterface, Object typeId, Object listener) {
            // It ends at once, as NeoForge's own sync tasks do. The client's answers arrive as ordinary messages.
            return Proxy.newProxyInstance(taskInterface.getClassLoader(), new Class<?>[]{taskInterface}, (proxy, method, args) -> {
                if (method.getName().equals("type") && method.getParameterCount() == 0) return typeId;
                if (method.getName().equals("run") && method.getParameterCount() == 1) {
                    // The task always ends, so a mod whose messages fail cannot hold the client in configuration.
                    try {
                        sendLoginMessages(listener, (Consumer<Object>) args[0]);
                    } finally {
                        callTyped(listener, "finishCurrentTask", typeId);
                    }
                    return null;
                }
                return objectMethod(proxy, method, args, "Retromod's Forge login messages");
            });
        }

        private void sendLoginMessages(Object listener, Consumer<Object> sender) {
            boolean local;
            try {
                Object connection = callTyped(listener, "getConnection", null);
                local = Boolean.TRUE.equals(callTyped(connection, "isMemoryConnection", null));
            } catch (RuntimeException | LinkageError unreadable) {
                warnLoginFailure("could not read a joining connection, so it gets no old Forge login messages", unreadable);
                return;
            }
            for (SimpleChannelWrapper channel : CHANNELS.values()) {
                // Only a channel registered for configuration can travel now; one that got login messages later cannot.
                if (!channel.configurable || !channel.hasLoginMessages()) continue;
                // The mod's builder, constructor and encoder never ran here before, so any failure costs only this channel.
                try {
                    // A client without the channel, such as a vanilla one, got none of its login messages from Forge either.
                    if (!Boolean.TRUE.equals(callTyped(listener, "hasChannel", channel.payloadType()))) continue;
                    List<Object> payloads = new ArrayList<>();
                    for (Object message : checkedLoginMessages(channel, local, loader)) payloads.add(channel.payload(message));
                    payloads.forEach(sender);
                } catch (RuntimeException | LinkageError failed) {
                    warnLoginFailure("could not send the login messages of Forge network channel " + channel.channelId()
                            + ", so joining clients do not get them", failed);
                }
            }
        }

        /** Calls the public method of this name that takes no argument, or one that {@code argument} fits. */
        static Object callTyped(Object target, String name, Object argument) {
            try {
                for (Method candidate : LegacyPublicMethods.methods(target.getClass())) {
                    int count = argument == null ? 0 : 1;
                    if (!candidate.getName().equals(name) || candidate.getParameterCount() != count
                            || Modifier.isStatic(candidate.getModifiers())) {
                        continue;
                    }
                    if (count == 0) return candidate.invoke(target);
                    if (candidate.getParameterTypes()[0].isInstance(argument)) return candidate.invoke(target, argument);
                }
                throw new NoSuchMethodException(target.getClass().getName() + "." + name);
            } catch (InvocationTargetException e) {
                Throwable cause = e.getCause();
                if (cause instanceof RuntimeException runtime) throw runtime;
                if (cause instanceof Error error) throw error;
                throw new IllegalStateException(cause);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("Could not call " + name + " on " + target, e);
            }
        }

        /** Registers each payload of a Forge 1.21 payload channel with its own type and codec. */
        @SuppressWarnings({"unchecked", "rawtypes"})
        void registerDirect(Object event, PayloadChannelWrapper channel) throws ReflectiveOperationException {
            for (DirectPayload payload : channel.payloads()) {
                Object registrar = LegacyPublicMethods.method(event.getClass(), "registrar", String.class)
                        .invoke(event, channel.protocolVersion());
                registrar = LegacyPublicMethods.method(registrar.getClass(), "optional").invoke(registrar);
                registrar = LegacyPublicMethods.method(registrar.getClass(), "executesOn", handlerThread)
                        .invoke(registrar, Enum.valueOf((Class) handlerThread, payload.mainThread() ? "MAIN" : "NETWORK"));
                Object handler = proxy(payloadHandler, new DirectHandler(payload.handler()));
                String register = (payload.configuration() ? "configuration" : "play") + payload.flow();
                method(registrar.getClass(), register, 3, false).invoke(registrar, payload.type(), payload.codec(), handler);
                // NeoForge from 1.21.11 also wants the client side of what the server sends.
                if (!payload.flow().equals("ToServer")) channel.rememberClientHandler(payload.type(), handler);
            }
        }

        Object payload(SimpleChannelWrapper channel, PacketRegistration<?> registration, Object message) {
            if (channel.payloadType() == null) {
                throw new IllegalStateException("Forge network channel " + channel.channelId()
                        + " was not registered with NeoForge, so it cannot send messages.");
            }
            return proxy(payloadInterface, new Payload(channel.payloadType(), registration, message));
        }

        void sendToServer(Object payload) {
            Class<?> owner = clientDistributor != null ? clientDistributor : distributor;
            invokeStatic(owner, "sendToServer", payload);
        }

        void send(PacketDistributor.PacketTarget target, Object payload) {
            Object argument = target.argument();
            switch (target.kind()) {
                case "PLAYER" -> invokeStatic(distributor, "sendToPlayer", argument, payload);
                case "ALL" -> invokeStatic(distributor, "sendToAllPlayers", payload);
                case "SERVER" -> sendToServer(payload);
                case "TRACKING_ENTITY" ->
                        invokeStatic(distributor, "sendToPlayersTrackingEntity", argument, payload);
                case "TRACKING_ENTITY_AND_SELF" ->
                        invokeStatic(distributor, "sendToPlayersTrackingEntityAndSelf", argument, payload);
                case "TRACKING_CHUNK" -> invokeStatic(distributor, "sendToPlayersTrackingChunk",
                        call(argument, "getLevel"), call(argument, "getPos"), payload);
                case "DIMENSION" -> invokeStatic(distributor, "sendToPlayersInDimension",
                        serverLevel(argument), payload);
                case "NEAR" -> {
                    PacketDistributor.TargetPoint point = (PacketDistributor.TargetPoint) argument;
                    invokeStatic(distributor, "sendToPlayersNear", serverLevel(point.dimension()),
                            point.excluded(), point.x(), point.y(), point.z(),
                            Math.sqrt(point.r2()), payload);
                }
                case "NMLIST" -> {
                    for (Object connection : (Iterable<?>) argument) {
                        sendToConnection(connection, payload, false);
                    }
                }
                default -> throw new IllegalArgumentException("Unsupported Forge packet target "
                        + target.kind());
            }
        }

        void sendToConnection(Object connection, Object payload, boolean serverbound) {
            Object wrapped = packet(payload, serverbound);
            try {
                method(connection.getClass(), "send", 1, false).invoke(connection, wrapped);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("Could not send a Forge network message", e);
            }
        }

        /** Minecraft's custom payload packet that carries {@code payload} to the server or to a client. */
        Object packet(Object payload, boolean serverbound) {
            String packet = serverbound
                    ? "net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket"
                    : "net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket";
            try {
                return Class.forName(packet, false, loader).getConstructors()[0].newInstance(payload);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("Could not build a Forge network packet", e);
            }
        }

        void reply(Object context, Object payload) {
            contextCall(context, "reply", payload);
        }

        @SuppressWarnings("unchecked")
        CompletableFuture<Void> enqueueWork(Object context, Runnable work) {
            try {
                return (CompletableFuture<Void>) payloadContext.getMethod("enqueueWork", Runnable.class)
                        .invoke(context, work);
            } catch (InvocationTargetException e) {
                // The mod's own work failed; report its exception, not the reflective wrapper.
                Throwable cause = e.getCause();
                if (cause instanceof RuntimeException runtime) throw runtime;
                if (cause instanceof Error error) throw error;
                throw new IllegalStateException(cause);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("Could not queue Forge network work", e);
            }
        }

        Object player(Object context) {
            return contextCall(context, "player");
        }

        Object connection(Object context) {
            return contextCall(context, "connection");
        }

        boolean isServerbound(Object context) {
            Object flow = contextCall(context, "flow");
            return flow instanceof Enum<?> direction && direction.name().equals("SERVERBOUND");
        }

        /** NeoForge's context implementations are not public, so calls go through the interface. */
        private Object contextCall(Object context, String name, Object... args) {
            try {
                return method(payloadContext, name, args.length, false).invoke(context, args);
            } catch (InvocationTargetException e) {
                Throwable cause = e.getCause();
                if (cause instanceof RuntimeException runtime) throw runtime;
                throw new IllegalStateException(cause);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("Could not call " + name + " on the payload context", e);
            }
        }

        /** The ServerLevel for a dimension key, through the running server. */
        private Object serverLevel(Object dimension) {
            try {
                Object server = Class.forName("net.neoforged.neoforge.server.ServerLifecycleHooks",
                        false, loader).getMethod("getCurrentServer").invoke(null);
                return method(server.getClass(), "getLevel", 1, false).invoke(server, dimension);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("Could not find the level for " + dimension, e);
            }
        }

        private Object proxy(Class<?> type, InvocationHandler handler) {
            return Proxy.newProxyInstance(loader, new Class<?>[]{type}, handler);
        }

        /** Calls a NeoForge send method; the trailing varargs array is always empty. */
        private void invokeStatic(Class<?> owner, String name, Object... leading) {
            try {
                Object[] args = Arrays.copyOf(leading, leading.length + 1);
                args[leading.length] = Array.newInstance(payloadInterface, 0);
                method(owner, name, args.length, true).invoke(null, args);
            } catch (InvocationTargetException e) {
                throw new IllegalStateException("NeoForge rejected a Forge network message",
                        e.getCause());
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("Could not send a Forge network message", e);
            }
        }

        static Object call(Object target, String name, Object... args) {
            try {
                return method(target.getClass(), name, args.length, false).invoke(target, args);
            } catch (InvocationTargetException e) {
                Throwable cause = e.getCause();
                if (cause instanceof RuntimeException runtime) throw runtime;
                throw new IllegalStateException(cause);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("Could not call " + name + " on " + target, e);
            }
        }

        // Each lookup found so far, by class, so a message or payload read does not scan the class again.
        private static final Map<Class<?>, Map<String, Method>> FOUND = new ConcurrentHashMap<>();

        /** The public method with this name and arity, found on the class or an interface it implements. */
        static Method method(Class<?> owner, String name, int arity, boolean isStatic)
                throws NoSuchMethodException {
            Map<String, Method> known = FOUND.computeIfAbsent(owner, type -> new ConcurrentHashMap<>());
            String key = name + "/" + arity + (isStatic ? "/static" : "");
            Method cached = known.get(key);
            if (cached != null) return cached;
            for (Method candidate : owner.getMethods()) {
                if (candidate.getName().equals(name) && candidate.getParameterCount() == arity
                        && Modifier.isStatic(candidate.getModifiers()) == isStatic) {
                    known.put(key, candidate);
                    return candidate;
                }
            }
            throw new NoSuchMethodException(owner.getName() + "." + name + " with " + arity
                    + " parameter(s)");
        }

        /** Answers Object's methods for a proxy, and runs interface default methods unchanged. */
        static Object objectMethod(Object proxy, Method method, Object[] args, Object identity)
                throws Throwable {
            return switch (method.getName()) {
                case "equals" -> proxy == args[0];
                case "hashCode" -> System.identityHashCode(proxy);
                case "toString" -> String.valueOf(identity);
                default -> {
                    if (method.isDefault()) yield InvocationHandler.invokeDefault(proxy, method, args);
                    throw new UnsupportedOperationException(method.toString());
                }
            };
        }
    }

    /** A built packet sent the way Minecraft sends one, to the targets Forge's distributor named; used on NeoForge. */
    static final class VanillaTargets {
        private static final String[] SERVER_HOOKS = {
                "net.neoforged.neoforge.server.ServerLifecycleHooks", "net.minecraftforge.server.ServerLifecycleHooks"};
        // The running server a test stands in, since the hooks above are the loader's.
        static volatile Object serverForTesting;

        private VanillaTargets() {}

        static void send(PacketDistributor.PacketTarget target, Object packet) {
            Object argument = target.argument();
            switch (target.kind()) {
                case "PLAYER" -> toPlayer(argument, packet);
                case "ALL" -> PayloadBridge.call(playerList(packet), "broadcastAll", packet);
                case "DIMENSION" -> PayloadBridge.call(playerList(packet), "broadcastAll", packet, argument);
                case "NEAR" -> {
                    // Forge passed the radius squared, and the player list takes the radius.
                    PacketDistributor.TargetPoint point = (PacketDistributor.TargetPoint) argument;
                    PayloadBridge.call(playerList(packet), "broadcast", point.excluded(), point.x(), point.y(), point.z(),
                            Math.sqrt(point.r2()), point.dimension(), packet);
                }
                // 1.21.11 renamed broadcast and broadcastAndSend; the older name is tried second.
                case "TRACKING_ENTITY" -> callFirst(chunkSource(argument), new String[] {"sendToTrackingPlayers", "broadcast"},
                        argument, packet);
                case "TRACKING_ENTITY_AND_SELF" -> callFirst(chunkSource(argument),
                        new String[] {"sendToTrackingPlayersAndSelf", "broadcastAndSend"}, argument, packet);
                case "TRACKING_CHUNK" -> {
                    Object chunkMap = field(PayloadBridge.call(PayloadBridge.call(argument, "getLevel"), "getChunkSource"),
                            "chunkMap");
                    for (Object player : (Iterable<?>) PayloadBridge.call(chunkMap, "getPlayers",
                            PayloadBridge.call(argument, "getPos"), false)) {
                        toPlayer(player, packet);
                    }
                }
                case "NMLIST" -> {
                    for (Object connection : (Iterable<?>) argument) PayloadBridge.call(connection, "send", packet);
                }
                case "SERVER" -> PayloadBridge.call(PayloadBridge.call(minecraft(packet), "getConnection"), "send", packet);
                default -> throw new IllegalArgumentException("Unsupported Forge packet target " + target.kind());
            }
        }

        private static void toPlayer(Object player, Object packet) {
            PayloadBridge.call(field(player, "connection"), "send", packet);
        }

        private static Object chunkSource(Object entity) {
            return PayloadBridge.call(PayloadBridge.call(entity, "level"), "getChunkSource");
        }

        /** Calls the first of {@code names} the target has with this many arguments. */
        private static void callFirst(Object target, String[] names, Object... args) {
            for (String name : names) {
                try {
                    PayloadBridge.method(target.getClass(), name, args.length, false);
                } catch (NoSuchMethodException older) {
                    continue;
                }
                PayloadBridge.call(target, name, args);
                return;
            }
            throw new IllegalStateException("Retromod found none of " + Arrays.toString(names)
                    + " on " + target.getClass().getName());
        }

        private static Object field(Object owner, String name) {
            try {
                return owner.getClass().getField(name).get(owner);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("Could not read " + name + " from " + owner, e);
            }
        }

        private static Object playerList(Object packet) {
            return PayloadBridge.call(server(packet.getClass().getClassLoader()), "getPlayerList");
        }

        /** The running server, through whichever loader's lifecycle hooks the host has. */
        private static Object server(ClassLoader loader) {
            if (serverForTesting != null) return serverForTesting;
            for (String hooks : SERVER_HOOKS) {
                try {
                    Object server = Class.forName(hooks, false, loader).getMethod("getCurrentServer").invoke(null);
                    if (server != null) return server;
                } catch (ClassNotFoundException otherLoader) {
                    // The other loader's hooks; try the next.
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException("Could not reach the running server", e);
                }
            }
            throw new IllegalStateException("Retromod found no running server to send a Forge packet to");
        }

        private static Object minecraft(Object packet) {
            try {
                return Class.forName("net.minecraft.client.Minecraft", false, packet.getClass().getClassLoader())
                        .getMethod("getInstance").invoke(null);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("A Forge packet to the server can only be sent from a client", e);
            }
        }
    }

    /** Forge 26.x's own SimpleChannel, reached by reflection: each old channel opens one and adds its messages. */
    static final class ForgeChannels {
        private final Class<?> builder;
        private final Class<?> distributor;
        private final Class<?> packetTarget;
        private final Class<?> targetPoint;

        // Forge's NetworkDirection, whose constants build a channel's packet; null where only sends are needed.
        private final Class<?> directions;

        ForgeChannels(Class<?> builder, Class<?> distributor, Class<?> packetTarget, Class<?> targetPoint) {
            this(builder, distributor, packetTarget, targetPoint, null);
        }

        ForgeChannels(Class<?> builder, Class<?> distributor, Class<?> packetTarget, Class<?> targetPoint,
                Class<?> directions) {
            this.builder = builder;
            this.distributor = distributor;
            this.packetTarget = packetTarget;
            this.targetPoint = targetPoint;
            this.directions = directions;
        }

        /** Forge's channel API, or null on NeoForge, which has payloads instead, and on older Forge. */
        static ForgeChannels resolve(ClassLoader loader) {
            try {
                Class.forName("net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent", false, loader);
                return null;
            } catch (ClassNotFoundException notNeoForge) {
                // Forge, or no loader at all.
            }
            try {
                String network = "net.minecraftforge.network.";
                return new ForgeChannels(Class.forName(network + "ChannelBuilder", false, loader),
                        Class.forName(network + "PacketDistributor", false, loader),
                        Class.forName(network + "PacketDistributor$PacketTarget", false, loader),
                        Class.forName(network + "PacketDistributor$TargetPoint", false, loader),
                        Class.forName(network + "NetworkDirection", false, loader));
            } catch (ClassNotFoundException olderForge) {
                return null;
            }
        }

        /** A Forge channel under the old channel's id, optional on both sides as an old one was to a missing peer. */
        Object open(Object channelId, String protocolVersion) {
            return build(channelId, protocolVersion, "simpleChannel");
        }

        /** The same for an old event channel, whose listeners read the raw payload. */
        Object openEvents(Object channelId, String protocolVersion) {
            return build(channelId, protocolVersion, "eventNetworkChannel");
        }

        private Object build(Object channelId, String protocolVersion, String kind) {
            try {
                Method named = null;
                for (Method candidate : builder.getMethods()) {
                    if (candidate.getName().equals("named") && candidate.getParameterCount() == 1
                            && candidate.getParameterTypes()[0].isInstance(channelId)) {
                        named = candidate;
                    }
                }
                if (named == null) throw new NoSuchMethodException("ChannelBuilder.named for " + channelId);
                Object channel = named.invoke(null, channelId);
                channel = builder.getMethod("networkProtocolVersion", int.class).invoke(channel, numericVersion(protocolVersion));
                channel = builder.getMethod("optional").invoke(channel);
                return builder.getMethod(kind).invoke(channel);
            } catch (ReflectiveOperationException e) {
                throw failure("open Forge network channel " + channelId, e);
            }
        }

        /** Adds one old message, with its own id, encoder, decoder, and network-thread handler. */
        void add(Object channel, PacketRegistration<?> registration) {
            try {
                Object message = LegacyPublicMethods.method(channel.getClass(), "messageBuilder", Class.class, int.class)
                        .invoke(channel, registration.messageType(), registration.id());
                Class<?> messageBuilder = message.getClass();
                message = LegacyPublicMethods.method(messageBuilder, "encoder", BiConsumer.class).invoke(message, registration.encoder());
                message = LegacyPublicMethods.method(messageBuilder, "decoder", Function.class).invoke(message, registration.decoder());
                BiConsumer<Object, Object> handler = (received, context) ->
                        handleReceived(registration, received, new Context(context, this));
                message = LegacyPublicMethods.method(messageBuilder, "consumerNetworkThread", BiConsumer.class).invoke(message, handler);
                LegacyPublicMethods.method(messageBuilder, "add").invoke(message);
            } catch (ReflectiveOperationException e) {
                throw failure("add " + registration.messageType().getName() + " to a Forge network channel", e);
            }
        }

        void sendToServer(Object channel, Object message) {
            send(channel, message, target("SERVER", null));
        }

        /** The old target kinds map onto Forge's own distributor constants of the same names. */
        void send(Object channel, PacketDistributor.PacketTarget target, Object message) {
            send(channel, message, target(target.kind(), target.argument()));
        }

        void sendToConnection(Object channel, Object message, Object connection) {
            invokeTwo(channel, "send", message, connection);
        }

        private volatile boolean listeningForLogin;

        /** Forge 26.x's login configuration event, configuration task type, and simple task. */
        record LoginTaskClasses(Class<?> event, Class<?> type, Class<?> task) {}

        /** Adds Retromod's login message task to every connection Forge 26.x configures; called once a channel has one. */
        synchronized void listenForLogin() {
            if (listeningForLogin) return;
            listeningForLogin = true;
            try {
                ClassLoader loader = builder.getClassLoader();
                listenForLogin(new LoginTaskClasses(
                        Class.forName("net.minecraftforge.event.network.GatherLoginConfigurationTasksEvent", false, loader),
                        Class.forName("net.minecraft.server.network.ConfigurationTask$Type", false, loader),
                        Class.forName("net.minecraftforge.network.config.SimpleConfigurationTask", false, loader)));
            } catch (ReflectiveOperationException | RuntimeException e) {
                LOGGER.warn("Retromod could not listen for Forge's connection configuration, so a connecting client "
                        + "does not get old Forge login messages: {}", e.toString());
            }
        }

        /** Listens on the event's static bus, and gives each configuring connection the login message task. */
        void listenForLogin(LoginTaskClasses classes) throws ReflectiveOperationException {
            Object bus = classes.event().getField("BUS").get(null);
            Consumer<Object> listener = event -> addLoginTask(event, classes);
            LegacyPublicMethods.method(bus.getClass(), "addListener", Consumer.class).invoke(bus, listener);
        }

        /** A Forge configuration task that sends every channel's login messages; Forge ends it after it runs. */
        private void addLoginTask(Object event, LoginTaskClasses classes) {
            try {
                Object type = classes.type().getConstructor(String.class).newInstance(LOGIN_TASK);
                Consumer<Object> send = this::sendLoginMessages;
                Object task = classes.task().getConstructor(classes.type(), Consumer.class).newInstance(type, send);
                PayloadBridge.callTyped(event, "addTask", task);
            } catch (ReflectiveOperationException | RuntimeException e) {
                LOGGER.warn("Retromod could not add the task that sends old Forge login messages: {}", e.toString());
            }
        }

        private void sendLoginMessages(Object context) {
            Object connection;
            boolean local;
            try {
                connection = PayloadBridge.callTyped(context, "getConnection", null);
                local = Boolean.TRUE.equals(PayloadBridge.callTyped(connection, "isMemoryConnection", null));
            } catch (RuntimeException | LinkageError unreadable) {
                warnLoginFailure("could not read a joining connection, so it gets no old Forge login messages", unreadable);
                return;
            }
            for (SimpleChannelWrapper channel : CHANNELS.values()) {
                Object forgeChannel = channel.forgeChannel();
                if (!channel.hasLoginMessages() || forgeChannel == null) continue;
                // Forge ends the task when this returns, so one channel's failure only costs its own messages.
                try {
                    if (!Boolean.TRUE.equals(PayloadBridge.callTyped(forgeChannel, "isRemotePresent", connection))) continue;
                    List<Object> packets = new ArrayList<>();
                    for (Object message : checkedLoginMessages(channel, local, builder.getClassLoader())) {
                        packets.add(buildPacket("CONFIGURATION_TO_CLIENT", forgeChannel, message));
                    }
                    for (Object packet : packets) PayloadBridge.callTyped(context, "send", packet);
                } catch (RuntimeException | LinkageError failed) {
                    warnLoginFailure("could not send the login messages of Forge network channel " + channel.channelId()
                            + ", so joining clients do not get them", failed);
                }
            }
        }

        /** The packet Forge's direction of the same name builds for this channel and message. */
        Object toVanillaPacket(Object channel, Object message, NetworkDirection direction) {
            return buildPacket(direction.name(), channel, message);
        }

        private Object buildPacket(String direction, Object channel, Object message) {
            if (directions == null) throw new IllegalStateException("Forge's NetworkDirection was not found");
            try {
                Object forgeDirection = directions.getField(direction).get(null);
                return PayloadBridge.method(directions, "buildPacket", 2, false).invoke(forgeDirection, channel, message);
            } catch (InvocationTargetException e) {
                throw rethrown(e);
            } catch (ReflectiveOperationException e) {
                throw failure("build a packet for a Forge network message", e);
            }
        }

        /** A built packet to the old target, through Forge's own target of the same kind. */
        void sendPacket(PacketDistributor.PacketTarget target, Object packet) {
            Object forgeTarget = target(target.kind(), target.argument());
            try {
                PayloadBridge.method(forgeTarget.getClass(), "send", 1, false).invoke(forgeTarget, packet);
            } catch (InvocationTargetException e) {
                throw rethrown(e);
            } catch (ReflectiveOperationException e) {
                throw failure("send a packet to a Forge packet target", e);
            }
        }

        void reply(Object channel, Object message, Object context) {
            invokeTwo(channel, "reply", message, context);
        }

        @SuppressWarnings("unchecked")
        CompletableFuture<Void> enqueueWork(Object context, Runnable work) {
            return (CompletableFuture<Void>) contextCall(context, "enqueueWork", work);
        }

        Object contextCall(Object context, String name, Object... args) {
            try {
                return PayloadBridge.method(context.getClass(), name, args.length, false).invoke(context, args);
            } catch (InvocationTargetException e) {
                throw rethrown(e);
            } catch (ReflectiveOperationException e) {
                throw failure("call " + name + " on a Forge network context", e);
            }
        }

        private void send(Object channel, Object message, Object target) {
            try {
                LegacyPublicMethods.method(channel.getClass(), "send", Object.class, packetTarget).invoke(channel, message, target);
            } catch (InvocationTargetException e) {
                throw rethrown(e);
            } catch (ReflectiveOperationException e) {
                throw failure("send a Forge network message", e);
            }
        }

        private Object target(String kind, Object argument) {
            try {
                Object constant = distributor.getField(kind).get(null);
                if (kind.equals("ALL") || kind.equals("SERVER")) {
                    return distributor.getMethod("noArg").invoke(constant);
                }
                if (argument instanceof PacketDistributor.TargetPoint point) argument = targetPoint(point);
                return distributor.getMethod("with", Object.class).invoke(constant, argument);
            } catch (ReflectiveOperationException e) {
                throw failure("build the Forge packet target " + kind, e);
            }
        }

        /** Forge's TargetPoint, which also takes the radius squared. */
        private Object targetPoint(PacketDistributor.TargetPoint point) throws ReflectiveOperationException {
            for (var constructor : targetPoint.getConstructors()) {
                int count = constructor.getParameterCount();
                if (point.excluded() == null && count == 5) {
                    return constructor.newInstance(point.x(), point.y(), point.z(), point.r2(), point.dimension());
                }
                if (point.excluded() != null && count == 6) {
                    return constructor.newInstance(point.excluded(), point.x(), point.y(), point.z(), point.r2(),
                            point.dimension());
                }
            }
            throw new NoSuchMethodException("PacketDistributor.TargetPoint constructor");
        }

        /** Calls the two-argument method whose second parameter takes {@code second}. */
        private static void invokeTwo(Object target, String name, Object first, Object second) {
            try {
                for (Method method : LegacyPublicMethods.methods(target.getClass())) {
                    if (method.getName().equals(name) && method.getParameterCount() == 2
                            && method.getParameterTypes()[1].isInstance(second)) {
                        method.invoke(target, first, second);
                        return;
                    }
                }
                throw new NoSuchMethodException(target.getClass().getName() + "." + name);
            } catch (InvocationTargetException e) {
                throw rethrown(e);
            } catch (ReflectiveOperationException e) {
                throw failure("call " + name + " on a Forge network channel", e);
            }
        }

        private static int numericVersion(String version) {
            try {
                return Integer.parseInt(version);
            } catch (NumberFormatException notANumber) {
                return String.valueOf(version).hashCode();
            }
        }

        private static RuntimeException rethrown(InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException runtime) return runtime;
            if (cause instanceof Error error) throw error;
            return new IllegalStateException(cause);
        }

        private static IllegalStateException failure(String action, ReflectiveOperationException e) {
            return new IllegalStateException("Retromod could not " + action + " through Forge's networking API", e);
        }
    }

    /** A Forge message carried as a NeoForge payload. */
    private record Payload(Object type, PacketRegistration<?> registration, Object message)
            implements InvocationHandler {
        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            if (method.getName().equals("type") && method.getParameterCount() == 0) return type;
            return PayloadBridge.objectMethod(proxy, method, args, message);
        }
    }

    private static Payload payloadOf(Object payload) {
        return (Payload) Proxy.getInvocationHandler(payload);
    }

    /** {@code StreamCodec}: a VarInt message id, then the mod's own encoding. */
    private record CodecHandler(PayloadBridge payloads, SimpleChannelWrapper channel)
            implements InvocationHandler {
        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            if (method.getName().equals("decode") && method.getParameterCount() == 1) {
                Object buffer = args[0];
                int id = (Integer) PayloadBridge.call(buffer, "readVarInt");
                PacketRegistration<?> registration = channel.registration(id);
                Object message = registration.decoder().apply(buffer);
                return payloads.payload(channel, registration, message);
            }
            if (method.getName().equals("encode") && method.getParameterCount() == 2) {
                Object buffer = args[0];
                Payload payload = payloadOf(args[1]);
                PayloadBridge.method(buffer.getClass(), "writeVarInt", 1, false)
                        .invoke(buffer, payload.registration().id());
                payload.registration().encode(payload.message(), buffer);
                return null;
            }
            return PayloadBridge.objectMethod(proxy, method, args, "Forge codec " + channel.channelId());
        }
    }

    /** {@code IPayloadHandler} for a Forge 1.21 payload: the mod's handler gets the payload and its context. */
    private record DirectHandler(BiConsumer<Object, Object> handler) implements InvocationHandler {
        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            if (method.getName().equals("handle") && method.getParameterCount() == 2) {
                handler.accept(args[0], new Context(args[1]));
                return null;
            }
            return PayloadBridge.objectMethod(proxy, method, args, "Forge payload handler");
        }
    }

    /** {@code IPayloadHandler}: hands the decoded message to the mod's Forge consumer. */
    private record HandlerHandler(PayloadBridge payloads) implements InvocationHandler {
        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            if (method.getName().equals("handle") && method.getParameterCount() == 2) {
                Payload payload = payloadOf(args[0]);
                handleReceived(payload.registration(), payload.message(), new Context(args[1]));
                return null;
            }
            return PayloadBridge.objectMethod(proxy, method, args, "Forge payload handler");
        }
    }
}
