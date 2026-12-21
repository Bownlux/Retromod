/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.loaderapi.LoaderApiContext;
import com.retromod.loaderapi.LoaderApiRuntime;
import com.retromod.shim.api.fabric.FabricNetworkingV0Bridge;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Calls into the deprecated v0 and v1 Fabric API modules reach the runtime's helpers and the host modules that replaced them. */
class V0ModuleRowsTest {

    private static final String API = "net/fabricmc/fabric/api/";
    private static final String MOD_CLASS = "test/fabricapi/V0Caller";
    private static final String NET = "com/retromod/loaderapi/fabric/v26/net/";
    private static final String ID = "Lnet/minecraft/resources/Identifier;";
    private static final String BUF = "Lnet/minecraft/network/FriendlyByteBuf;";
    private static final String PACKET = "Lnet/minecraft/network/protocol/Packet;";
    private static final String PLAYER = "Lnet/minecraft/world/entity/player/Player;";
    private static final String LEVEL = "Lnet/minecraft/world/level/Level;";
    private static final String STREAM = "Ljava/util/stream/Stream;";
    private static final String O = "Ljava/lang/Object;";

    private final RetromodTransformer transformer = RetromodTransformer.getInstance();
    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @BeforeEach
    void reset() {
        transformer.clearRedirectsForTesting();
    }

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        transformer.clearRedirectsForTesting();
    }

    @ParameterizedTest(name = "on {0}")
    @ValueSource(strings = {"26.1", "26.3", "26.4"})
    @DisplayName("Networking v0 registries, their context and PlayerStream reach the runtime's helpers, not the old stand-ins")
    void networkingV0(String host) {
        registerRuntime(host);
        String client = API + "network/ClientSidePacketRegistry";
        String server = API + "network/ServerSidePacketRegistry";
        String context = API + "network/PacketContext";
        String consumer = "L" + API + "network/PacketConsumer;";
        String stream = API + "server/PlayerStream";
        ClassNode out = transform(
                "get " + client + ".INSTANCE:L" + client + ";",
                "get " + server + ".INSTANCE:L" + server + ";",
                "itf " + client + ".register(" + ID + consumer + ")V",
                "itf " + server + ".register(" + ID + consumer + ")V",
                "itf " + API + "network/PacketRegistry.unregister(" + ID + ")V",
                "itf " + client + ".sendToServer(" + ID + BUF + ")V",
                "itf " + client + ".canServerReceive(" + ID + ")Z",
                "itf " + server + ".sendToPlayer(" + PLAYER + ID + BUF + ")V",
                "itf " + server + ".sendToPlayer(" + PLAYER + PACKET + ")V",
                "itf " + server + ".toPacket(" + ID + BUF + ")" + PACKET,
                "itf " + context + ".getPlayer()" + PLAYER,
                "itf " + context + ".getTaskQueue()Lnet/minecraft/util/thread/BlockableEventLoop;",
                "static " + stream + ".watching(Lnet/minecraft/world/entity/Entity;)" + STREAM,
                "static " + stream + ".around(" + LEVEL + "Lnet/minecraft/core/BlockPos;D)" + STREAM);
        String shared = NET + "shared/";
        assertEquals(List.of(
                "GETSTATIC " + shared + "LegacyClientSidePacketRegistry.INSTANCE:L" + shared + "LegacyClientSidePacketRegistry;",
                "GETSTATIC " + shared + "LegacyServerSidePacketRegistry.INSTANCE:L" + shared + "LegacyServerSidePacketRegistry;",
                "INVOKEINTERFACE " + shared + "LegacyPacketRegistry.registerLegacyV0(" + O + O + ")V",
                "INVOKEINTERFACE " + shared + "LegacyPacketRegistry.registerLegacyV0(" + O + O + ")V",
                "INVOKEINTERFACE " + shared + "LegacyPacketRegistry.unregisterLegacyV0(" + O + ")V",
                "INVOKEINTERFACE " + shared + "LegacyClientSidePacketRegistry.sendLegacyV0ToServer(" + O + O + ")V",
                "INVOKEINTERFACE " + shared + "LegacyClientSidePacketRegistry.canServerReceiveLegacyV0(" + O + ")Z",
                "INVOKEINTERFACE " + shared + "LegacyServerSidePacketRegistry.sendLegacyV0ToPlayer(" + O + O + O + ")V",
                "INVOKEINTERFACE " + shared + "LegacyServerSidePacketRegistry.sendLegacyV0PacketToPlayer(" + O + O + ")V",
                "INVOKEINTERFACE " + shared + "LegacyPacketRegistry.toLegacyV0Packet(" + O + O + ")" + O,
                "INVOKEINTERFACE " + shared + "LegacyPacketContext.legacyV0Player()" + O,
                "INVOKEINTERFACE " + shared + "LegacyPacketContext.legacyV0TaskQueue()" + O,
                "INVOKESTATIC " + NET + "LegacyPlayerStreams.watchingEntity(" + O + ")" + STREAM,
                "INVOKESTATIC " + NET + "LegacyPlayerStreams.aroundBlock(" + O + O + "D)" + STREAM),
                instructions(out));
        assertCastAfter(out, "toLegacyV0Packet", "net/minecraft/network/protocol/Packet");
        assertCastAfter(out, "legacyV0Player", "net/minecraft/world/entity/player/Player");
    }

    @ParameterizedTest(name = "on {0}")
    @ValueSource(strings = {"26.1", "26.3", "26.4"})
    @DisplayName("Client commands v1 reach one old dispatcher and the v2 builders, and commands v0 the rebuilt registry")
    void commands(String host) {
        registerRuntime(host);
        String v1 = API + "client/command/v1/";
        String command = "com/retromod/loaderapi/fabric/v26/command/";
        ClassNode out = transform(
                "get " + v1 + "ClientCommandManager.DISPATCHER:Lcom/mojang/brigadier/CommandDispatcher;",
                "static " + v1 + "ClientCommandManager.literal(Ljava/lang/String;)Lcom/mojang/brigadier/builder/LiteralArgumentBuilder;",
                "itf " + v1 + "FabricClientCommandSource.getWorld()Lnet/minecraft/client/multiplayer/ClientLevel;",
                "itf " + v1 + "FabricClientCommandSource.sendFeedback(Lnet/minecraft/network/chat/Component;)V",
                "get " + API + "registry/CommandRegistry.INSTANCE:L" + API + "registry/CommandRegistry;",
                API + "registry/CommandRegistry.register(ZLjava/util/function/Consumer;)V");
        String source = API + "client/command/v2/FabricClientCommandSource";
        assertEquals(List.of(
                "INVOKESTATIC " + command + "LegacyClientCommands.dispatcher()" + O,
                "INVOKESTATIC " + API + "client/command/v2/ClientCommands.literal(Ljava/lang/String;)Lcom/mojang/brigadier/builder/LiteralArgumentBuilder;",
                "INVOKEINTERFACE " + source + ".getLevel()Lnet/minecraft/client/multiplayer/ClientLevel;",
                "INVOKEINTERFACE " + source + ".sendFeedback(Lnet/minecraft/network/chat/Component;)V",
                "GETSTATIC " + command + "LegacyServerCommands.INSTANCE:L" + command + "LegacyServerCommands;",
                "INVOKEVIRTUAL " + command + "LegacyServerCommands.register(ZLjava/util/function/Consumer;)V"),
                instructions(out));
        assertCastAfter(out, "dispatcher", "com/mojang/brigadier/CommandDispatcher");
    }

    @ParameterizedTest(name = "on {0}")
    @ValueSource(strings = {"26.1", "26.3", "26.4"})
    @DisplayName("Lifecycle v0 events read the v1 events, and the textures, rendering v0 and renderer registry v1 calls reach their helpers")
    void eventsAndClientRegistries(String host) {
        registerRuntime(host);
        String lifecycle = API + "event/lifecycle/v1/";
        String sprites = API + "event/client/ClientSpriteRegistryCallback";
        String entities = API + "client/rendereregistry/v1/EntityRendererRegistry";
        String blockEntities = API + "client/rendereregistry/v1/BlockEntityRendererRegistry";
        String render = "com/retromod/loaderapi/fabric/v26/render/";
        String event = "Lnet/fabricmc/fabric/api/event/Event;";
        ClassNode out = transform(
                "get " + API + "event/server/ServerStartCallback.EVENT:" + event,
                "get " + API + "event/world/WorldTickCallback.EVENT:" + event,
                "itf " + API + "event/server/ServerTickCallback.tick(Lnet/minecraft/server/MinecraftServer;)V",
                "static itf " + sprites + ".event(" + ID + ")" + event,
                sprites + "$Registry.register(" + ID + ")V",
                "get " + API + "client/render/ColorProviderRegistry.BLOCK:L" + API + "client/render/ColorProviderRegistry;",
                "get " + entities + ".INSTANCE:L" + entities + ";",
                entities + ".register(Lnet/minecraft/world/entity/EntityType;Lnet/minecraft/client/renderer/entity/EntityRendererProvider;)V",
                entities + ".register(Lnet/minecraft/world/entity/EntityType;L" + entities + "$Factory;)V",
                blockEntities + ".register(Lnet/minecraft/world/level/block/entity/BlockEntityType;Ljava/util/function/Function;)V");
        assertEquals(List.of(
                "GETSTATIC " + lifecycle + "ServerLifecycleEvents.SERVER_STARTED:" + event,
                "GETSTATIC " + lifecycle + "ServerTickEvents.END_LEVEL_TICK:" + event,
                "INVOKEINTERFACE " + lifecycle + "ServerTickEvents$EndTick.onEndTick(Lnet/minecraft/server/MinecraftServer;)V",
                "INVOKESTATIC " + render + "LegacySprites.event(" + O + ")" + O,
                "INVOKEVIRTUAL " + render + "shared/LegacySpriteRegistry.registerLegacySprite(" + O + ")V",
                "GETSTATIC " + render + "shared/LegacyColorProviderRegistry.BLOCK:L" + render + "shared/LegacyColorProviderRegistry;",
                "GETSTATIC " + render + "LegacyRendererRegistriesV1.INSTANCE:L" + render + "LegacyRendererRegistriesV1;",
                "INVOKESTATIC " + render + "LegacyRendererRegistriesV1.registerEntityRenderer(" + O + O + O + ")V",
                "INVOKESTATIC " + render + "LegacyRendererRegistriesV1.registerEntityFactory(" + O + O + O + ")V",
                "INVOKESTATIC " + render + "LegacyRendererRegistriesV1.registerBlockEntityFunction(" + O + O
                        + "Ljava/util/function/Function;)V"),
                instructions(out));
    }

    @ParameterizedTest(name = "on {0}")
    @ValueSource(strings = {"26.1", "26.3", "26.4"})
    @DisplayName("Block entity sync, mining levels and the dimension teleport reach their rebuilt helpers")
    void contentHelpers(String host) {
        registerRuntime(host);
        String serializable = API + "block/entity/BlockEntityClientSerializable";
        String content = "com/retromod/loaderapi/fabric/v26/content/";
        String tag = "Lnet/minecraft/nbt/CompoundTag;";
        String teleport = "(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/server/level/ServerLevel;"
                + "Lnet/minecraft/world/level/portal/TeleportTransition;)Lnet/minecraft/world/entity/Entity;";
        String portals = "com/retromod/legacyapi/minecraft/world/level/portal/LegacyPortalInfos";
        ClassNode out = transform(
                "itf " + serializable + ".sync()V",
                "itf " + serializable + ".toClientTag(" + tag + ")" + tag,
                "static " + API + "mininglevel/v1/MiningLevelManager.getRequiredMiningLevel(Lnet/minecraft/world/level/block/state/BlockState;)I",
                "static " + API + "dimension/v1/FabricDimensions.teleport" + teleport);
        assertEquals(List.of(
                "INVOKEINTERFACE " + content + "shared/LegacyBlockEntityClientSerializable.sync()V",
                "INVOKESTATIC " + content + "LegacyBlockEntitySync.toClientTag(" + O + O + ")" + O,
                "INVOKESTATIC " + content + "LegacyMiningLevels.getRequiredMiningLevel(" + O + ")I",
                "INVOKESTATIC " + portals + ".teleport" + teleport),
                instructions(out));
        assertTrue(transformer.getSyntheticClasses().containsKey(portals), "the rebuilt teleport travels with the mod");
    }

    // ---- fixtures ----

    /** The shims the rows take over, then the runtime as a Fabric host of {@code host} registers it. */
    private void registerRuntime(String host) {
        RetromodVersion.TARGET_MC_VERSION = host;
        new FabricNetworkingV0Bridge().registerRedirects(transformer);
        LoaderApiRuntime.prepareForced(transformer, new LoaderApiContext("fabric", host,
                LoaderApiContext.TransformPath.TEST, null));
    }

    private static void assertCastAfter(ClassNode node, String call, String type) {
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof MethodInsnNode invoke && invoke.name.equals(call)) {
                    AbstractInsnNode next = invoke.getNext();
                    assertTrue(next != null && next.getOpcode() == Opcodes.CHECKCAST
                            && type.equals(((org.objectweb.asm.tree.TypeInsnNode) next).desc),
                            call + " returns Object, so the caller's " + type + " must be restored");
                    return;
                }
            }
        }
        fail("no call to " + call);
    }

    /**
     * One method per member use: {@code [static] [itf] owner.name(desc)} for a call made with null or
     * zero arguments, or {@code get owner.name:desc} for a static field read.
     */
    private ClassNode transform(String... uses) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, MOD_CLASS, null, "java/lang/Object", null);
        int index = 0;
        for (String use : uses) {
            MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "use" + index++, "()V", null, null);
            mv.visitCode();
            if (use.startsWith("get ")) {
                String member = use.substring(4);
                String owner = member.substring(0, member.indexOf('.'));
                String name = member.substring(member.indexOf('.') + 1, member.indexOf(':'));
                mv.visitFieldInsn(Opcodes.GETSTATIC, owner, name, member.substring(member.indexOf(':') + 1));
                mv.visitInsn(Opcodes.POP);
            } else {
                emitCall(mv, use);
            }
            mv.visitInsn(Opcodes.RETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }
        cw.visitEnd();
        byte[] bytes = cw.toByteArray();
        byte[] out = transformer.transformClass(bytes, MOD_CLASS);
        ClassNode node = new ClassNode();
        new ClassReader(out != null ? out : bytes).accept(node, 0);
        return node;
    }

    private static void emitCall(MethodVisitor mv, String call) {
        String member = call;
        boolean isStatic = member.startsWith("static ");
        if (isStatic) member = member.substring(7);
        boolean itf = member.startsWith("itf ");
        if (itf) member = member.substring(4);
        String owner = member.substring(0, member.indexOf('.'));
        String name = member.substring(member.indexOf('.') + 1, member.indexOf('('));
        String desc = member.substring(member.indexOf('('));
        if (!isStatic) {
            mv.visitInsn(Opcodes.ACONST_NULL);
            mv.visitTypeInsn(Opcodes.CHECKCAST, owner);
        }
        for (Type argument : Type.getArgumentTypes(desc)) {
            mv.visitInsn(switch (argument.getSort()) {
                case Type.OBJECT, Type.ARRAY -> Opcodes.ACONST_NULL;
                case Type.DOUBLE -> Opcodes.DCONST_0;
                case Type.FLOAT -> Opcodes.FCONST_0;
                case Type.LONG -> Opcodes.LCONST_0;
                default -> Opcodes.ICONST_0;
            });
        }
        int opcode = isStatic ? Opcodes.INVOKESTATIC : itf ? Opcodes.INVOKEINTERFACE : Opcodes.INVOKEVIRTUAL;
        mv.visitMethodInsn(opcode, owner, name, desc, itf);
        int size = Type.getReturnType(desc).getSize();
        if (size > 0) mv.visitInsn(size == 2 ? Opcodes.POP2 : Opcodes.POP);
    }

    /** Every call and field read in the class, in order. */
    private static List<String> instructions(ClassNode node) {
        List<String> found = new ArrayList<>();
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof MethodInsnNode call) {
                    String opcode = switch (call.getOpcode()) {
                        case Opcodes.INVOKESTATIC -> "INVOKESTATIC";
                        case Opcodes.INVOKEINTERFACE -> "INVOKEINTERFACE";
                        case Opcodes.INVOKESPECIAL -> "INVOKESPECIAL";
                        default -> "INVOKEVIRTUAL";
                    };
                    found.add(opcode + " " + call.owner + "." + call.name + call.desc);
                } else if (insn instanceof FieldInsnNode field) {
                    String opcode = field.getOpcode() == Opcodes.GETSTATIC ? "GETSTATIC" : "FIELD";
                    found.add(opcode + " " + field.owner + "." + field.name + ":" + field.desc);
                }
            }
        }
        return found;
    }
}
