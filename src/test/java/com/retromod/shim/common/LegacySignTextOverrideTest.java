/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** A mod's own override of the sign text getters 26.3 removed still runs when its calls go to Retromod's rebuilt getters. */
class LegacySignTextOverrideTest {

    private static final String SIGN = LegacyContentCallsBridge.SIGN;
    private static final String SIGN_TEXT = "net/minecraft/world/level/block/entity/SignText";

    /** The 26.1 sign entity mods compiled against, with the getters they override. */
    private static final Map<String, String> OLD_HOST = Map.of(
            "net/minecraft/world/level/block/entity/SignText.java",
            "package net.minecraft.world.level.block.entity; public class SignText { public final String side;"
                    + " public SignText(String side) { this.side = side; } }",
            "net/minecraft/world/level/block/entity/SignBlockEntity.java",
            "package net.minecraft.world.level.block.entity; public class SignBlockEntity {"
                    + " public SignText getFrontText() { return new SignText(\"front\"); }"
                    + " public SignText getBackText() { return new SignText(\"back\"); }"
                    + " public SignText getText(boolean front) { return front ? getFrontText() : getBackText(); } }");

    /** The 26.4 sign entity: one getter by slot. */
    private static final Map<String, String> NEW_HOST = Map.of(
            "net/minecraft/world/level/block/entity/SignText.java", OLD_HOST.get("net/minecraft/world/level/block/entity/SignText.java"),
            "net/minecraft/world/level/block/entity/SignTextSlot.java",
            "package net.minecraft.world.level.block.entity; public enum SignTextSlot { FRONT, BACK }",
            "net/minecraft/world/level/block/entity/SignBlockEntity.java",
            "package net.minecraft.world.level.block.entity; public class SignBlockEntity {"
                    + " public SignText getText(SignTextSlot slot) { return new SignText(slot == SignTextSlot.FRONT ? \"front\" : \"back\"); } }");

    /** A mod sign whose front text is its own, and a caller that reads any sign's front text. */
    private static final Map<String, String> MOD = Map.of(
            "test/sign/ModSign.java", "package test.sign; import net.minecraft.world.level.block.entity.*;"
                    + " public class ModSign extends SignBlockEntity {"
                    + " @Override public SignText getFrontText() { return new SignText(\"mod\"); }"
                    + " public SignText gameFront() { return super.getFrontText(); } }",
            "test/sign/Reader.java", "package test.sign; import net.minecraft.world.level.block.entity.*;"
                    + " public class Reader { public static SignText front(SignBlockEntity sign) { return sign.getFrontText(); }"
                    + " public static SignText side(SignBlockEntity sign, boolean front) { return sign.getText(front); } }");

    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void reset() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        RetromodTransformer.getInstance().clearRedirectsForTesting();
    }

    @Test
    @DisplayName("a call through the game type runs the mod's override, and the game's sign gets the rebuilt getter")
    void callThroughTheGameTypeRunsTheOverride(@TempDir Path dir) throws Exception {
        Map<String, byte[]> mod = translate(dir);
        Map<String, byte[]> host = BridgeHarness.compile(dir.resolve("new"), NEW_HOST);
        BridgeHarness.Run run = new BridgeHarness.Run(host, mod);
        Class<?> sign = run.loadClass(SIGN.replace('/', '.'));
        Class<?> reader = run.loadClass("test.sign.Reader");
        Object gameSign = sign.getConstructor().newInstance();
        Object modSign = run.loadClass("test.sign.ModSign").getConstructor().newInstance();

        assertEquals("front", side(reader.getMethod("front", sign).invoke(null, gameSign)));
        assertEquals("mod", side(reader.getMethod("front", sign).invoke(null, modSign)),
                "the old game dispatched getFrontText to the mod's override");
        assertEquals("back", side(reader.getMethod("side", sign, boolean.class).invoke(null, modSign, false)),
                "a getter the mod does not override gets the rebuilt one");
        assertEquals("front", side(modSign.getClass().getMethod("gameFront").invoke(modSign)),
                "the override's super call reaches the game's text without running the override again");
    }

    @Test
    @DisplayName("a virtual call links through the dispatch guard; a super call and a pre-Java 7 class call the getter directly")
    void onlyVirtualCallsUseTheGuard(@TempDir Path dir) throws Exception {
        Map<String, byte[]> mod = translate(dir);

        InvokeDynamicInsnNode site = only(InvokeDynamicInsnNode.class, BridgeHarness.method(mod.get("test/sign/Reader"), "front"));
        assertEquals("com/retromod/legacyapi/minecraft/oldshape/OldShapeDispatch", site.bsm.getOwner());
        assertEquals("(L" + SIGN + ";)L" + SIGN_TEXT + ";", site.desc, "the site keeps the old call's shape, receiver first");
        assertEquals(LegacyContentCallsBridge.SIGNS + ".getFrontText", ((Handle) site.bsmArgs[0]).getOwner() + "." + ((Handle) site.bsmArgs[0]).getName());
        assertEquals(List.of(LegacyContentCallsBridge.SIGNS + ".getFrontText(L" + SIGN + ";)L" + SIGN_TEXT + ";"),
                BridgeHarness.calls(mod.get("test/sign/ModSign"), "gameFront"), "a super call has no override to find");

        Map<String, byte[]> old = BridgeHarness.transform("26.4.1", this::register, Map.of("test/sign/OldReader", javaSixReader()));
        assertEquals(List.of(LegacyContentCallsBridge.SIGNS + ".getFrontText(L" + SIGN + ";)L" + SIGN_TEXT + ";"),
                BridgeHarness.calls(old.get("test/sign/OldReader"), "front"), "a class file before Java 7 cannot hold the guard");
    }

    private Map<String, byte[]> translate(Path dir) throws Exception {
        Map<String, byte[]> compiled = BridgeHarness.compile(dir.resolve("old"), concat(OLD_HOST, MOD));
        return BridgeHarness.transform("26.4.1", this::register, BridgeHarness.only(compiled, "test/"));
    }

    // A 26.4 host lacks the old getters.
    private void register(RetromodTransformer t) {
        LegacyContentCallsBridge.register(t, name -> new ClassNode());
    }

    /** {@code static SignText front(SignBlockEntity s) { return s.getFrontText(); }} in a Java 6 class file. */
    private static byte[] javaSixReader() {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V1_6, Opcodes.ACC_PUBLIC, "test/sign/OldReader", null, "java/lang/Object", null);
        MethodVisitor front = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "front",
                "(L" + SIGN + ";)L" + SIGN_TEXT + ";", null, null);
        front.visitCode();
        front.visitVarInsn(Opcodes.ALOAD, 0);
        front.visitMethodInsn(Opcodes.INVOKEVIRTUAL, SIGN, "getFrontText", "()L" + SIGN_TEXT + ";", false);
        front.visitInsn(Opcodes.ARETURN);
        front.visitMaxs(0, 0);
        front.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static Map<String, String> concat(Map<String, String> a, Map<String, String> b) {
        Map<String, String> all = new java.util.HashMap<>(a);
        all.putAll(b);
        return all;
    }

    private static String side(Object signText) throws Exception {
        return (String) signText.getClass().getField("side").get(signText);
    }

    private static <T extends AbstractInsnNode> T only(Class<T> type, org.objectweb.asm.tree.MethodNode method) {
        List<T> found = new java.util.ArrayList<>();
        for (AbstractInsnNode insn : method.instructions) {
            if (type.isInstance(insn)) found.add(type.cast(insn));
        }
        assertEquals(1, found.size(), "expected one " + type.getSimpleName());
        return found.get(0);
    }
}
