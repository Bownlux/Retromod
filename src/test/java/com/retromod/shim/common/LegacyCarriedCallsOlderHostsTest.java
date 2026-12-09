/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.retromod.shim.common.LegacyCarriedCallsOlderHosts.*;
import static org.junit.jupiter.api.Assertions.*;

/** The 26.x call bridges reach NeoForge and Forge hosts from 1.20.5 to 1.21.11 where their helpers link, and only there. */
class LegacyCarriedCallsOlderHostsTest {

    record Call(int opcode, String owner, String name, String desc) {}

    static final String RL = "net/minecraft/resources/ResourceLocation";
    static final String STATE = "Lnet/minecraft/world/level/block/state/BlockState;";
    static final String STRUCTURES = "net/minecraft/world/level/StructureManager";
    static final String PIECE_AT = "(" + L_POS + "Lnet/minecraft/resources/ResourceKey;)Lnet/minecraft/world/level/levelgen/structure/StructureStart;";
    static final String SPAWN_DATA = "net/minecraft/world/level/SpawnData";
    static final String OLD_SPAWN_DATA = "(" + L_TAG + "Ljava/util/Optional;)V";
    static final String OPERATION = "net/minecraft/world/entity/ai/attributes/AttributeModifier$Operation";
    static final String NBT_IO = "net/minecraft/nbt/NbtIo";

    /** Calls a Forge 1.20.1 mod makes that a 1.21.1 host lacks. */
    static final List<Call> OLD_CALLS = List.of(
            new Call(Opcodes.INVOKESTATIC, "net/minecraft/network/chat/TextColor", "parseColor",
                    "(Ljava/lang/String;)Lnet/minecraft/network/chat/TextColor;"),
            new Call(Opcodes.INVOKEVIRTUAL, STRUCTURES, "getStructureWithPieceAt", PIECE_AT),
            new Call(Opcodes.INVOKESTATIC, NBT_IO, "read", "(Ljava/io/File;)" + L_TAG),
            new Call(Opcodes.INVOKESTATIC, NBT_IO, "write", "(" + L_TAG + "Ljava/io/File;)V"),
            new Call(Opcodes.INVOKEVIRTUAL, PLACE_SETTINGS, "setKeepLiquids", "(Z)L" + PLACE_SETTINGS + ";"),
            new Call(Opcodes.INVOKESTATIC, RL, "isValidResourceLocation", "(Ljava/lang/String;)Z"),
            new Call(Opcodes.INVOKEVIRTUAL, OPERATION, "toValue", "()I"),
            new Call(Opcodes.INVOKESPECIAL, SPAWN_DATA, "<init>", OLD_SPAWN_DATA));

    private String previousTarget;
    private RetromodTransformer transformer;

    @BeforeEach
    void setUp() {
        previousTarget = RetromodVersion.TARGET_MC_VERSION;
        transformer = RetromodTransformer.getInstance();
        transformer.clearRedirectsForTesting();
        transformer.setModSourceVersion("1.20.1");
    }

    @AfterEach
    void tearDown() {
        transformer.clearRedirectsForTesting();
        transformer.setModSourceVersion(null);
        RetromodVersion.TARGET_MC_VERSION = previousTarget;
    }

    @Test
    @DisplayName("on a 1.21.1 host each old call reaches the 26.x helper cut to that host, or the member that replaced it")
    void callsAreBridgedOn1211() {
        RetromodVersion.TARGET_MC_VERSION = "1.21.1";
        LegacyCarriedCallsOlderHosts.register(transformer, host1211()::get);

        List<String> refs = refs(transformer.transformClass(oldCalls(OLD_CALLS), "test/carried/Old"));

        assertTrue(refs.contains(CHAT_CALLS + ".parseColor(Ljava/lang/String;)Lnet/minecraft/network/chat/TextColor;"), refs.toString());
        assertTrue(refs.contains(LEVEL_CALLS + ".getStructureWithPieceAt(L" + STRUCTURES + ";" + PIECE_AT.substring(1)), refs.toString());
        assertTrue(refs.contains(NBT_FILES + ".read(Ljava/io/File;)" + L_TAG), refs.toString());
        assertTrue(refs.contains(NBT_FILES + ".write(" + L_TAG + "Ljava/io/File;)V"), refs.toString());
        assertTrue(refs.contains(STRUCTURE_SETTINGS + ".setKeepLiquids(L" + PLACE_SETTINGS + ";Z)L" + PLACE_SETTINGS + ";"), refs.toString());
        assertTrue(refs.contains(IDENTIFIER_CHECKS + ".isValidResourceLocation(Ljava/lang/String;)Z"), refs.toString());
        assertTrue(refs.contains(OPERATION + ".id()I"), refs.toString());
        assertTrue(refs.contains(LEVEL_CALLS + ".spawnData(" + L_TAG + "Ljava/util/Optional;)L" + SPAWN_DATA + ";"), refs.toString());
        // The helpers ship cut down to what the host links, with its own id class.
        ClassNode checks = LegacyLinkGapsBridgeTest.node(transformer.getSyntheticClasses().get(IDENTIFIER_CHECKS));
        assertNotNull(checks);
    }

    @Test
    @DisplayName("on a 1.21.11 host the registry's old holder, tag and stream getters take their 1.21.2 names, and the background its 1.21 form")
    void registryRenamesAndBackgroundOn12111() {
        RetromodVersion.TARGET_MC_VERSION = "1.21.11";
        Map<String, ClassNode> host = host1211();
        String registry = "net/minecraft/core/Registry";
        String key = "(Lnet/minecraft/resources/ResourceKey;)Ljava/util/Optional;";
        String tag = "(Lnet/minecraft/tags/TagKey;)Ljava/util/Optional;";
        ClassNode node = host.computeIfAbsent(registry, LegacyCarriedCallsOlderHostsTest::named);
        node.access |= Opcodes.ACC_INTERFACE;
        node.methods.add(new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "get", key, null, null));
        node.methods.add(new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "get", tag, null, null));
        node.methods.add(new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "listElements", "()Ljava/util/stream/Stream;", null, null));
        String screen = "net/minecraft/client/gui/screens/Screen";
        host.computeIfAbsent("net/minecraft/client/Minecraft", LegacyCarriedCallsOlderHostsTest::named);
        host.computeIfAbsent(screen, LegacyCarriedCallsOlderHostsTest::named);
        List<Call> calls = List.of(new Call(Opcodes.INVOKEINTERFACE, registry, "getHolder", key),
                new Call(Opcodes.INVOKEINTERFACE, registry, "getTag", tag),
                new Call(Opcodes.INVOKEINTERFACE, registry, "holders", "()Ljava/util/stream/Stream;"),
                new Call(Opcodes.INVOKEVIRTUAL, screen, "renderBackground", "(Lnet/minecraft/client/gui/GuiGraphics;)V"));
        LegacyCarriedCallsOlderHosts.register(transformer, host::get);

        List<String> refs = refs(transformer.transformClass(oldCalls(calls), "test/carried/Registry"));

        assertTrue(refs.contains(registry + ".get" + key), refs.toString());
        assertTrue(refs.contains(registry + ".get" + tag), refs.toString());
        assertTrue(refs.contains(registry + ".listElements()Ljava/util/stream/Stream;"), refs.toString());
        assertTrue(refs.contains(OLDER_CLIENT + ".renderBackground(L" + screen + ";Lnet/minecraft/client/gui/GuiGraphics;)V"), refs.toString());
    }

    @Test
    @DisplayName("the old one-argument background draw adds nothing, because 1.20.5 and newer hosts and 26.x draw the background themselves")
    void oldBackgroundDrawsNothingMore() {
        RetromodVersion.TARGET_MC_VERSION = "1.21.11";
        Map<String, ClassNode> host = host1211();
        host.computeIfAbsent("net/minecraft/client/Minecraft", LegacyCarriedCallsOlderHostsTest::named);
        LegacyCarriedCallsOlderHosts.register(transformer, host::get);

        ClassNode shipped = LegacyLinkGapsBridgeTest.node(transformer.getSyntheticClasses().get(OLDER_CLIENT));
        ClassNode members26 = LegacyLinkGapsBridgeTest.node(RebuiltApiClasses.read(CLIENT_MEMBERS));

        // A second draw blurs twice in one frame, which 1.21.6 and newer refuse.
        assertEquals(List.of(), calls(shipped, "renderBackground"), "the 1.20.5 to 1.21.11 helper");
        assertEquals(List.of(), calls(members26, "renderBackground"), "the 26.x helper");
    }

    @Test
    @DisplayName("on a 1.21.11 client the old key checks and category name reach the key mapping helper, and a list's top its y")
    void keyMappingAndListTopOn12111() {
        RetromodVersion.TARGET_MC_VERSION = "1.21.11";
        Map<String, ClassNode> host = host1211();
        String keyMapping = "net/minecraft/client/KeyMapping";
        String list = "net/minecraft/client/gui/components/AbstractSelectionList";
        host.computeIfAbsent("net/minecraft/client/Minecraft", LegacyCarriedCallsOlderHostsTest::named);
        host.computeIfAbsent(keyMapping, LegacyCarriedCallsOlderHostsTest::named);
        host.computeIfAbsent(keyMapping + "$Category", LegacyCarriedCallsOlderHostsTest::named);
        host.computeIfAbsent(list, LegacyCarriedCallsOlderHostsTest::named).methods
                .add(new MethodNode(Opcodes.ACC_PUBLIC, "getY", "()I", null, null));
        List<Call> calls = List.of(new Call(Opcodes.INVOKEVIRTUAL, keyMapping, "matches", "(II)Z"),
                new Call(Opcodes.INVOKEVIRTUAL, keyMapping, "matchesMouse", "(I)Z"),
                new Call(Opcodes.INVOKEVIRTUAL, keyMapping, "getCategory", "()Ljava/lang/String;"),
                new Call(Opcodes.INVOKEVIRTUAL, list, "getTop", "()I"));
        LegacyCarriedCallsOlderHosts.register(transformer, host::get);

        List<String> refs = refs(transformer.transformClass(oldCalls(calls), "test/carried/Keys"));

        assertTrue(refs.contains(KEYS + ".matches(Ljava/lang/Object;II)Z"), refs.toString());
        assertTrue(refs.contains(KEYS + ".matchesMouse(Ljava/lang/Object;I)Z"), refs.toString());
        assertTrue(refs.contains(KEYS + ".categoryName(Ljava/lang/Object;)Ljava/lang/String;"), refs.toString());
        assertTrue(refs.contains(list + ".getY()I"), refs.toString());
        assertTrue(transformer.getSyntheticClasses().containsKey(KEYS), "the key mapping helper must ship with the mod");
    }

    @Test
    @DisplayName("a 1.21.1 client still has the old key checks, so they stay as written")
    void keyMappingKeptBefore1219() {
        RetromodVersion.TARGET_MC_VERSION = "1.21.1";
        Map<String, ClassNode> host = host1211();
        String keyMapping = "net/minecraft/client/KeyMapping";
        host.computeIfAbsent("net/minecraft/client/Minecraft", LegacyCarriedCallsOlderHostsTest::named);
        ClassNode keys = host.computeIfAbsent(keyMapping, LegacyCarriedCallsOlderHostsTest::named);
        keys.methods.add(new MethodNode(Opcodes.ACC_PUBLIC, "matches", "(II)Z", null, null));
        keys.methods.add(new MethodNode(Opcodes.ACC_PUBLIC, "getCategory", "()Ljava/lang/String;", null, null));
        LegacyCarriedCallsOlderHosts.register(transformer, host::get);

        List<String> refs = refs(transformer.transformClass(oldCalls(List.of(new Call(Opcodes.INVOKEVIRTUAL, keyMapping, "matches", "(II)Z"))),
                "test/carried/KeysKept"));

        assertEquals(List.of(keyMapping + ".matches(II)Z"), refs);
    }

    @Test
    @DisplayName("a host that still has a member keeps the mod's call to it")
    void hostMembersAreKept() {
        RetromodVersion.TARGET_MC_VERSION = "1.21.1";
        Map<String, ClassNode> host = host1211();
        for (Call call : OLD_CALLS) {
            host.get(call.owner()).methods.add(new MethodNode(Opcodes.ACC_PUBLIC
                    | (call.opcode() == Opcodes.INVOKESTATIC ? Opcodes.ACC_STATIC : 0), call.name(), call.desc(), null, null));
        }
        LegacyCarriedCallsOlderHosts.register(transformer, host::get);

        List<String> refs = refs(transformer.transformClass(oldCalls(OLD_CALLS), "test/carried/Kept"));

        for (Call call : OLD_CALLS) assertTrue(refs.contains(call.owner() + "." + call.name() + call.desc()), call + " in " + refs);
    }

    @Test
    @DisplayName("a helper method that names what the host lacks is left out, so its call stays as written")
    void unlinkedHelpersAreNotUsed() {
        RetromodVersion.TARGET_MC_VERSION = "1.21.1";
        Map<String, ClassNode> host = host1211();
        host.remove("net/minecraft/world/level/levelgen/structure/templatesystem/LiquidSettings");
        LegacyCarriedCallsOlderHosts.register(transformer, host::get);

        List<String> refs = refs(transformer.transformClass(oldCalls(OLD_CALLS), "test/carried/Unlinked"));

        assertTrue(refs.contains(PLACE_SETTINGS + ".setKeepLiquids(Z)L" + PLACE_SETTINGS + ";"), refs.toString());
        assertTrue(refs.contains(NBT_FILES + ".read(Ljava/io/File;)" + L_TAG), "the other helpers still link: " + refs);
    }

    @Test
    @DisplayName("26.x hosts take the 26.x bridges themselves, so this pass adds nothing there")
    void newerHostsAreLeftToThe26xBridges() {
        RetromodVersion.TARGET_MC_VERSION = "26.3";
        LegacyCarriedCallsOlderHosts.register(transformer, host1211()::get);

        List<String> refs = refs(transformer.transformClass(oldCalls(OLD_CALLS), "test/carried/Newer"));

        for (Call call : OLD_CALLS) assertTrue(refs.contains(call.owner() + "." + call.name() + call.desc()), call + " in " + refs);
    }

    /** The 1.21.1 shape: ResourceLocation ids, every member the helpers name, and the members the renames go to. */
    static Map<String, ClassNode> host1211() {
        Map<String, ClassNode> host = new HashMap<>();
        for (String root : ROOTS) {
            for (String name : RebuiltApiClasses.tree(root)) {
                ClassNode helper = new ClassNode();
                new ClassReader(RebuiltApiClasses.read(name)).accept(new ClassRemapper(helper, RebuiltApiClasses.BEFORE_IDENTIFIER), 0);
                for (MethodNode method : helper.methods) {
                    for (RebuiltHostLinks.Ref ref : RebuiltHostLinks.refs(method)) addRef(host, ref);
                }
            }
        }
        host.remove("net/minecraft/resources/Identifier");
        for (Call call : OLD_CALLS) host.computeIfAbsent(call.owner(), LegacyCarriedCallsOlderHostsTest::named);
        host.computeIfAbsent("net/minecraft/world/entity/Entity", LegacyCarriedCallsOlderHostsTest::named);
        host.get(OPERATION).methods.add(new MethodNode(Opcodes.ACC_PUBLIC, "id", "()I", null, null));
        return host;
    }

    private static void addRef(Map<String, ClassNode> host, RebuiltHostLinks.Ref ref) {
        if (!RebuiltHostLinks.isHost(ref.owner())) return;
        ClassNode node = host.computeIfAbsent(ref.owner(), LegacyCarriedCallsOlderHostsTest::named);
        if (ref.name() == null) return;
        if (ref.itf()) node.access |= Opcodes.ACC_INTERFACE;
        int access = Opcodes.ACC_PUBLIC | (ref.isStatic() ? Opcodes.ACC_STATIC : 0);
        if (ref.field()) {
            node.fields.add(new FieldNode(access, ref.name(), ref.desc(), null, null));
        } else {
            node.methods.add(new MethodNode(access, ref.name(), ref.desc(), null, null));
        }
        Type type = ref.field() ? Type.getType(ref.desc()) : Type.getMethodType(ref.desc());
        List<Type> named = new ArrayList<>(ref.field() ? List.of(type) : List.of(type.getArgumentTypes()));
        if (!ref.field()) named.add(type.getReturnType());
        for (Type each : named) {
            Type element = each.getSort() == Type.ARRAY ? each.getElementType() : each;
            if (element.getSort() == Type.OBJECT && RebuiltHostLinks.isHost(element.getInternalName())) {
                host.computeIfAbsent(element.getInternalName(), LegacyCarriedCallsOlderHostsTest::named);
            }
        }
    }

    private static ClassNode named(String name) {
        ClassNode node = new ClassNode();
        node.name = name;
        return node;
    }

    /** A class whose one method makes each call with default arguments and drops each result. */
    private static byte[] oldCalls(List<Call> calls) {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "test/carried/Old", null, "java/lang/Object", null);
        MethodVisitor mv = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "run", "()V", null, null);
        mv.visitCode();
        for (Call call : calls) {
            boolean constructor = call.name().equals("<init>");
            if (constructor) {
                mv.visitTypeInsn(Opcodes.NEW, call.owner());
                mv.visitInsn(Opcodes.DUP);
            } else if (call.opcode() != Opcodes.INVOKESTATIC) {
                mv.visitInsn(Opcodes.ACONST_NULL);
            }
            for (Type argument : Type.getArgumentTypes(call.desc())) {
                mv.visitInsn(argument.getSort() == Type.OBJECT || argument.getSort() == Type.ARRAY ? Opcodes.ACONST_NULL : Opcodes.ICONST_0);
            }
            mv.visitMethodInsn(call.opcode(), call.owner(), call.name(), call.desc(), call.opcode() == Opcodes.INVOKEINTERFACE);
            Type result = constructor ? Type.getObjectType(call.owner()) : Type.getReturnType(call.desc());
            if (result.getSize() > 0) mv.visitInsn(result.getSize() == 2 ? Opcodes.POP2 : Opcodes.POP);
        }
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static List<String> refs(byte[] bytes) {
        return LegacyLinkGapsBridgeTest.refs(bytes);
    }

    /** The calls one method of a class makes, by owner, name and descriptor. */
    private static List<String> calls(ClassNode node, String method) {
        MethodNode body = node.methods.stream().filter(m -> m.name.equals(method)).findFirst().orElseThrow();
        List<String> calls = new ArrayList<>();
        for (AbstractInsnNode insn : body.instructions) {
            if (insn instanceof MethodInsnNode call) calls.add(call.owner + "." + call.name + call.desc);
        }
        return calls;
    }
}
