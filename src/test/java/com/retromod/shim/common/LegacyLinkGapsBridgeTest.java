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
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.retromod.shim.common.LegacyLinkGapsBridge.*;
import static org.junit.jupiter.api.Assertions.*;

/** Single old members reach a helper that links on the host, only where the host lacks them, on 26.x and on a 1.21.1 host. */
class LegacyLinkGapsBridgeTest {

    record Call(int opcode, String owner, String name, String desc) {}

    static final String L_AABB = "L" + AABB + ";";
    static final String MOJANG_SKIN = "()Ljava/lang/String;";
    static final String UTIL = "net/minecraft/util/Util";

    /** Calls 1.20.1 and 1.21.1 mods make that a 26.3 host lacks. */
    static final List<Call> OLD_CALLS = List.of(
            new Call(Opcodes.INVOKESTATIC, VEC3, "fromRGB24", "(I)L" + VEC3 + ";"),
            new Call(Opcodes.INVOKEVIRTUAL, BIOME, "getSkyColor", "()I"),
            new Call(Opcodes.INVOKESTATIC, TNT, "prime", "(" + L_LEVEL + L_POS + ")V"),
            new Call(Opcodes.INVOKEVIRTUAL, DISPLAY, "getBoundingBoxForCulling", "()" + L_AABB),
            new Call(Opcodes.INVOKESTATIC, COMPONENT_ARGUMENT, "textComponent", "()L" + COMPONENT_ARGUMENT + ";"),
            new Call(Opcodes.INVOKESTATIC, PACK, "readPackMetadata", OLD_READ_METADATA),
            new Call(Opcodes.INVOKESTATIC, JIGSAW, "addPieces", OLD_ADD_PIECES),
            new Call(Opcodes.INVOKEVIRTUAL, CLIENT_PLAYER, "getModelName", MOJANG_SKIN),
            new Call(Opcodes.INVOKEVIRTUAL, EXTRACTOR, "extractComponentHoverEffect", HOVER),
            new Call(Opcodes.INVOKESTATIC, RENDER_SYSTEM, "setupGui3DDiffuseLighting", "(Lorg/joml/Vector3f;Lorg/joml/Vector3f;)V"),
            new Call(Opcodes.INVOKEVIRTUAL, BLOCK_ENTITY, "getRenderBoundingBox", "()" + L_AABB),
            new Call(Opcodes.INVOKESTATIC, OPTION, "forOptionEnum", "()L" + OPTION + "$CaptionBasedToString;"),
            new Call(Opcodes.INVOKEVIRTUAL, OPTION, "createButton", OLD_CREATE_BUTTON),
            new Call(Opcodes.INVOKEVIRTUAL, OPTIONS_LIST, "addBig", "(L" + OPTION + ";)I"),
            new Call(Opcodes.INVOKESTATIC, UTIL, "getOrThrow", "(Lcom/mojang/serialization/DataResult;Ljava/util/function/Function;)Ljava/lang/Object;"));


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
    @DisplayName("on a 26.3 host each old call reaches the helper that answers it through its replacement")
    void everyCallIsBridgedOn263() {
        RetromodVersion.TARGET_MC_VERSION = "26.3";
        LegacyLinkGapsBridge.register(transformer, linkedHost()::get);

        List<String> refs = refs(transformer.transformClass(oldCalls(OLD_CALLS), "test/gaps/Old"));

        assertTrue(refs.contains(WORLD + ".fromRGB24(I)L" + VEC3 + ";"), refs.toString());
        assertTrue(refs.contains(WORLD + ".getSkyColor(L" + BIOME + ";)I"), refs.toString());
        assertTrue(refs.contains(WORLD + ".prime(" + L_LEVEL + L_POS + ")V"), refs.toString());
        assertTrue(refs.contains(WORLD + ".getBoundingBoxForCulling(L" + DISPLAY + ";)" + L_AABB), refs.toString());
        assertTrue(refs.contains(WORLD + ".textComponent()L" + COMPONENT_ARGUMENT + ";"), refs.toString());
        assertTrue(refs.contains(WORLD + ".readPackMetadata" + OLD_READ_METADATA), refs.toString());
        assertTrue(refs.contains(WORLD + ".addPieces" + OLD_ADD_PIECES), refs.toString());
        assertTrue(refs.contains(CLIENT + ".getModelName(L" + CLIENT_PLAYER + ";)Ljava/lang/String;"), refs.toString());
        assertTrue(refs.contains(CLIENT + ".extractComponentHoverEffect(L" + EXTRACTOR + ";" + HOVER.substring(1)), refs.toString());
        assertTrue(refs.contains(CLIENT + ".setupGui3DDiffuseLighting(Lorg/joml/Vector3f;Lorg/joml/Vector3f;)V"), refs.toString());
        assertTrue(refs.contains(RENDER_BOUNDS + ".getRenderBoundingBox(L" + BLOCK_ENTITY + ";)" + L_AABB), refs.toString());
        assertTrue(refs.contains(OPTION_CALLS + ".forOptionEnum()L" + OPTION + "$CaptionBasedToString;"), refs.toString());
        assertTrue(refs.contains(OPTION_CALLS + ".createButton(L" + OPTION + ";" + OLD_CREATE_BUTTON.substring(1)), refs.toString());
        assertTrue(refs.contains(OPTION_CALLS + ".addBig(L" + OPTIONS_LIST + ";L" + OPTION + ";)I"), refs.toString());
        assertTrue(refs.contains(WORLD + ".getOrThrow(Lcom/mojang/serialization/DataResult;Ljava/util/function/Function;)Ljava/lang/Object;"),
                refs.toString());
        for (String helper : ROOTS) assertTrue(transformer.getSyntheticClasses().containsKey(helper), helper + " must ship with the mod");
    }

    @Test
    @DisplayName("Decocraft 3.0.9's camera partial tick, identity transformation and file-named saved data type reach their 26.x forms (#448)")
    void cameraTickAndSavedDataType() {
        RetromodVersion.TARGET_MC_VERSION = "26.1.2";
        transformer.setModSourceVersion("1.21.11");
        Map<String, ClassNode> host = linkedHost();
        host.computeIfAbsent(CAMERA, LegacyLinkGapsBridgeTest::named);
        LegacyLinkGapsBridge.register(transformer, host::get);
        String oldType = "(Ljava/lang/String;Ljava/util/function/Supplier;Lcom/mojang/serialization/Codec;"
                + "Lnet/minecraft/util/datafix/DataFixTypes;)";
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "test/gaps/Underlays", null, "java/lang/Object", null);
        MethodVisitor mv = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "run", "(L" + CAMERA + ";)V", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, CAMERA, "getPartialTickTime", "()F", false);
        mv.visitInsn(Opcodes.POP);
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, "com/mojang/math/Transformation", "identity", "()Lcom/mojang/math/Transformation;", false);
        mv.visitInsn(Opcodes.POP);
        mv.visitTypeInsn(Opcodes.NEW, SAVED_DATA_TYPE);
        mv.visitInsn(Opcodes.DUP);
        mv.visitLdcInsn("decocraft_underlays");
        for (int i = 0; i < 3; i++) mv.visitInsn(Opcodes.ACONST_NULL);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, SAVED_DATA_TYPE, "<init>", oldType + "V", false);
        mv.visitInsn(Opcodes.POP);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        writer.visitEnd();

        List<String> refs = refs(transformer.transformClass(writer.toByteArray(), "test/gaps/Underlays"));

        assertTrue(refs.contains(CLIENT + ".getPartialTickTime(L" + CAMERA + ";)F"), refs.toString());
        assertTrue(refs.contains(WORLD + ".identity()Lcom/mojang/math/Transformation;"), refs.toString());
        assertTrue(refs.contains(WORLD + ".savedDataType" + oldType + "L" + SAVED_DATA_TYPE + ";"),
                "the old type took the file name, which 26.1 takes as an id: " + refs);
    }

    @Test
    @DisplayName("a block entity's own render box override that calls super takes the renderer's box, not the override again")
    void renderBoxSuperCallSkipsTheOverride() {
        RetromodVersion.TARGET_MC_VERSION = "26.3";
        LegacyLinkGapsBridge.register(transformer, linkedHost()::get);
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "test/gaps/WideBlockEntity", null, BLOCK_ENTITY, null);
        // return super.getRenderBoundingBox(), as the usual Forge override that inflates the box does.
        MethodVisitor mv = writer.visitMethod(Opcodes.ACC_PUBLIC, "getRenderBoundingBox", "()" + L_AABB, null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, BLOCK_ENTITY, "getRenderBoundingBox", "()" + L_AABB, false);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        writer.visitEnd();

        List<String> refs = refs(transformer.transformClass(writer.toByteArray(), "test/gaps/WideBlockEntity"));

        assertEquals(List.of(RENDER_BOUNDS + ".superRenderBoundingBox(L" + BLOCK_ENTITY + ";)" + L_AABB), refs,
                "a super call that reached the helper would run this override again until the stack overflows");
        ClassNode helper = node(transformer.getSyntheticClasses().get(RENDER_BOUNDS));
        assertTrue(helper.methods.stream().anyMatch(m -> m.name.equals("superRenderBoundingBox")), "the super variant must ship with the mod");
    }

    @Test
    @DisplayName("on 1.21.11 and 26.1, whose game renderer names its lighting getLighting(), the GUI 3D lighting call takes that form")
    void guiLightingBefore262() {
        RetromodVersion.TARGET_MC_VERSION = "26.1";
        Map<String, ClassNode> host = linkedHost();
        host.get("net/minecraft/client/renderer/GameRenderer").methods.removeIf(m -> m.name.equals("lighting"));
        LegacyLinkGapsBridge.register(transformer, host::get);
        List<Call> lighting = List.of(new Call(Opcodes.INVOKESTATIC, RENDER_SYSTEM, "setupGui3DDiffuseLighting",
                "(Lorg/joml/Vector3f;Lorg/joml/Vector3f;)V"));

        List<String> refs = refs(transformer.transformClass(oldCalls(lighting), "test/gaps/Lighting"));

        assertEquals(List.of(LIGHTING_BEFORE_262 + ".setupGui3DDiffuseLighting(Lorg/joml/Vector3f;Lorg/joml/Vector3f;)V"), refs);
    }

    @Test
    @DisplayName("Forge's hovered slot and reverse tag reads take NeoForge's own getters, and the empty contents its plain text form")
    void renamesTakeTheHostMembers() {
        RetromodVersion.TARGET_MC_VERSION = "26.3";
        Map<String, ClassNode> host = linkedHost();
        method(host, CONTAINER_SCREEN, "getHoveredSlot", SLOT, false);
        method(host, HOLDER, "tags", "()Ljava/util/stream/Stream;", false);
        host.computeIfAbsent(CONTENTS, LegacyLinkGapsBridgeTest::named);
        host.computeIfAbsent(PLAIN_CONTENTS, LegacyLinkGapsBridgeTest::named).fields
                .add(new FieldNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "EMPTY", "L" + PLAIN_CONTENTS + ";", null, null));
        LegacyLinkGapsBridge.register(transformer, host::get);
        List<Call> calls = List.of(new Call(Opcodes.INVOKEVIRTUAL, CONTAINER_SCREEN, "getSlotUnderMouse", SLOT),
                new Call(Opcodes.INVOKEINTERFACE, HOLDER, "getTagKeys", "()Ljava/util/stream/Stream;"));

        byte[] transformed = transformer.transformClass(oldCalls(calls, true), "test/gaps/Renamed");

        List<String> refs = refs(transformed);
        assertTrue(refs.contains(CONTAINER_SCREEN + ".getHoveredSlot" + SLOT), refs.toString());
        assertTrue(refs.contains(HOLDER + ".tags()Ljava/util/stream/Stream;"), refs.toString());
        assertTrue(fields(transformed).contains(PLAIN_CONTENTS + ".EMPTY"), fields(transformed).toString());
    }

    @Test
    @DisplayName("a mod's own enum of option values implements the rebuilt OptionEnum where the host removed it, and shuffles take any list")
    void optionEnumIsRebuilt() {
        RetromodVersion.TARGET_MC_VERSION = "26.3";
        Map<String, ClassNode> host = linkedHost();
        method(host, UTIL, "shuffle", "(Ljava/util/List;Lnet/minecraft/util/RandomSource;)V", true);
        LegacyLinkGapsBridge.register(transformer, host::get);
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_ENUM, "test/gaps/Mode", null, "java/lang/Enum",
                new String[] {OLD_OPTION_ENUM});
        writer.visitEnd();
        List<Call> shuffle = List.of(new Call(Opcodes.INVOKESTATIC, UTIL, "shuffle",
                "(Lit/unimi/dsi/fastutil/objects/ObjectArrayList;Lnet/minecraft/util/RandomSource;)V"));

        ClassNode mode = node(transformer.transformClass(writer.toByteArray(), "test/gaps/Mode"));
        List<String> refs = refs(transformer.transformClass(oldCalls(shuffle), "test/gaps/Shuffle"));

        assertEquals(List.of(OPTION_ENUM), mode.interfaces);
        assertTrue(transformer.getSyntheticClasses().containsKey(OPTION_ENUM), "the rebuilt interface must ship with the mod");
        assertTrue(refs.contains(UTIL + ".shuffle(Ljava/util/List;Lnet/minecraft/util/RandomSource;)V"), refs.toString());
    }

    /** Decocraft's bed, record player and decomposer calls, which the server thread reaches (#448). */
    static final List<Call> BED_AND_ITEM_CALLS = List.of(
            new Call(Opcodes.INVOKEVIRTUAL, DIMENSION_TYPE, "bedWorks", "()Z"),
            new Call(Opcodes.INVOKEVIRTUAL, PLAYER, "startSleepInBed", "(" + L_POS + ")Lcom/mojang/datafixers/util/Either;"),
            new Call(Opcodes.INVOKEVIRTUAL, BED_RULE, "explodes", "()Z"),
            new Call(Opcodes.INVOKEVIRTUAL, "net/minecraft/world/entity/LivingEntity", "startSleeping", "(" + L_POS + ")V"),
            new Call(Opcodes.INVOKESTATIC, SLEEP_PROBLEM, "values", "()[L" + SLEEP_PROBLEM + ";"),
            new Call(Opcodes.INVOKEVIRTUAL, SLEEP_PROBLEM, "ordinal", "()I"),
            new Call(Opcodes.INVOKESTATIC, JUKEBOX_SONG, "fromStack",
                    "(Lnet/minecraft/core/HolderLookup$Provider;L" + ITEM_STACK + ";)Ljava/util/Optional;"),
            new Call(Opcodes.INVOKEVIRTUAL, ITEM, "getCraftingRemainder", "()L" + ITEM_STACK + ";"));

    @Test
    @DisplayName("on 26.3 old bed, sleep problem, record and remainder calls reach the bed rule, the record's own song and the remainder template")
    void bedsRecordsAndRemaindersOn263() {
        RetromodVersion.TARGET_MC_VERSION = "26.3";
        Map<String, ClassNode> host = linkedHost();
        for (Call call : BED_AND_ITEM_CALLS) host.computeIfAbsent(call.owner(), LegacyLinkGapsBridgeTest::named);
        LegacyLinkGapsBridge.register(transformer, host::get);

        byte[] out = transformer.transformClass(oldCalls(BED_AND_ITEM_CALLS), "test/gaps/Beds");
        List<String> refs = refs(out);

        assertTrue(refs.contains(BEDS + ".bedWorks(L" + DIMENSION_TYPE + ";)Z"), refs.toString());
        assertTrue(refs.contains(BEDS + ".startSleepInBed(L" + PLAYER + ";" + L_POS + ")Lcom/mojang/datafixers/util/Either;"), refs.toString());
        assertTrue(refs.contains(BEDS + ".explodes(L" + BED_RULE + ";)Z"), refs.toString());
        assertTrue(refs.contains(BEDS + ".startSleeping(Lnet/minecraft/world/entity/LivingEntity;" + L_POS + ")V"), refs.toString());
        assertTrue(refs.contains(SLEEP_PROBLEMS + ".values()[L" + SLEEP_PROBLEM + ";"), "an old switch map asks for the enum's values: " + refs);
        assertTrue(refs.contains(SLEEP_PROBLEMS + ".ordinal(L" + SLEEP_PROBLEM + ";)I"), refs.toString());
        assertTrue(refs.contains(WORLD + ".fromStack(Lnet/minecraft/core/HolderLookup$Provider;L" + ITEM_STACK + ";)Ljava/util/Optional;"),
                refs.toString());
        assertTrue(refs.contains(WORLD + ".getCraftingRemainder(L" + ITEM + ";)L" + ITEM_STACK + ";"), refs.toString());
        byte[] reads = transformer.transformClass(fieldReader(SLEEP_PROBLEM, "NOT_POSSIBLE_NOW", "L" + SLEEP_PROBLEM + ";"), "test/gaps/Reads");
        assertTrue(fields(reads).contains(SLEEP_PROBLEMS + ".NOT_POSSIBLE_NOW"), "the record dropped the constant: " + fields(reads));
    }

    @Test
    @DisplayName("on 26.1 the one-argument sleep and the exploding rule are the host's own, so only the older calls change")
    void bedCallsThe261HostKeepsStay() {
        RetromodVersion.TARGET_MC_VERSION = "26.1.2";
        Map<String, ClassNode> host = linkedHost();
        for (Call call : BED_AND_ITEM_CALLS) host.computeIfAbsent(call.owner(), LegacyLinkGapsBridgeTest::named);
        method(host, PLAYER, "startSleepInBed", "(" + L_POS + ")Lcom/mojang/datafixers/util/Either;", false);
        method(host, BED_RULE, "explodes", "()Z", false);
        method(host, "net/minecraft/world/entity/LivingEntity", "startSleeping", "(" + L_POS + ")V", false);
        LegacyLinkGapsBridge.register(transformer, host::get);

        List<String> refs = refs(transformer.transformClass(oldCalls(BED_AND_ITEM_CALLS), "test/gaps/Beds261"));

        assertTrue(refs.contains(PLAYER + ".startSleepInBed(" + L_POS + ")Lcom/mojang/datafixers/util/Either;"), refs.toString());
        assertTrue(refs.contains(BED_RULE + ".explodes()Z"), refs.toString());
        assertTrue(refs.contains("net/minecraft/world/entity/LivingEntity.startSleeping(" + L_POS + ")V"), refs.toString());
        assertTrue(refs.contains(BEDS + ".bedWorks(L" + DIMENSION_TYPE + ";)Z"), refs.toString());
    }

    @Test
    @DisplayName("a container screen's tooltip call named on its own class reaches 26.1's extractTooltip")
    void containerScreenTooltipOnItsOwnClass() {
        // Decocraft's storage and decomposer screens call renderTooltip on themselves (#448).
        RetromodVersion.TARGET_MC_VERSION = "26.1.2";
        Map<String, ClassNode> host = linkedHost();
        String tooltip = "(L" + EXTRACTOR + ";II)V";
        method(host, CONTAINER_SCREEN, "extractTooltip", tooltip, false);
        LegacyLinkGapsBridge.register(transformer, host::get);
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "test/gaps/StorageScreen", null, CONTAINER_SCREEN, null);
        MethodVisitor mv = writer.visitMethod(Opcodes.ACC_PUBLIC, "draw", "(L" + EXTRACTOR + ";)V", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitInsn(Opcodes.ICONST_0);
        mv.visitInsn(Opcodes.ICONST_0);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "test/gaps/StorageScreen", "renderTooltip", tooltip, false);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        writer.visitEnd();
        byte[] screen = writer.toByteArray();

        List<String> refs;
        try (var jar = transformer.pushJarClassBytesProvider(Map.of("test/gaps/StorageScreen", screen)::get)) {
            refs = refs(transformer.transformClass(screen, "test/gaps/StorageScreen"));
        }

        assertTrue(refs.stream().anyMatch(ref -> ref.endsWith(".extractTooltip" + tooltip)), refs.toString());
    }

    /** A class whose one method reads one static field and drops it. */
    private static byte[] fieldReader(String owner, String name, String desc) {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "test/gaps/Reads", null, "java/lang/Object", null);
        MethodVisitor mv = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "run", "()V", null, null);
        mv.visitCode();
        mv.visitFieldInsn(Opcodes.GETSTATIC, owner, name, desc);
        mv.visitInsn(Opcodes.POP);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    @Test
    @DisplayName("a host that still has a member keeps the mod's call to it")
    void hostMembersAreKept() {
        RetromodVersion.TARGET_MC_VERSION = "26.3";
        Map<String, ClassNode> host = linkedHost();
        for (Call call : OLD_CALLS) method(host, call.owner(), call.name(), call.desc(), call.opcode() == Opcodes.INVOKESTATIC);
        LegacyLinkGapsBridge.register(transformer, host::get);

        List<String> refs = refs(transformer.transformClass(oldCalls(OLD_CALLS), "test/gaps/Kept"));

        for (Call call : OLD_CALLS) assertTrue(refs.contains(call.owner() + "." + call.name() + call.desc()), call + " in " + refs);
    }

    @Test
    @DisplayName("on a 1.21.1 host without the 26.x replacements the helpers are cut and the calls stay as written")
    void helpersThatDoNotLinkAreLeftOut() {
        RetromodVersion.TARGET_MC_VERSION = "1.21.1";
        Map<String, ClassNode> host = linkedHost();
        for (String missing : List.of("net/minecraft/world/attribute/EnvironmentAttributes",
                "net/minecraft/world/level/levelgen/structure/structures/JigsawStructure$MaxDistance",
                "net/minecraft/client/gui/GuiGraphicsExtractor", "com/mojang/blaze3d/platform/Lighting")) {
            host.remove(missing);
        }
        LegacyLinkGapsBridge.register(transformer, host::get);

        List<String> refs = refs(transformer.transformClass(oldCalls(OLD_CALLS), "test/gaps/Older"));

        assertTrue(refs.contains(BIOME + ".getSkyColor()I"), refs.toString());
        assertTrue(refs.contains(JIGSAW + ".addPieces" + OLD_ADD_PIECES), refs.toString());
        assertTrue(refs.contains(RENDER_SYSTEM + ".setupGui3DDiffuseLighting(Lorg/joml/Vector3f;Lorg/joml/Vector3f;)V"), refs.toString());
        // The rest still link there.
        assertTrue(refs.contains(WORLD + ".fromRGB24(I)L" + VEC3 + ";"), refs.toString());
        ClassNode world = node(transformer.getSyntheticClasses().get(WORLD));
        assertFalse(world.methods.stream().anyMatch(m -> m.name.equals("getSkyColor")), "the embedded copy must not name what the host lacks");
    }

    @Test
    @DisplayName("with no game classes to read nothing registers, so an offline transform without a host keeps every call")
    void noHostNoBridges() {
        RetromodVersion.TARGET_MC_VERSION = "26.3";
        LegacyLinkGapsBridge.register(transformer, name -> null);

        List<String> refs = refs(transformer.transformClass(oldCalls(OLD_CALLS), "test/gaps/Offline"));

        for (Call call : OLD_CALLS) assertTrue(refs.contains(call.owner() + "." + call.name() + call.desc()), call + " in " + refs);
    }

    /** A host holding every class and member the helpers name, so each helper links whole. */
    static Map<String, ClassNode> linkedHost() {
        Map<String, ClassNode> host = new HashMap<>();
        for (String root : ROOTS) {
            for (String name : RebuiltApiClasses.tree(root)) {
                ClassNode helper = node(RebuiltApiClasses.read(name));
                List<RebuiltHostLinks.Ref> refs = new ArrayList<>();
                for (MethodNode method : helper.methods) refs.addAll(RebuiltHostLinks.refs(method));
                for (RebuiltHostLinks.Ref ref : refs) addRef(host, ref);
            }
        }
        // Every class an old call names, without the old member.
        for (Call call : OLD_CALLS) host.computeIfAbsent(call.owner(), LegacyLinkGapsBridgeTest::named);
        for (String type : List.of(LegacyLinkGapsBridge.ENTITY, "net/minecraft/client/Minecraft", CONTAINER_SCREEN, HOLDER, UTIL)) {
            host.computeIfAbsent(type, LegacyLinkGapsBridgeTest::named);
        }
        return host;
    }

    private static void addRef(Map<String, ClassNode> host, RebuiltHostLinks.Ref ref) {
        if (!RebuiltHostLinks.isHost(ref.owner())) return;
        ClassNode node = host.computeIfAbsent(ref.owner(), LegacyLinkGapsBridgeTest::named);
        if (ref.name() == null) return;
        if (ref.itf()) node.access |= Opcodes.ACC_INTERFACE;
        int access = Opcodes.ACC_PUBLIC | (ref.isStatic() ? Opcodes.ACC_STATIC : 0);
        if (ref.field()) {
            node.fields.add(new FieldNode(access, ref.name(), ref.desc(), null, null));
        } else {
            node.methods.add(new MethodNode(access, ref.name(), ref.desc(), null, null));
        }
        // A member's descriptor types are classes the host has too.
        Type type = ref.field() ? Type.getType(ref.desc()) : Type.getMethodType(ref.desc());
        List<Type> named = new ArrayList<>(ref.field() ? List.of(type) : List.of(type.getArgumentTypes()));
        if (!ref.field()) named.add(type.getReturnType());
        for (Type each : named) {
            Type element = each.getSort() == Type.ARRAY ? each.getElementType() : each;
            if (element.getSort() == Type.OBJECT && RebuiltHostLinks.isHost(element.getInternalName())) {
                host.computeIfAbsent(element.getInternalName(), LegacyLinkGapsBridgeTest::named);
            }
        }
    }

    private static void method(Map<String, ClassNode> host, String owner, String name, String desc, boolean isStatic) {
        host.computeIfAbsent(owner, LegacyLinkGapsBridgeTest::named).methods
                .add(new MethodNode(Opcodes.ACC_PUBLIC | (isStatic ? Opcodes.ACC_STATIC : 0), name, desc, null, null));
    }

    private static ClassNode named(String name) {
        ClassNode node = new ClassNode();
        node.name = name;
        return node;
    }

    private static byte[] oldCalls(List<Call> calls) {
        return oldCalls(calls, false);
    }

    /** A class whose one method makes each call with default arguments and drops each result, and reads the empty contents. */
    private static byte[] oldCalls(List<Call> calls, boolean readEmptyContents) {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "test/gaps/Old", null, "java/lang/Object", null);
        MethodVisitor mv = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "run", "()V", null, null);
        mv.visitCode();
        for (Call call : calls) {
            if (call.opcode() != Opcodes.INVOKESTATIC) mv.visitInsn(Opcodes.ACONST_NULL);
            for (Type argument : Type.getArgumentTypes(call.desc())) pushDefault(mv, argument);
            mv.visitMethodInsn(call.opcode(), call.owner(), call.name(), call.desc(), call.opcode() == Opcodes.INVOKEINTERFACE);
            Type result = Type.getReturnType(call.desc());
            if (result.getSize() > 0) mv.visitInsn(result.getSize() == 2 ? Opcodes.POP2 : Opcodes.POP);
        }
        if (readEmptyContents) {
            mv.visitFieldInsn(Opcodes.GETSTATIC, CONTENTS, "EMPTY", "L" + CONTENTS + ";");
            mv.visitInsn(Opcodes.POP);
        }
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static void pushDefault(MethodVisitor mv, Type type) {
        switch (type.getSort()) {
            case Type.BOOLEAN, Type.BYTE, Type.CHAR, Type.SHORT, Type.INT -> mv.visitInsn(Opcodes.ICONST_0);
            case Type.FLOAT -> mv.visitInsn(Opcodes.FCONST_0);
            case Type.LONG -> mv.visitInsn(Opcodes.LCONST_0);
            case Type.DOUBLE -> mv.visitInsn(Opcodes.DCONST_0);
            default -> mv.visitInsn(Opcodes.ACONST_NULL);
        }
    }

    static ClassNode node(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    static List<String> refs(byte[] bytes) {
        List<String> refs = new ArrayList<>();
        for (MethodNode method : node(bytes).methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof MethodInsnNode call) refs.add(call.owner + "." + call.name + call.desc);
            }
        }
        return refs;
    }

    static List<String> fields(byte[] bytes) {
        List<String> fields = new ArrayList<>();
        for (MethodNode method : node(bytes).methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof FieldInsnNode field) fields.add(field.owner + "." + field.name);
            }
        }
        return fields;
    }
}
