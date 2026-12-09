/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.fabric;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.SyntheticEmbedder;
import com.retromod.core.RetromodVersion;
import com.retromod.embedder.ModVersionInfo;
import com.retromod.polyfill.fabric.FabricNetworkingPolyfill;
import com.retromod.shim.OfflineRegistration;
import com.retromod.shim.ShimRegistry;
import com.retromod.util.McReflect;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicVerifier;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.objectweb.asm.Opcodes.*;

/** Old raw channel calls a 1.20.4 or older Fabric mod makes, linked on Fabric 1.20.5 to 1.21.11 (#443). */
class Pre1_20_5ChannelPacketTest {

    private static final String BRIDGE = Pre1_20_5ServerNetworkingBridge.BRIDGE;
    private static final String NET = Pre1_20_5ServerNetworkingBridge.SERVER_NETWORKING;
    private static final String ID = "Lnet/minecraft/class_2960;";
    private static final String BUF = "Lnet/minecraft/class_2540;";
    private static final String LISTENER = "Lnet/minecraft/class_3244;";
    private static final String OLD_MOD_JAR = "oldmod-1.0.jar";
    private static final Handle METAFACTORY = new Handle(H_INVOKESTATIC, "java/lang/invoke/LambdaMetafactory",
            "metafactory", "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;"
                    + "Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodHandle;Ljava/lang/invoke/MethodType;)"
                    + "Ljava/lang/invoke/CallSite;", false);

    private final RetromodTransformer transformer = RetromodTransformer.getInstance();
    private String savedTarget;

    @BeforeEach
    void register() {
        savedTarget = RetromodVersion.TARGET_MC_VERSION;
        transformer.clearRedirectsForTesting();
        Pre1_20_5ServerNetworkingBridge.registerRedirects(transformer);
    }

    @AfterEach
    void clear() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        transformer.clearRedirectsForTesting();
    }

    @Test
    @DisplayName("Cardinal Components 5's createS2CPacket builds a real packet, cast back to the packet type its caller expects")
    void channelPacketIsBuiltByTheBridge() throws Exception {
        ClassNode out = transform(method("cca/Sync", "(" + ID + BUF + ")Ljava/lang/Object;", mv -> {
            mv.visitVarInsn(ALOAD, 0);
            mv.visitVarInsn(ALOAD, 1);
            mv.visitMethodInsn(INVOKESTATIC, NET, "createS2CPacket", Pre1_20_5ServerNetworkingBridge.OLD_CREATE, false);
            mv.visitInsn(ARETURN);
        }));
        MethodInsnNode call = onlyCall(out, BRIDGE);
        assertEquals("serverCreatePacket", call.name);
        assertEquals("(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;", call.desc);
        assertEquals("net/minecraft/class_2596", ((TypeInsnNode) call.getNext()).desc,
                "the caller keeps its Packet type, so its own cast to the payload packet still verifies");
        verify(out);
    }

    @Test
    @DisplayName("A mod's own new CustomPayloadS2CPacket(id, buf) and C2S packet are built by the bridges")
    void vanillaPayloadPacketsAreBuiltByTheBridges() throws Exception {
        ClassNode out = transform(method("appleskin/Sync", "(" + ID + BUF + ")V", mv -> {
            for (String packet : new String[]{Pre1_20_5ServerNetworkingBridge.CLIENTBOUND_PACKET,
                    Pre1_20_5ServerNetworkingBridge.SERVERBOUND_PACKET}) {
                mv.visitTypeInsn(NEW, packet);
                mv.visitInsn(DUP);
                mv.visitVarInsn(ALOAD, 0);
                mv.visitVarInsn(ALOAD, 1);
                mv.visitMethodInsn(INVOKESPECIAL, packet, "<init>", Pre1_20_5ServerNetworkingBridge.OLD_PACKET_CTOR, false);
                mv.visitInsn(POP);
            }
            mv.visitInsn(RETURN);
        }));
        List<String> factories = calls(out).stream().map(c -> c.owner + "." + c.name).toList();
        assertEquals(List.of(BRIDGE + ".serverCreatePacket", Pre1_20_5ServerNetworkingBridge.CLIENT_BRIDGE + ".createC2SPacket"),
                factories);
        verify(out);
    }

    @Test
    @DisplayName("Every old server member goes to the bridge: per-connection receivers and unregistering")
    void oldServerMembersGoToTheBridge() throws Exception {
        String handler = "L" + Pre1_20_5ServerNetworkingBridge.OLD_HANDLER + ";";
        ClassNode out = transform(method("mod/Net", "(" + LISTENER + ID + BUF + handler + ")V", mv -> {
            mv.visitVarInsn(ALOAD, 0);
            mv.visitVarInsn(ALOAD, 1);
            mv.visitVarInsn(ALOAD, 3);
            mv.visitMethodInsn(INVOKESTATIC, NET, "registerReceiver", "(" + LISTENER + ID + handler + ")Z", false);
            mv.visitInsn(POP);
            mv.visitVarInsn(ALOAD, 0);
            mv.visitVarInsn(ALOAD, 1);
            mv.visitMethodInsn(INVOKESTATIC, NET, "unregisterReceiver", "(" + LISTENER + ID + ")" + handler, false);
            mv.visitInsn(POP);
            mv.visitVarInsn(ALOAD, 1);
            mv.visitMethodInsn(INVOKESTATIC, NET, "unregisterGlobalReceiver", "(" + ID + ")" + handler, false);
            mv.visitInsn(POP);
            mv.visitInsn(RETURN);
        }));
        assertEquals(List.of("registerServerReceiver", "unregisterServerReceiver", "unregisterServerGlobalReceiver"),
                calls(out).stream().filter(c -> c.owner.equals(BRIDGE)).map(c -> c.name).toList());
        verify(out);
    }

    @Test
    @DisplayName("A PacketSender channel send becomes a static bridge call that takes the sender first")
    void packetSenderChannelSendIsDevirtualized() throws Exception {
        String sender = "Lnet/fabricmc/fabric/api/networking/v1/PacketSender;";
        ClassNode out = transform(method("mod/Reply", "(" + sender + ID + BUF + ")V", mv -> {
            mv.visitVarInsn(ALOAD, 0);
            mv.visitVarInsn(ALOAD, 1);
            mv.visitVarInsn(ALOAD, 2);
            mv.visitMethodInsn(INVOKEINTERFACE, Pre1_20_5ServerNetworkingBridge.SENDER, "sendPacket", "(" + ID + BUF + ")V",
                    true);
            mv.visitVarInsn(ALOAD, 0);
            mv.visitVarInsn(ALOAD, 1);
            mv.visitVarInsn(ALOAD, 2);
            mv.visitMethodInsn(INVOKEINTERFACE, Pre1_20_5ServerNetworkingBridge.SENDER, "createPacket",
                    "(" + ID + BUF + ")Lnet/minecraft/class_2596;", true);
            mv.visitInsn(POP);
            mv.visitInsn(RETURN);
        }));
        List<MethodInsnNode> bridged = calls(out);
        assertEquals(List.of("senderSendRaw", "senderCreateRawPacket"), bridged.stream().map(c -> c.name).toList());
        for (MethodInsnNode call : bridged) {
            assertEquals(INVOKESTATIC, call.getOpcode());
            assertEquals(BRIDGE, call.owner);
        }
        verify(out);
    }

    @Test
    @DisplayName("A class that implements the old handler implements the per-mod handler with its own typed method")
    void handlerClassImplementsTheTypedHandler() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, "mod/EchoHandler", null, "java/lang/Object",
                new String[]{Pre1_20_5ServerNetworkingBridge.OLD_HANDLER});
        MethodVisitor receive = cw.visitMethod(ACC_PUBLIC, "receive", Pre1_20_5ServerNetworkingBridge.OLD_RECEIVE, null, null);
        receive.visitCode();
        receive.visitInsn(RETURN);
        receive.visitMaxs(0, 0);
        receive.visitEnd();
        cw.visitEnd();

        ClassNode out = transform(cw.toByteArray());
        assertEquals(List.of(Pre1_20_5ServerNetworkingBridge.HANDLER), out.interfaces);
        ClassNode handler = read(transformer.getSyntheticClasses().get(Pre1_20_5ServerNetworkingBridge.HANDLER));
        assertNotEquals(0, handler.access & ACC_INTERFACE);
        assertEquals(1, handler.methods.size());
        assertEquals("receive" + Pre1_20_5ServerNetworkingBridge.OLD_RECEIVE,
                handler.methods.get(0).name + handler.methods.get(0).desc,
                "the class's own receive implements the interface method, so no bridge method is needed");
    }

    @Test
    @DisplayName("A 1.20.1 login start lambda is built for the LoginPacketSender the host hands it")
    void loginStartLambdaTakesTheLoginSender() {
        String old = Pre1_20_5ServerNetworkingBridge.OLD_QUERY_START;
        String iface = "L" + Pre1_20_5ServerNetworkingBridge.QUERY_START + ";";
        ClassNode out = transform(method("mod/Login", "()" + iface, mv -> {
            mv.visitInvokeDynamicInsn("onLoginStart", "()" + iface, METAFACTORY, Type.getMethodType(old),
                    new Handle(H_INVOKESTATIC, "mod/Login", "start", old, false), Type.getMethodType(old));
            mv.visitInsn(ARETURN);
        }));

        InvokeDynamicInsnNode indy = only(out, InvokeDynamicInsnNode.class);
        Type narrowed = Type.getMethodType(old.replace("PacketSender;", "LoginPacketSender;"));
        assertEquals(narrowed, indy.bsmArgs[0], "the lambda implements the host's method");
        assertEquals(narrowed, indy.bsmArgs[2], "the metafactory refuses an instantiated type wider than the interface method");
        assertEquals(old, ((Handle) indy.bsmArgs[1]).getDesc(), "the mod's body still takes the PacketSender");
    }

    @Test
    @DisplayName("On an intermediary host the 26.x networking polyfill leaves the old handler to this bridge")
    void polyfillLeavesIntermediaryHostsToTheBridge() {
        RetromodVersion.TARGET_MC_VERSION = "1.21.1";
        new FabricNetworkingPolyfill().registerPolyfills(transformer);
        assertEquals(Pre1_20_5ServerNetworkingBridge.HANDLER,
                transformer.getClassRedirects().get(Pre1_20_5ServerNetworkingBridge.OLD_HANDLER));
        assertNull(transformer.getClassRedirects().get("net/fabricmc/fabric/api/networking/v1/FabricPacket"),
                "no 26.x Minecraft name may reach a 1.21.1 jar");
    }

    @Test
    @DisplayName("An old mod's executor calls go to the guard helper, and a super call in its own executor stays")
    void executorCallsGoToTheGuard() throws Exception {
        String executor = "net/minecraft/class_1255";
        ClassNode out = transform(method("mod/Tasks", "(Lnet/minecraft/server/MinecraftServer;Lnet/minecraft/class_310;"
                + "Ljava/lang/Runnable;)V", mv -> {
            mv.visitVarInsn(ALOAD, 0);
            mv.visitVarInsn(ALOAD, 2);
            mv.visitMethodInsn(INVOKEVIRTUAL, "net/minecraft/server/MinecraftServer", "execute", "(Ljava/lang/Runnable;)V", false);
            mv.visitVarInsn(ALOAD, 1);
            mv.visitVarInsn(ALOAD, 2);
            mv.visitMethodInsn(INVOKEVIRTUAL, "net/minecraft/class_310", "execute", "(Ljava/lang/Runnable;)V", false);
            mv.visitVarInsn(ALOAD, 1);
            mv.visitVarInsn(ALOAD, 2);
            mv.visitMethodInsn(INVOKEVIRTUAL, executor, "method_40000", "(Ljava/lang/Runnable;)V", false);
            mv.visitInsn(RETURN);
        }));
        assertEquals(List.of("execute", "execute", "executeIfPossible"),
                calls(out).stream().filter(c -> c.owner.equals(Pre1_20_5ServerNetworkingBridge.GAME_TASKS)
                        && c.getOpcode() == INVOKESTATIC).map(c -> c.name).toList());

        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, "mod/OwnLoop", null, executor, null);
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC, "execute", "(Ljava/lang/Runnable;)V", null, null);
        mv.visitCode();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitVarInsn(ALOAD, 1);
        mv.visitMethodInsn(INVOKESPECIAL, executor, "execute", "(Ljava/lang/Runnable;)V", false);
        mv.visitInsn(RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        MethodInsnNode superCall = calls(transform(cw.toByteArray())).get(0);
        assertEquals(INVOKESPECIAL, superCall.getOpcode(), "the helper would run this override again and recurse");
        assertEquals(executor, superCall.owner);
    }

    @Test
    @DisplayName("On 26.x with the loader API runtime off, the old server, sender, packet and executor calls reach the bridges")
    void mojangCallsReachTheBridgesWithoutTheRuntime() throws Exception {
        RetromodVersion.TARGET_MC_VERSION = "26.3";
        transformer.clearRedirectsForTesting();
        // The 26.1 shim's own createS2CPacket redirect names a method 26.x lacks; the polyfill registers after it.
        new Fabric_1_21_11_to_26_1().registerRedirects(transformer);
        new FabricNetworkingPolyfill().registerPolyfills(transformer);
        String id = "Lnet/minecraft/resources/Identifier;";
        String buf = "Lnet/minecraft/network/FriendlyByteBuf;";
        String listener = "Lnet/minecraft/server/network/ServerGamePacketListenerImpl;";
        String handler = "Lcom/retromod/polyfill/fabric/embedded/ServerPlayChannelHandler;";
        String packet = "Lnet/minecraft/network/protocol/Packet;";
        String sender = "Lnet/fabricmc/fabric/api/networking/v1/PacketSender;";
        String server = "Lnet/minecraft/server/MinecraftServer;";
        String payloadPacket = "net/minecraft/network/protocol/common/ClientboundCustomPayloadPacket";
        ClassNode out = transform(method("mod/Net26", "(" + listener + id + buf + handler + sender + server
                + "Ljava/lang/Runnable;)V", mv -> {
            mv.visitVarInsn(ALOAD, 1);
            mv.visitVarInsn(ALOAD, 2);
            mv.visitMethodInsn(INVOKESTATIC, NET, "createS2CPacket", "(" + id + buf + ")" + packet, false);
            mv.visitInsn(POP);
            mv.visitVarInsn(ALOAD, 0);
            mv.visitVarInsn(ALOAD, 1);
            mv.visitVarInsn(ALOAD, 3);
            mv.visitMethodInsn(INVOKESTATIC, NET, "registerReceiver", "(" + listener + id + handler + ")Z", false);
            mv.visitInsn(POP);
            mv.visitVarInsn(ALOAD, 1);
            mv.visitMethodInsn(INVOKESTATIC, NET, "unregisterGlobalReceiver", "(" + id + ")" + handler, false);
            mv.visitInsn(POP);
            mv.visitVarInsn(ALOAD, 0);
            mv.visitMethodInsn(INVOKESTATIC, NET, "getServer", "(" + listener + ")" + server, false);
            mv.visitInsn(POP);
            mv.visitVarInsn(ALOAD, 4);
            mv.visitVarInsn(ALOAD, 1);
            mv.visitVarInsn(ALOAD, 2);
            mv.visitMethodInsn(INVOKEINTERFACE, Pre1_20_5ServerNetworkingBridge.SENDER, "sendPacket", "(" + id + buf + ")V", true);
            mv.visitVarInsn(ALOAD, 4);
            mv.visitVarInsn(ALOAD, 1);
            mv.visitVarInsn(ALOAD, 2);
            mv.visitInsn(ACONST_NULL);
            mv.visitMethodInsn(INVOKEINTERFACE, Pre1_20_5ServerNetworkingBridge.SENDER, "sendPacket",
                    "(" + id + buf + "Lnet/minecraft/network/PacketSendListener;)V", true);
            mv.visitTypeInsn(NEW, payloadPacket);
            mv.visitInsn(DUP);
            mv.visitVarInsn(ALOAD, 1);
            mv.visitVarInsn(ALOAD, 2);
            mv.visitMethodInsn(INVOKESPECIAL, payloadPacket, "<init>", "(" + id + buf + ")V", false);
            mv.visitInsn(POP);
            mv.visitVarInsn(ALOAD, 5);
            mv.visitVarInsn(ALOAD, 6);
            mv.visitMethodInsn(INVOKEVIRTUAL, "net/minecraft/server/MinecraftServer", "execute", "(Ljava/lang/Runnable;)V", false);
            mv.visitInsn(RETURN);
        }));
        assertEquals(List.of("serverCreatePacket", "registerServerReceiver", "unregisterServerGlobalReceiver", "serverOf",
                "senderSendRaw", "senderSendRawWithListener", "serverCreatePacket", "execute"),
                calls(out).stream().map(c -> c.name).toList());
        assertTrue(calls(out).stream().allMatch(c -> c.owner.equals(BRIDGE)
                || c.owner.equals(Pre1_20_5ServerNetworkingBridge.GAME_TASKS)), "every call goes to a bridge");
        verify(out);
    }

    @Test
    @DisplayName("An old channel mod's translated jar carries its game-task helper and runs its tasks without Retromod")
    void translatedJarRunsItsTasksWithoutRetromod(@TempDir Path dir) throws Exception {
        RetromodVersion.TARGET_MC_VERSION = "1.21.1";
        Map<String, byte[]> out = translateJar(dir, true);
        String helper = SyntheticEmbedder.embeddedBase(OLD_MOD_JAR) + Pre1_20_5ServerNetworkingBridge.GAME_TASKS;
        assertEquals(List.of(helper + ".execute", helper + ".executeIfPossible"),
                calls(read(out.get("oldmod/Tasks.class"))).stream().map(c -> c.owner + "." + c.name).toList());
        assertTrue(out.containsKey(helper + ".class"), "the helper travels with the mod");

        // The jar and the fake game only: no Retromod class on the class path.
        Path jar = dir.resolve("out.jar");
        writeJar(jar, out);
        try (URLClassLoader game = new URLClassLoader(new URL[] {jar.toUri().toURL(),
                IntermediaryHost.gameClasses().toUri().toURL()}, ClassLoader.getPlatformClassLoader())) {
            assertThrows(ClassNotFoundException.class,
                    () -> Class.forName("com.retromod.shim.api.fabric.embedded.RawChannels", false, game));
            Object server = game.loadClass("net.minecraft.server.MinecraftServer").getConstructor().newInstance();
            AtomicInteger ran = new AtomicInteger();
            Runnable task = ran::incrementAndGet;
            game.loadClass("oldmod.Tasks").getMethod("run", server.getClass(), Runnable.class).invoke(null, server, task);
            server.getClass().getMethod("runTasks").invoke(server);
            assertEquals(2, ran.get(), "both tasks reach the game's executor unchanged");
        }
    }

    @Test
    @DisplayName("A pre-1.20.5 mod with no old channels keeps its executor calls as written")
    void modWithoutOldChannelsKeepsItsExecutorCalls(@TempDir Path dir) throws Exception {
        RetromodVersion.TARGET_MC_VERSION = "1.21.1";
        Map<String, byte[]> out = translateJar(dir, false);
        assertEquals(List.of("net/minecraft/server/MinecraftServer.execute", "net/minecraft/server/MinecraftServer.method_40000"),
                calls(read(out.get("oldmod/Tasks.class"))).stream().map(c -> c.owner + "." + c.name).toList());
        assertTrue(out.keySet().stream().noneMatch(name -> name.startsWith("com/retromod/")),
                "nothing of Retromod's goes into the jar: " + out.keySet());
    }

    @ParameterizedTest(name = "{0} mod on {1}")
    @CsvSource({"forge, 26.3", "neoforge, 26.3", "forge, 1.21.1"})
    @DisplayName("Forge and NeoForge mods keep their vanilla executor and payload packet calls")
    void forgeFamilyModsAreLeftAlone(String loader, String target) throws Exception {
        RetromodVersion.TARGET_MC_VERSION = target;
        McReflect.setForceNeoForge("neoforge".equals(loader));
        try {
            transformer.clearRedirectsForTesting();
            ModVersionInfo mod = new ModVersionInfo("fixture", "1.0", "1.20.1", loader, "47", Set.of(), Set.of(), false);
            OfflineRegistration.register(transformer, new ShimRegistry(), mod, target, List.of());
            String packet = "net/minecraft/network/protocol/common/ClientboundCustomPayloadPacket";
            String id = "Lnet/minecraft/resources/Identifier;";
            String buf = "Lnet/minecraft/network/FriendlyByteBuf;";
            ClassNode out = transform(method("forgemod/Net", "(Lnet/minecraft/server/MinecraftServer;Ljava/lang/Runnable;" + id + buf
                    + ")V", mv -> {
                mv.visitVarInsn(ALOAD, 0);
                mv.visitVarInsn(ALOAD, 1);
                mv.visitMethodInsn(INVOKEVIRTUAL, "net/minecraft/server/MinecraftServer", "execute", "(Ljava/lang/Runnable;)V", false);
                mv.visitTypeInsn(NEW, packet);
                mv.visitInsn(DUP);
                mv.visitVarInsn(ALOAD, 2);
                mv.visitVarInsn(ALOAD, 3);
                mv.visitMethodInsn(INVOKESPECIAL, packet, "<init>", "(" + id + buf + ")V", false);
                mv.visitInsn(POP);
                mv.visitInsn(RETURN);
            }));
            assertTrue(calls(out).stream().noneMatch(c -> c.owner.equals(Pre1_20_5ServerNetworkingBridge.GAME_TASKS)
                    || c.owner.equals(BRIDGE) || c.owner.equals(Pre1_20_5ServerNetworkingBridge.CLIENT_BRIDGE)),
                    "a Fabric bridge reached a " + loader + " mod: " + calls(out).stream().map(c -> c.owner + "." + c.name).toList());
        } finally {
            McReflect.setForceNeoForge(false);
        }
    }

    @ParameterizedTest(name = "target {0}")
    @CsvSource({"1.20.1, false", "1.20.6, true", "1.21.1, true", "1.21.11, true", "26.3, false"})
    @DisplayName("Offline transforms register the bridge for exactly the intermediary hosts with typed payloads")
    void offlineTransformsMatchTheGame(String target, boolean bridged) {
        RetromodVersion.TARGET_MC_VERSION = target;
        transformer.clearRedirectsForTesting();
        ModVersionInfo mod = new ModVersionInfo("fixture", "1.0", "1.20.1", "fabric", "0.15", Set.of(), Set.of(), false);
        OfflineRegistration.register(transformer, new ShimRegistry(), mod, target, List.of());
        assertEquals(bridged, transformer.getSyntheticClasses().containsKey(Pre1_20_5ServerNetworkingBridge.HANDLER));
        assertEquals(bridged, Pre1_20_5ServerNetworkingBridge.HANDLER.equals(
                transformer.getClassRedirects().get(Pre1_20_5ServerNetworkingBridge.OLD_HANDLER)));
    }

    /**
     * A 1.20.1 mod jar whose {@code oldmod/Tasks} hands two tasks to the server, translated for the host and
     * embedded as an offline transform does, with {@code oldmod/Channels} naming an old channel handler if asked.
     */
    private Map<String, byte[]> translateJar(Path dir, boolean usesOldChannels) throws IOException {
        String server = "net/minecraft/server/MinecraftServer";
        Map<String, byte[]> classes = new TreeMap<>();
        classes.put("oldmod/Tasks", method("oldmod/Tasks", "(L" + server + ";Ljava/lang/Runnable;)V", mv -> {
            mv.visitVarInsn(ALOAD, 0);
            mv.visitVarInsn(ALOAD, 1);
            mv.visitMethodInsn(INVOKEVIRTUAL, server, "execute", "(Ljava/lang/Runnable;)V", false);
            mv.visitVarInsn(ALOAD, 0);
            mv.visitVarInsn(ALOAD, 1);
            mv.visitMethodInsn(INVOKEVIRTUAL, server, "method_40000", "(Ljava/lang/Runnable;)V", false);
            mv.visitInsn(RETURN);
        }));
        if (usesOldChannels) {
            classes.put("oldmod/Channels", method("oldmod/Channels",
                    "(L" + Pre1_20_5ServerNetworkingBridge.OLD_HANDLER + ";)V", mv -> mv.visitInsn(RETURN)));
        }
        Path source = dir.resolve(OLD_MOD_JAR);
        Map<String, byte[]> entries = new TreeMap<>();
        classes.forEach((name, bytes) -> entries.put(name + ".class", bytes));
        writeJar(source, entries);

        transformer.setModSourceVersion("1.20.1");
        transformer.setModSourceJar(source);
        Map<String, byte[]> translated = new TreeMap<>();
        classes.forEach((name, bytes) -> translated.put(name + ".class", transformer.transformClass(bytes, name)));
        Path output = dir.resolve("translated.jar");
        writeJar(output, translated);
        SyntheticEmbedder.embedIntoJar(output, OLD_MOD_JAR, transformer);
        Map<String, byte[]> out = new TreeMap<>();
        try (ZipFile zip = new ZipFile(output.toFile())) {
            for (ZipEntry entry : java.util.Collections.list(zip.entries())) {
                if (!entry.isDirectory()) out.put(entry.getName(), zip.getInputStream(entry).readAllBytes());
            }
        }
        return out;
    }

    private static void writeJar(Path jar, Map<String, byte[]> entries) throws IOException {
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(jar))) {
            for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue());
                zip.closeEntry();
            }
        }
    }

    /** A class {@code name} with one static method {@code run(desc)} whose body {@code body} writes. */
    private static byte[] method(String name, String desc, java.util.function.Consumer<MethodVisitor> body) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, name, null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "run", desc, null, null);
        mv.visitCode();
        body.accept(mv);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private ClassNode transform(byte[] input) {
        return read(transformer.transformClass(input, new ClassReader(input).getClassName()));
    }

    private static ClassNode read(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static void verify(ClassNode node) throws Exception {
        for (MethodNode method : node.methods) new Analyzer<>(new BasicVerifier()).analyze(node.name, method);
    }

    private static List<MethodInsnNode> calls(ClassNode node) {
        List<MethodInsnNode> calls = new ArrayList<>();
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof MethodInsnNode call) calls.add(call);
            }
        }
        return calls;
    }

    private static MethodInsnNode onlyCall(ClassNode node, String owner) {
        List<MethodInsnNode> found = calls(node).stream().filter(c -> c.owner.equals(owner)).toList();
        assertEquals(1, found.size(), "expected one call to " + owner + " in " + node.name);
        return found.get(0);
    }

    private static <T extends AbstractInsnNode> T only(ClassNode node, Class<T> type) {
        List<T> found = new ArrayList<>();
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (type.isInstance(insn)) found.add(type.cast(insn));
            }
        }
        assertEquals(1, found.size(), "expected exactly one " + type.getSimpleName() + " in " + node.name);
        return found.get(0);
    }
}
