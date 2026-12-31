/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static com.retromod.shim.common.LegacyMovedMembers263.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.objectweb.asm.Opcodes.*;

/** A mod built before 26.3 reaches the chat listener, tooltip, tag slot display tag, recipe map and JSON folder reader in their 26.3 forms. */
class LegacyMovedMembers263Test {

    private static final String MOD = "mod/Recipes";
    private static final Path WORK = Path.of(System.getProperty("user.home"), "Development", "Minecraft", "RetroMod", ".retromod-work");

    private final RetromodTransformer transformer = RetromodTransformer.getInstance();
    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @BeforeEach
    void clean() {
        transformer.clearRedirectsForTesting();
    }

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        transformer.clearRedirectsForTesting();
    }

    @Test
    @DisplayName("On a 26.4 host each old call goes to a helper that takes the receiver first, or to the rebuilt recipe map")
    void oldCallsReachTheNewForms() {
        RetromodVersion.TARGET_MC_VERSION = "26.4.1";
        LegacyMovedMembers263.register(transformer, new Members(true, "I", false, true, true, true));

        ClassNode out = node(transformer.transformClass(modClass(), MOD + ".class"));

        assertEquals(List.of(
                HELPER + ".chatListener(L" + MINECRAFT + ";)" + CHAT_LISTENER,
                HELPER + ".tooltip(L" + EXTRACTOR + ";" + OLD_TOOLTIP.substring(1),
                HELPER + ".tag(L" + TAG_DISPLAY + ";)" + TAG_KEY,
                RECIPE_MAPS + ".create" + OLD_CREATE,
                JSON_DIRECTORIES + ".scanDirectory" + SCAN_WITH_LISTER), calls(method(out, "use"), INVOKESTATIC));
        assertTrue(transformer.getSyntheticClasses().containsKey(RECIPE_MAPS), "the rebuilt recipe map is embedded into the mod");
        assertTrue(transformer.getSyntheticClasses().containsKey(JSON_DIRECTORIES), "the rebuilt folder reader is embedded into the mod");
    }

    @Test
    @DisplayName("The tooltip helper passes 26.3's title flag as true and 26.4's title count as 1, before NeoForge's stack")
    void tooltipHelperPassesTheOldGap() {
        assertEquals(List.of(EXTRACTOR + ".tooltip(" + TOOLTIP_ARGS + "Z)V"),
                hostCalls(generateHelper(new Members(false, "Z", false, false, false, false)), "tooltip"));
        ClassNode helper = node(generateHelper(new Members(false, "I", true, false, false, false)));
        List<String> called = new ArrayList<>();
        for (MethodNode method : helper.methods) {
            MethodInsnNode call = onlyHostCall(method);
            called.add(call.owner + "." + call.name + call.desc);
            assertEquals(ICONST_1, ((InsnNode) titleArgument(call)).getOpcode(), method.desc + " passes 1");
        }
        assertEquals(List.of(EXTRACTOR + ".tooltip(" + TOOLTIP_ARGS + "I)V", EXTRACTOR + ".tooltip(" + TOOLTIP_ARGS + "I" + STACK + ")V"),
                called);
    }

    @Test
    @DisplayName("A host that still has the old members, and an offline target before 26.3, keep the mod's calls")
    void oldHostsKeepTheCalls() {
        RetromodVersion.TARGET_MC_VERSION = "26.2";
        assertFalse(chatListenerMoved(null, null));
        assertNull(titleType(null));
        assertFalse(tagDisplayHoldsSet(null));
        assertFalse(recipeMapTakesLookup(null, null));
        assertFalse(lostScanDirectory(null));

        RetromodVersion.TARGET_MC_VERSION = "26.4.1";
        LegacyMovedMembers263.register(transformer, new Members(false, null, false, false, false, false));
        ClassNode out = node(transformer.transformClass(modClass(), MOD + ".class"));
        assertEquals(List.of(RECIPE_MAP + ".create" + OLD_CREATE, JSON_LISTENER + ".scanDirectory" + SCAN_WITH_LISTER),
                calls(method(out, "use"), INVOKESTATIC),
                "only the mod's own static call is there; nothing is redirected");
    }

    @Test
    @DisplayName("The real clients: 26.1.2 has the old members, 26.3 takes a title flag, 26.4.1 a title count, NeoForge 26.4.1 also with the stack")
    void realClients() throws Exception {
        Path old = WORK.resolve("poc-changedb/jars/client-26.1.2.jar");
        Path v263 = WORK.resolve("issuetest/v264/jars/client-26.3.jar");
        Path current = WORK.resolve("poc-changedb/jars/client-26.4.1.jar");
        Path neo = WORK.resolve("poc-changedb/corpus-nf261/hosts/minecraft-client-patched-26.4.1.4-beta.jar");
        for (Path jar : List.of(old, v263, current, neo)) Assumptions.assumeTrue(Files.isRegularFile(jar), "no " + jar);
        try (ZipFile o = new ZipFile(old.toFile()); ZipFile t = new ZipFile(v263.toFile()); ZipFile c = new ZipFile(current.toFile());
                ZipFile n = new ZipFile(neo.toFile())) {
            assertFalse(chatListenerMoved(read(o, MINECRAFT), read(o, GUI)), "26.1.2 Minecraft has getChatListener");
            assertNull(titleType(read(o, EXTRACTOR)), "26.1.2 has the six-argument tooltip");
            assertFalse(tagDisplayHoldsSet(read(o, TAG_DISPLAY)), "26.1.2's tag display holds a tag");
            assertFalse(recipeMapTakesLookup(read(o, RECIPE_MAP), read(o, REFERENCE)), "26.1.2 builds a recipe map from holders");
            assertFalse(lostScanDirectory(read(o, JSON_LISTENER)), "26.1.2 has scanDirectory");
            assertTrue(lostScanDirectory(read(t, JSON_LISTENER)), "26.3 dropped scanDirectory");

            assertEquals("Z", titleType(read(t, EXTRACTOR)), "26.3 takes a title flag");
            assertTrue(chatListenerMoved(read(t, MINECRAFT), read(t, GUI)), "26.3 moved the chat listener to Gui");

            assertTrue(chatListenerMoved(read(c, MINECRAFT), read(c, GUI)));
            assertEquals("I", titleType(read(c, EXTRACTOR)), "26.4.1 takes a title count");
            assertFalse(stackTooltip(read(c, EXTRACTOR)), "vanilla has no tooltip with the stack");
            assertTrue(tagDisplayHoldsSet(read(c, TAG_DISPLAY)));
            assertTrue(recipeMapTakesLookup(read(c, RECIPE_MAP), read(c, REFERENCE)));
            assertTrue(lostScanDirectory(read(c, JSON_LISTENER)));

            assertTrue(stackTooltip(read(n, EXTRACTOR)), "NeoForge 26.4.1 has the stack tooltip with a title count");
        }
    }

    /** One method calling each old member: chat listener, tooltip, tag display tag, recipe map factory and folder reader. */
    private static byte[] modClass() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V21, ACC_PUBLIC | ACC_SUPER, MOD, null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "use",
                "(L" + MINECRAFT + ";L" + EXTRACTOR + ";L" + TAG_DISPLAY + ";Ljava/lang/Iterable;)V", null, null);
        mv.visitCode();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitMethodInsn(INVOKEVIRTUAL, MINECRAFT, "getChatListener", "()" + CHAT_LISTENER, false);
        mv.visitInsn(POP);
        mv.visitVarInsn(ALOAD, 1);
        for (int i = 0; i < 2; i++) mv.visitInsn(ACONST_NULL);
        mv.visitInsn(ICONST_0);
        mv.visitInsn(ICONST_0);
        for (int i = 0; i < 2; i++) mv.visitInsn(ACONST_NULL);
        mv.visitMethodInsn(INVOKEVIRTUAL, EXTRACTOR, "tooltip", OLD_TOOLTIP, false);
        mv.visitVarInsn(ALOAD, 2);
        mv.visitMethodInsn(INVOKEVIRTUAL, TAG_DISPLAY, "tag", "()" + TAG_KEY, false);
        mv.visitInsn(POP);
        mv.visitVarInsn(ALOAD, 3);
        mv.visitMethodInsn(INVOKESTATIC, RECIPE_MAP, "create", OLD_CREATE, false);
        mv.visitInsn(POP);
        for (int i = 0; i < 5; i++) mv.visitInsn(ACONST_NULL);
        mv.visitMethodInsn(INVOKESTATIC, JSON_LISTENER, "scanDirectory", SCAN_WITH_LISTER, false);
        mv.visitInsn(RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static List<String> calls(MethodNode method, int opcode) {
        List<String> calls = new ArrayList<>();
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call && call.getOpcode() == opcode) calls.add(call.owner + "." + call.name + call.desc);
        }
        return calls;
    }

    private static List<String> hostCalls(byte[] helper, String name) {
        List<String> calls = new ArrayList<>();
        for (MethodNode method : node(helper).methods) {
            if (method.name.equals(name)) calls.add(onlyHostCall(method).owner + "." + onlyHostCall(method).name + onlyHostCall(method).desc);
        }
        return calls;
    }

    private static MethodInsnNode onlyHostCall(MethodNode method) {
        List<MethodInsnNode> found = new ArrayList<>();
        for (AbstractInsnNode insn : method.instructions) if (insn instanceof MethodInsnNode call) found.add(call);
        assertEquals(1, found.size(), method.name + method.desc);
        return found.get(0);
    }

    /** The instruction that pushes the title: right before the call, or before the stack load. */
    private static AbstractInsnNode titleArgument(MethodInsnNode call) {
        AbstractInsnNode previous = call.getPrevious();
        return call.desc.endsWith(STACK + ")V") ? previous.getPrevious() : previous;
    }

    private static ClassNode read(ZipFile zip, String name) throws IOException {
        ZipEntry entry = zip.getEntry(name + ".class");
        if (entry == null) return null;
        try (InputStream in = zip.getInputStream(entry)) {
            return node(in.readAllBytes());
        }
    }

    private static ClassNode node(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static MethodNode method(ClassNode node, String name) {
        return node.methods.stream().filter(m -> m.name.equals(name)).findFirst().orElseThrow();
    }
}
