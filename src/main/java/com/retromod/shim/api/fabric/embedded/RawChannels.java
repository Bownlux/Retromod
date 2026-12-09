/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.api.fabric.embedded;

import com.retromod.shim.common.embedded.LegacyPublicMethods;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Old raw channels on a Fabric host with typed payloads, in its Mojang or intermediary names, for both sides. */
public final class RawChannels {

    private static final Logger LOGGER = LoggerFactory.getLogger("Retromod-NetworkBridge");

    /** One payload registry: a connection phase and the direction its packets travel. */
    public enum Direction {
        CLIENTBOUND_PLAY(Integer.MAX_VALUE, "clientboundPlay", "playS2C"),
        SERVERBOUND_PLAY(RawChannelPayloads.SERVERBOUND_LIMIT, "serverboundPlay", "playC2S"),
        CLIENTBOUND_CONFIGURATION(Integer.MAX_VALUE, "clientboundConfiguration", "configurationS2C"),
        SERVERBOUND_CONFIGURATION(RawChannelPayloads.SERVERBOUND_LIMIT, "serverboundConfiguration", "configurationC2S");

        // The most bytes one payload may carry, which the codec checks when it reads one.
        private final int maxBytes;
        // Fabric API for 26.x has the first name, Fabric API for 1.20.5 to 1.21.11 the second.
        private final String[] registryNames;

        Direction(int maxBytes, String... registryNames) {
            this.maxBytes = maxBytes;
            this.registryNames = registryNames;
        }
    }

    static final String PAYLOAD = "net.minecraft.network.protocol.common.custom.CustomPacketPayload";
    static final String INTERMEDIARY_PAYLOAD = "net.minecraft.class_8710";
    static final String REGISTRY = "net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry";

    private static final Map<String, Object> TYPES = new ConcurrentHashMap<>();
    private static final Map<String, Boolean> CLAIMS = new ConcurrentHashMap<>();
    private static final Set<String> REPORTED = ConcurrentHashMap.newKeySet();
    private static final Map<String, Method> RECEIVE_METHODS = new ConcurrentHashMap<>();
    // The channel whose old receiver, or work it handed to a game thread, runs on this thread.
    private static final ThreadLocal<Object> RECEIVING = new ThreadLocal<>();

    private RawChannels() {}

    /** The host class under the first of {@code names} that loads, Mojang name first. */
    public static Class<?> hostClass(String... names) {
        ClassLoader loader = RawChannels.class.getClassLoader();
        for (String name : names) {
            try {
                return Class.forName(name, false, loader);
            } catch (ClassNotFoundException absent) {
                // The other name set.
            }
        }
        throw new IllegalStateException("This host has none of " + String.join(", ", names));
    }

    /** The host class {@code name}, or null where it is absent or not for this side. */
    public static Class<?> optionalHostClass(String name) {
        try {
            return Class.forName(name, false, RawChannels.class.getClassLoader());
        } catch (ClassNotFoundException | LinkageError | RuntimeException absent) {
            // Fabric Loader refuses a client class on a dedicated server with a RuntimeException.
            return null;
        }
    }

    static Class<?> payloadClass() {
        return hostClass(PAYLOAD, INTERMEDIARY_PAYLOAD);
    }

    static Class<?> typeClass() {
        return hostClass(PAYLOAD + "$Type", INTERMEDIARY_PAYLOAD + "$class_9154");
    }

    private static Class<?> codecClass() {
        return hostClass("net.minecraft.network.codec.StreamCodec", "net.minecraft.class_9139");
    }

    /** The {@code CustomPacketPayload.Type} for channel {@code id}, one for every mod and both sides. */
    public static Object type(Object id) {
        return TYPES.computeIfAbsent(id.toString(), key -> construct(typeClass(), id));
    }

    /** Registers Retromod's raw codec for {@code id} in one registry once; false when another mod owns the id there. */
    public static boolean claim(Direction direction, Object id) {
        return CLAIMS.computeIfAbsent(direction + " " + id, key -> {
            Object registry = registry(direction);
            Object type = type(id);
            Object codec = RawChannelPayloads.newCodec(codecClass(), payloadClass(), type, direction.maxBytes);
            try {
                invoke(method(hostClass(REGISTRY), "register", 2), registry, type, codec);
                LOGGER.debug("Registered a raw payload type for old channel {} ({})", id, direction);
                return true;
            } catch (IllegalArgumentException taken) {
                // A raw codec an earlier bridge registered is shared; any other codec is another mod's.
                return RawChannelPayloads.isRawCodec(registeredCodec(registry, id));
            }
        });
    }

    /** A raw payload carrying {@code data} on {@code id}. */
    public static Object payload(Object id, byte[] data) {
        return RawChannelPayloads.newPayload(payloadClass(), type(id), data);
    }

    /** A payload on {@code retromod:discarded}, which no registry knows, for a channel another mod owns. */
    public static Object discardedPayload(Object channelId) {
        // The other mod's codec cannot write Retromod's payload, and a failed write would disconnect
        // the player. The host writes this one as its id alone, and the other side ignores it.
        Object discarded = identifier(channelId.getClass(), "retromod", "discarded");
        return construct(hostClass(
                "net.minecraft.network.protocol.common.custom.DiscardedPayload", "net.minecraft.class_8711"), discarded);
    }

    /** An id of the host's id class: its static (namespace, path) factory, or its constructor before 1.21. */
    private static Object identifier(Class<?> idClass, String namespace, String path) {
        try {
            for (Method method : idClass.getMethods()) {
                if (Modifier.isStatic(method.getModifiers()) && method.getReturnType() == idClass
                        && java.util.Arrays.equals(method.getParameterTypes(), new Class<?>[]{String.class, String.class})) {
                    return method.invoke(null, namespace, path);
                }
            }
            return idClass.getConstructor(String.class, String.class).newInstance(namespace, path);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Could not build the id " + namespace + ":" + path, e);
        }
    }

    /** The bytes a raw payload carries; none for someone else's payload. */
    public static byte[] bytes(Object payload) {
        byte[] data = RawChannelPayloads.bytesOf(payload);
        return data != null ? data : new byte[0];
    }

    /** The readable bytes of a mod's buffer, left unread. */
    public static byte[] readable(Object buf) {
        // Old Fabric API copied them when it wrote the packet, so a mod could send one buffer to several players.
        try {
            Class<?> byteBuf = Class.forName("io.netty.buffer.ByteBuf", false, buf.getClass().getClassLoader());
            int count = (Integer) byteBuf.getMethod("readableBytes").invoke(buf);
            int start = (Integer) byteBuf.getMethod("readerIndex").invoke(buf);
            byte[] data = new byte[count];
            byteBuf.getMethod("getBytes", int.class, byte[].class).invoke(buf, start, data);
            return data;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Could not read an old channel buffer", e);
        }
    }

    /** A {@code FriendlyByteBuf} over {@code data}, as an old handler received it. */
    public static Object buf(byte[] data) {
        try {
            Class<?> unpooled = Class.forName("io.netty.buffer.Unpooled", false, RawChannels.class.getClassLoader());
            Object wrapped = unpooled.getMethod("wrappedBuffer", byte[].class).invoke(null, (Object) data);
            Class<?> friendly = hostClass("net.minecraft.network.FriendlyByteBuf", "net.minecraft.class_2540");
            for (Constructor<?> ctor : friendly.getConstructors()) {
                if (ctor.getParameterCount() == 1 && ctor.getParameterTypes()[0].isInstance(wrapped)) {
                    return ctor.newInstance(wrapped);
                }
            }
            throw new IllegalStateException(friendly.getName() + " has no buffer constructor");
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Could not build an old channel buffer", e);
        }
    }

    /** The registry for one direction. */
    private static Object registry(Direction direction) {
        Class<?> registries = hostClass(REGISTRY);
        for (String name : direction.registryNames) {
            for (Method method : registries.getMethods()) {
                if (Modifier.isStatic(method.getModifiers()) && method.getParameterCount() == 0
                        && method.getName().equals(name)) {
                    return invoke(method, null);
                }
            }
        }
        throw new IllegalStateException("Fabric API has no payload registry for " + direction);
    }

    /** The codec registered for {@code id}, or null when the registry cannot say. */
    private static Object registeredCodec(Object registry, Object id) {
        try {
            Method get = null;
            // The lookup is on Fabric API's implementation class, which a host may not make public.
            for (Method method : LegacyPublicMethods.methods(registry.getClass())) {
                if (method.getName().equals("get") && method.getParameterCount() == 1
                        && method.getParameterTypes()[0].isInstance(id)) get = method;
            }
            Object typeAndCodec = get != null ? get.invoke(registry, id) : null;
            if (typeAndCodec == null) return null;
            // The codec is the record component whose type is a codec, whatever its name.
            for (Method component : LegacyPublicMethods.methods(typeAndCodec.getClass())) {
                if (component.getParameterCount() == 0 && codecClass().isAssignableFrom(component.getReturnType())) {
                    return component.invoke(typeAndCodec);
                }
            }
            return null;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    /** The public method {@code name} with {@code arity} parameters on {@code owner}. */
    public static Method method(Class<?> owner, String name, int arity) {
        for (Method method : owner.getMethods()) {
            if (method.getName().equals(name) && method.getParameterCount() == arity) return method;
        }
        throw new IllegalStateException(owner.getName() + " has no " + name + " with " + arity + " parameters");
    }

    /** The public method {@code name} on {@code owner} whose parameters accept {@code args}, or null. */
    public static Method fitting(Class<?> owner, String name, Object... args) {
        for (Method method : owner.getMethods()) {
            if (!method.getName().equals(name) || method.getParameterCount() != args.length) continue;
            // Overloads differ by a parameter type, such as canSend(Identifier) beside canSend(Type);
            // a null argument fits any object type.
            boolean fits = true;
            for (int i = 0; i < args.length && fits; i++) {
                Class<?> param = method.getParameterTypes()[i];
                fits = args[i] == null ? !param.isPrimitive() : param.isInstance(args[i]);
            }
            if (fits) return method;
        }
        return null;
    }

    /** Calls the public method {@code name} that fits {@code args}, failing with a message that names it. */
    public static Object call(Class<?> owner, String name, Object target, Object... args) {
        Method method = fitting(owner, name, args);
        if (method == null) {
            throw new IllegalStateException(owner.getName() + " has no " + name + " for these arguments");
        }
        return invoke(method, target, args);
    }

    /** An old handler's {@code receive} with {@code arity} parameters, or null. */
    public static Method receiveMethod(Class<?> type, int arity) {
        // The interface method it implements comes first: Retromod's typed handler interfaces declare the old method.
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            for (Class<?> iface : current.getInterfaces()) {
                for (Method method : iface.getMethods()) {
                    if (isReceive(method, arity) && implementedBy(type, method)) return method;
                }
            }
        }
        // A lambda built for another interface shape keeps only its own declared method.
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            for (Method method : current.getDeclaredMethods()) {
                if (!isReceive(method, arity) || Modifier.isAbstract(method.getModifiers())) continue;
                try {
                    method.setAccessible(true);
                } catch (RuntimeException e) {
                    LOGGER.debug("Could not open {} for the networking bridge: {}", method, e.toString());
                }
                return method;
            }
        }
        return null;
    }

    /** Calls an old receiver for {@code channelId}; one that reaches a member this host lacks drops its packet. */
    public static void receive(Object channelId, Object handler, Object... args) {
        guarded(channelId, () -> callReceive(handler, args)).run();
    }

    /** {@code task}, guarded for the old receiver running on this thread, or unchanged outside one; a mod's game tasks come here. */
    public static Runnable guardIfReceiving(Runnable task) {
        Object channelId = RECEIVING.get();
        return channelId == null ? task : guarded(channelId, task);
    }

    /** {@code task} run for {@code channelId}: a {@link LinkageError} drops that packet's work with one log line. */
    private static Runnable guarded(Object channelId, Runnable task) {
        return () -> {
            Object outer = RECEIVING.get();
            RECEIVING.set(channelId);
            try {
                task.run();
            } catch (LinkageError e) {
                // Before the bridge this packet never arrived. The game's task loop catches only
                // exceptions, so the error would otherwise stop the server or crash the client.
                reportOnce(channelId + "#failed", "The old receiver for channel {} reached a member this Minecraft "
                        + "version lacks, so the work for its packets is dropped", channelId, e);
            } finally {
                if (outer == null) RECEIVING.remove(); else RECEIVING.set(outer);
            }
        };
    }

    /** Calls an old handler's {@code receive} with {@code args}, as old Fabric API called it. */
    static void callReceive(Object handler, Object... args) {
        Method receive = RECEIVE_METHODS.computeIfAbsent(handler.getClass().getName() + "#" + args.length,
                key -> receiveMethod(handler.getClass(), args.length));
        if (receive == null) {
            throw new IllegalStateException(handler.getClass().getName() + " has no receive method that takes "
                    + args.length + " arguments");
        }
        invoke(receive, handler, args);
    }

    /** Whether {@code type} has a body for {@code method}, not just an interface's declaration. */
    private static boolean implementedBy(Class<?> type, Method method) {
        try {
            return !Modifier.isAbstract(type.getMethod(method.getName(), method.getParameterTypes()).getModifiers());
        } catch (NoSuchMethodException e) {
            return false;
        }
    }

    private static boolean isReceive(Method method, int arity) {
        return method.getName().equals("receive") && method.getParameterCount() == arity && !method.isSynthetic();
    }

    /** A public field or getter of {@code owner} whose type is {@code type}, such as a player's connection, or null. */
    public static Object memberOfType(Object owner, Class<?> type) {
        if (owner == null) return null;
        // The member name differs between name sets; the type does not.
        try {
            for (java.lang.reflect.Field field : owner.getClass().getFields()) {
                if (!Modifier.isStatic(field.getModifiers()) && type.isAssignableFrom(field.getType())) {
                    return field.get(owner);
                }
            }
            for (Method method : LegacyPublicMethods.methods(owner.getClass())) {
                if (!Modifier.isStatic(method.getModifiers()) && method.getParameterCount() == 0
                        && type.isAssignableFrom(method.getReturnType())) {
                    return method.invoke(owner);
                }
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            LOGGER.debug("Could not read a {} from {}: {}", type.getName(), owner.getClass().getName(), e.toString());
        }
        return null;
    }

    /** Calls {@code method}, rethrowing what it threw unchecked. */
    public static Object invoke(Method method, Object target, Object... args) {
        try {
            return method.invoke(target, args);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException runtime) throw runtime;
            if (cause instanceof Error error) throw error;
            throw new IllegalStateException(method.getName() + " failed", cause);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(method.getName() + " is not accessible", e);
        }
    }

    /** Logs {@code message} once per key, so a busy channel does not flood the log; a last Throwable logs its stack. */
    public static void reportOnce(String key, String message, Object... args) {
        if (REPORTED.add(key)) LOGGER.warn(message, args);
    }

    private static Object construct(Class<?> owner, Object arg) {
        for (Constructor<?> ctor : owner.getConstructors()) {
            if (ctor.getParameterCount() == 1 && ctor.getParameterTypes()[0].isInstance(arg)) {
                try {
                    return ctor.newInstance(arg);
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException("Could not build " + owner.getName(), e);
                }
            }
        }
        throw new IllegalStateException(owner.getName() + " has no constructor for " + arg.getClass().getName());
    }
}
