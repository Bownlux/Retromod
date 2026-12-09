/*
 * Retromod: Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.fabric;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.RetromodTransformer;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

/** Links old raw-channel networking on Fabric API's typed payloads, from 1.20.5 in intermediary names and on 26.x. */
public final class Pre1_20_5ServerNetworkingBridge {

    private static final Logger LOGGER = LoggerFactory.getLogger("Retromod");

    private static final String API = "net/fabricmc/fabric/api/networking/v1/";
    static final String SERVER_NETWORKING = API + "ServerPlayNetworking";
    static final String OLD_HANDLER = SERVER_NETWORKING + "$PlayChannelHandler";
    static final String HANDLER = "com/retromod/generated/legacynet/LegacyServerPlayChannelHandler";
    static final String POLYFILL_HANDLER = "com/retromod/polyfill/fabric/embedded/ServerPlayChannelHandler";
    static final String BRIDGE = "com/retromod/polyfill/fabric/embedded/FabricNetworkingBridge";
    static final String CLIENT_BRIDGE = "com/retromod/shim/api/fabric/embedded/ClientPlayNetworkingV1Bridge";
    static final String GAME_TASKS = "com/retromod/shim/fabric/embedded/LegacyGameTasks";
    static final String SENDER = API + "PacketSender";
    static final String QUERY_START = API + "ServerLoginConnectionEvents$QueryStart";
    static final String PAYLOAD_REGISTRY = API + "PayloadTypeRegistry";
    private static final String OBJECT = "Ljava/lang/Object;";
    private static final String MINECRAFT_SERVER = "net/minecraft/server/MinecraftServer";

    /** The host classes one name set calls these members on, as internal names. */
    record Names(String id, String player, String listener, String buf, String packet, String clientboundPacket,
            String serverboundPacket, String loginListener, List<String> sendListeners, List<String> handlers,
            List<String> executors, String executeIfPossible) {

        String desc(String... types) {
            StringBuilder out = new StringBuilder("(");
            for (String type : types) out.append('L').append(type).append(';');
            return out.append(')').toString();
        }
    }

    // Fabric 1.20.5 to 1.21.11 run intermediary names. Executors: the server, the client and their task loops.
    static final Names INTERMEDIARY = new Names("net/minecraft/class_2960", "net/minecraft/class_3222",
            "net/minecraft/class_3244", "net/minecraft/class_2540", "net/minecraft/class_2596", "net/minecraft/class_2658",
            "net/minecraft/class_2817", "net/minecraft/class_3248",
            List.of("net/minecraft/class_7648", "io/netty/util/concurrent/GenericFutureListener"), List.of(HANDLER, OLD_HANDLER),
            List.of(MINECRAFT_SERVER, "net/minecraft/class_3176", "net/minecraft/class_1132", "net/minecraft/class_310",
                    "net/minecraft/class_4093", "net/minecraft/class_1255"),
            "method_40000");

    // 26.x runs Mojang names, and the networking polyfill there maps the old handler to its own interface. Only that
    // name is keyed: while the loader API runtime is on it maps the old handler to its shared type and owns the calls.
    static final Names MOJANG = new Names("net/minecraft/resources/Identifier", "net/minecraft/server/level/ServerPlayer",
            "net/minecraft/server/network/ServerGamePacketListenerImpl", "net/minecraft/network/FriendlyByteBuf",
            "net/minecraft/network/protocol/Packet", "net/minecraft/network/protocol/common/ClientboundCustomPayloadPacket",
            "net/minecraft/network/protocol/common/ServerboundCustomPayloadPacket",
            "net/minecraft/server/network/ServerLoginPacketListenerImpl",
            List.of("net/minecraft/network/PacketSendListener", "io/netty/util/concurrent/GenericFutureListener"),
            List.of(POLYFILL_HANDLER),
            List.of(MINECRAFT_SERVER, "net/minecraft/server/dedicated/DedicatedServer", "net/minecraft/client/server/IntegratedServer",
                    "net/minecraft/client/Minecraft", "net/minecraft/util/thread/ReentrantBlockableEventLoop",
                    "net/minecraft/util/thread/BlockableEventLoop"),
            "executeIfPossible");

    static final String OLD_CREATE = INTERMEDIARY.desc(INTERMEDIARY.id(), INTERMEDIARY.buf()) + "L" + INTERMEDIARY.packet() + ";";
    static final String OLD_REGISTER = INTERMEDIARY.desc(INTERMEDIARY.id(), OLD_HANDLER) + "Z";
    static final String OLD_SEND = INTERMEDIARY.desc(INTERMEDIARY.player(), INTERMEDIARY.id(), INTERMEDIARY.buf()) + "V";
    static final String OLD_RECEIVE = INTERMEDIARY.desc(MINECRAFT_SERVER, INTERMEDIARY.player(), INTERMEDIARY.listener(),
            INTERMEDIARY.buf(), SENDER) + "V";
    static final String OLD_PACKET_CTOR = INTERMEDIARY.desc(INTERMEDIARY.id(), INTERMEDIARY.buf()) + "V";
    static final String OLD_QUERY_START = INTERMEDIARY.desc(INTERMEDIARY.loginListener(), MINECRAFT_SERVER, SENDER,
            API + "ServerLoginNetworking$LoginSynchronizer") + "V";
    static final String CLIENTBOUND_PACKET = INTERMEDIARY.clientboundPacket();
    static final String SERVERBOUND_PACKET = INTERMEDIARY.serverboundPacket();
    static final String EXECUTE = "(Ljava/lang/Runnable;)V";
    // What a class that uses old channels names: a channel handler type, or an id beside a buffer in a raw send.
    // An old Fabric mod's jar is in intermediary names on every host.
    static final List<String> OLD_CHANNEL_SIGNS = List.of("PlayNetworking$PlayChannelHandler",
            "Lnet/minecraft/class_2960;Lnet/minecraft/class_2540;");

    private Pre1_20_5ServerNetworkingBridge() {}

    /** Registers the redirects only on a Fabric API with typed payloads and without the channel form. */
    public static void register(RetromodTransformer transformer) {
        ClassNode networking = ClassResourceInspector.read(SERVER_NETWORKING);
        if (networking == null || hasMethod(networking, "registerGlobalReceiver", OLD_REGISTER)
                || ClassResourceInspector.read(PAYLOAD_REGISTRY) == null) {
            LOGGER.debug("Fabric API still has channel-based networking, or no typed payloads");
            return;
        }
        registerRedirects(transformer);
        LOGGER.debug("Linked channel-based networking calls to the networking bridge");
    }

    /** Unconditional registration in intermediary names, for offline transforms and transform-shape tests. */
    public static void registerRedirects(RetromodTransformer transformer) {
        // The old handler becomes a per-mod interface that keeps its typed method, so a lambda and a
        // class that implements it both still implement it.
        transformer.registerSyntheticClass(HANDLER, generateHandler());
        transformer.registerClassRedirect(OLD_HANDLER, HANDLER);
        registerCalls(transformer, INTERMEDIARY);
    }

    /** The same calls on Fabric 26.x in Mojang names, for builds whose loader API runtime is off; Fabric mods only. */
    public static void registerMojangRedirects(RetromodTransformer transformer) {
        // While the runtime is on it owns these types, and the transformer leaves its keys to it.
        registerCalls(transformer, MOJANG);
    }

    private static void registerCalls(RetromodTransformer transformer, Names n) {
        String id = n.id();
        String buf = n.buf();
        String packet = "L" + n.packet() + ";";
        // The class redirect may or may not have reached the call descriptor by the time the method
        // redirect is looked up, so every handler name is keyed.
        for (String handler : n.handlers()) {
            String h = "L" + handler + ";";
            server(transformer, "registerGlobalReceiver", n.desc(id, handler) + "Z", "registerServerGlobalReceiver", 2, "Z");
            server(transformer, "registerReceiver", n.desc(n.listener(), id, handler) + "Z", "registerServerReceiver", 3,
                    "Z");
            server(transformer, "unregisterGlobalReceiver", n.desc(id) + h, "unregisterServerGlobalReceiver", 1, OBJECT);
            server(transformer, "unregisterReceiver", n.desc(n.listener(), id) + h, "unregisterServerReceiver", 2, OBJECT);
        }
        server(transformer, "send", n.desc(n.player(), id, buf) + "V", "serverSend", 3, "V");
        server(transformer, "getServer", n.desc(n.listener()) + "L" + MINECRAFT_SERVER + ";", "serverOf", 1, OBJECT);
        server(transformer, "createS2CPacket", n.desc(id, buf) + packet, "serverCreatePacket", 2, OBJECT);

        // A 1.20.1 mod also built the vanilla payload packets from a channel and a buffer itself.
        transformer.registerConstructorRedirect(n.clientboundPacket(), n.desc(id, buf) + "V", BRIDGE, "serverCreatePacket",
                erased(2, OBJECT));
        transformer.registerConstructorRedirect(n.serverboundPacket(), n.desc(id, buf) + "V", CLIENT_BRIDGE,
                "createC2SPacket", erased(2, OBJECT));

        // PacketSender lost its channel members; the helper takes the sender first.
        sender(transformer, "sendPacket", n.desc(id, buf) + "V", "senderSendRaw", 3, "V");
        for (String listener : n.sendListeners()) {
            sender(transformer, "sendPacket", n.desc(id, buf, listener) + "V", "senderSendRawWithListener", 4, "V");
        }
        sender(transformer, "createPacket", n.desc(id, buf) + packet, "senderCreateRawPacket", 3, OBJECT);

        // 1.20.5's login start event hands a LoginPacketSender where it handed a PacketSender.
        String oldQueryStart = n.desc(n.loginListener(), MINECRAFT_SERVER, SENDER, API + "ServerLoginNetworking$LoginSynchronizer")
                + "V";
        transformer.registerLambdaSamNarrowing(QUERY_START, "onLoginStart", oldQueryStart,
                oldQueryStart.replace("L" + SENDER + ";", "L" + API + "LoginPacketSender;"));

        // An old receiver hands its real work to the game thread, which now runs it as a later task,
        // so that work keeps the receiver's guard. Only a mod that uses old channels needs it.
        for (String executor : n.executors()) {
            executor(transformer, executor, "execute", "execute");
            executor(transformer, executor, n.executeIfPossible(), "executeIfPossible");
        }
    }

    private static void server(RetromodTransformer transformer, String name, String desc, String bridgeName,
            int arity, String result) {
        transformer.registerMethodRedirect(SERVER_NETWORKING, name, desc, BRIDGE, bridgeName, erased(arity, result));
    }

    private static void sender(RetromodTransformer transformer, String name, String desc, String bridgeName,
            int arity, String result) {
        transformer.registerMethodRedirect(SENDER, name, desc, BRIDGE, bridgeName, erased(arity, result), true);
    }

    private static void executor(RetromodTransformer transformer, String owner, String name, String helperName) {
        // A wrapping redirect: a mod's own executor that calls super.execute keeps that call. The helper
        // travels with the mod, so the translated jar still runs without Retromod.
        transformer.registerWrappingMethodRedirect(owner, name, EXECUTE, GAME_TASKS, helperName,
                "(" + OBJECT + "Ljava/lang/Runnable;)V");
        transformer.limitRedirectToModsBefore(owner, name, EXECUTE, "1.20.5");
        transformer.limitRedirectToModsNaming(owner, name, EXECUTE, OLD_CHANNEL_SIGNS);
    }

    /** A bridge descriptor with {@code arity} Object parameters, so one target serves every name set. */
    private static String erased(int arity, String result) {
        return "(" + OBJECT.repeat(arity) + ")" + result;
    }

    /** {@code interface LegacyServerPlayChannelHandler { void receive(<the old typed parameters>); }} */
    static byte[] generateHandler() {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_INTERFACE, HANDLER, null,
                "java/lang/Object", null);
        cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "receive", OLD_RECEIVE, null, null).visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static boolean hasMethod(ClassNode owner, String name, String descriptor) {
        for (MethodNode method : owner.methods) {
            if (method.name.equals(name) && method.desc.equals(descriptor)) return true;
        }
        return false;
    }
}
