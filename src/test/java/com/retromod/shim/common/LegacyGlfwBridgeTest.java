/*
 * Retromod: Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.core.VersionShim;
import com.retromod.shim.ShimRegistry;
import com.retromod.shim.fabric.Fabric_26_2_to_26_3;
import com.retromod.shim.forge.Forge_26_2_to_26_3;
import com.retromod.shim.neoforge.NeoForge_26_2_to_26_3;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.util.ArrayList;
import java.util.List;
import java.util.ServiceLoader;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.objectweb.asm.Opcodes.*;

/** Old GLFW key name, scancode and context calls and tinyfd's dialogs reach Retromod's SDL rebuilds only on hosts without them. */
class LegacyGlfwBridgeTest {

    private static final String GLFW = "org/lwjgl/glfw/GLFW";
    private static final String TINYFD = "org/lwjgl/util/tinyfd/TinyFileDialogs";
    private static final String KEYS = LegacyGlfwBridge.KEYS;
    private static final String DIALOGS = LegacyGlfwBridge.DIALOGS;
    private static final String POLY = LegacyKeyCodeAdapter.POLY;
    private static final String TEXT = "Ljava/lang/CharSequence;";
    private static final String NAME_DESC = "(II)Ljava/lang/String;";

    private RetromodTransformer transformer;
    private String previousTarget;

    @BeforeEach
    void setUp() {
        transformer = RetromodTransformer.getInstance();
        transformer.clearRedirectsForTesting();
        previousTarget = RetromodVersion.TARGET_MC_VERSION;
        RetromodVersion.TARGET_MC_VERSION = "26.4.1";
    }

    @AfterEach
    void tearDown() {
        transformer.clearRedirectsForTesting();
        RetromodVersion.TARGET_MC_VERSION = previousTarget;
    }

    @Test
    @DisplayName("every rebuilt GLFW and tinyfd call leaves the libraries 26.3 dropped, on every loader")
    void rebuiltCallsLeaveTheDroppedLibraries() {
        for (VersionShim shim : List.of(new Fabric_26_2_to_26_3(), new NeoForge_26_2_to_26_3(), new Forge_26_2_to_26_3())) {
            transformer.clearRedirectsForTesting();
            shim.registerRedirects(transformer);
            List<String> out = calls(transformer.transformClass(oldClientCalls(), "test/mod/Client"));
            String loader = shim.getShimName();

            assertTrue(out.stream().noneMatch(call -> call.startsWith(GLFW + ".") || call.startsWith(TINYFD + ".")),
                    loader + ": a call into GLFW or tinyfd fails with NoClassDefFoundError on 26.3 and newer: " + out);
            for (String name : List.of("glfwGetKeyName", "glfwGetKeyScancode", "glfwGetCurrentContext")) {
                assertTrue(out.contains(KEYS + "." + name), loader + ": " + name + " must reach the SDL rebuild: " + out);
            }
            for (String name : List.of("tinyfd_openFileDialog", "tinyfd_saveFileDialog", "tinyfd_selectFolderDialog",
                    "tinyfd_messageBox")) {
                assertTrue(out.contains(DIALOGS + "." + name), loader + ": " + name + " must reach the SDL rebuild: " + out);
            }
            assertEquals(2, out.stream().filter(call -> call.equals(DIALOGS + ".tinyfd_messageBox")).count(),
                    loader + ": both LWJGL 3.4's int message box and LWJGL 3.3's boolean one reach the SDL rebuild: " + out);
            assertTrue(transformer.getSyntheticClasses().containsKey(KEYS), loader + ": the key rebuild travels with the mod");
            assertTrue(transformer.getSyntheticClasses().containsKey(DIALOGS), loader + ": the dialog rebuild travels with the mod");
        }
    }

    @Test
    @DisplayName("a host whose LWJGL still ships GLFW or tinyfd keeps its own calls")
    void aHostWithTheLibraryKeepsItsCalls() {
        LegacyGlfwBridge.register(transformer, name -> name.equals(LegacyGlfwBridge.GLFW));
        List<String> out = calls(transformer.transformClass(oldClientCalls(), "test/mod/Client"));
        assertTrue(out.contains(GLFW + ".glfwGetKeyName"), "GLFW is there, so its call stays: " + out);
        assertTrue(out.contains(DIALOGS + ".tinyfd_openFileDialog"), "tinyfd is not, so its call moves: " + out);

        transformer.clearRedirectsForTesting();
        LegacyGlfwBridge.register(transformer, name -> true);
        out = calls(transformer.transformClass(oldClientCalls(), "test/mod/Client"));
        assertTrue(out.stream().noneMatch(call -> call.startsWith(KEYS) || call.startsWith(DIALOGS)), out.toString());
    }

    @ParameterizedTest(name = "{0} on {1}")
    @DisplayName("the shim host gate keeps GLFW and tinyfd on 26.2 and rebuilds them from 26.3, whose LWJGL dropped both")
    @CsvSource({"fabric,26.2,false", "fabric,26.3,true", "fabric,26.4.1,true", "neoforge,26.2,false", "neoforge,26.3,true",
            "neoforge,26.4.1,true", "forge,26.2,false", "forge,26.3,true", "forge,26.4.1,true"})
    void hostGateDecidesTheRebuild(String loader, String host, boolean rebuilt) {
        loadShimsFor(loader, host);
        List<String> out = calls(transformer.transformClass(oldClientCalls(), "test/mod/Client"));

        assertEquals(!rebuilt, out.contains(GLFW + ".glfwGetKeyName"), loader + " " + host + ": " + out);
        assertEquals(!rebuilt, out.contains(TINYFD + ".tinyfd_selectFolderDialog"), out.toString());
        assertEquals(rebuilt, out.contains(KEYS + ".glfwGetKeyName"), out.toString());
        assertEquals(rebuilt, out.contains(DIALOGS + ".tinyfd_selectFolderDialog"), out.toString());
    }

    @Test
    @DisplayName("a literal GLFW key is translated once and named by itself; a runtime key and GLFW_KEY_UNKNOWN are left alone")
    void literalKeysAreTranslatedOnce() {
        Mc26_2To26_3CoreMoves.register(transformer);
        byte[] once = transformer.transformClass(keyLookups(), "test/mod/Keys");
        // GLFW_KEY_W is 87; the host numbers keys differently, so the literal goes through the translation first.
        assertEquals(List.of(KEYS + ".glfwGetKeyName", POLY + ".hostKeyCode", KEYS + ".glfwGetKeyNameOfConstant",
                        POLY + ".hostKeyCode", KEYS + ".glfwGetKeyNameOfConstant", KEYS + ".glfwGetKeyName",
                        KEYS + ".glfwGetKeyScancode", POLY + ".hostKeyCode", KEYS + ".glfwGetKeyScancode"),
                hostCallsIn(once, "lookups"));
        assertArrayEquals(once, LegacyKeyCodeAdapter.apply(once), "a second pass must not translate a translated key again");
    }

    @Test
    @DisplayName("the translation takes each literal key, never the scancode after it")
    void translationTakesTheKey() {
        Mc26_2To26_3CoreMoves.register(transformer);
        MethodNode lookups = method(transformer.transformClass(keyLookups(), "test/mod/Keys"), "lookups");
        int translated = 0;
        for (AbstractInsnNode insn : lookups.instructions) {
            if (insn instanceof MethodInsnNode call && call.name.equals("hostKeyCode")) {
                assertEquals(BIPUSH, call.getPrevious().getOpcode(), "GLFW_KEY_W is what gets translated");
                translated++;
            }
        }
        assertEquals(3, translated, "both literal key names and the literal key scancode are translated");
    }

    /** A client mod's calls into the libraries 26.3 dropped: a key's name and scancode, the current context, and every tinyfd dialog in both LWJGL forms. */
    private static byte[] oldClientCalls() {
        return method("calls", "(II)V", mv -> {
            mv.visitVarInsn(ILOAD, 0);
            mv.visitVarInsn(ILOAD, 1);
            mv.visitMethodInsn(INVOKESTATIC, GLFW, "glfwGetKeyName", NAME_DESC, false);
            mv.visitInsn(POP);
            mv.visitVarInsn(ILOAD, 0);
            mv.visitMethodInsn(INVOKESTATIC, GLFW, "glfwGetKeyScancode", "(I)I", false);
            mv.visitInsn(POP);
            mv.visitMethodInsn(INVOKESTATIC, GLFW, "glfwGetCurrentContext", "()J", false);
            mv.visitInsn(POP2);
            pushTexts(mv, 2);
            mv.visitInsn(ACONST_NULL);
            mv.visitInsn(ACONST_NULL);
            mv.visitInsn(ICONST_0);
            mv.visitMethodInsn(INVOKESTATIC, TINYFD, "tinyfd_openFileDialog",
                    "(" + TEXT + TEXT + "Lorg/lwjgl/PointerBuffer;" + TEXT + "Z)Ljava/lang/String;", false);
            mv.visitInsn(POP);
            pushTexts(mv, 2);
            mv.visitInsn(ACONST_NULL);
            mv.visitInsn(ACONST_NULL);
            mv.visitMethodInsn(INVOKESTATIC, TINYFD, "tinyfd_saveFileDialog",
                    "(" + TEXT + TEXT + "Lorg/lwjgl/PointerBuffer;" + TEXT + ")Ljava/lang/String;", false);
            mv.visitInsn(POP);
            pushTexts(mv, 2);
            mv.visitMethodInsn(INVOKESTATIC, TINYFD, "tinyfd_selectFolderDialog", "(" + TEXT + TEXT + ")Ljava/lang/String;", false);
            mv.visitInsn(POP);
            pushTexts(mv, 4);
            mv.visitInsn(ICONST_1);
            mv.visitMethodInsn(INVOKESTATIC, TINYFD, "tinyfd_messageBox", "(" + TEXT + TEXT + TEXT + TEXT + "I)I", false);
            mv.visitInsn(POP);
            // LWJGL 3.3's form, which mods for 1.20 to 1.21.x call.
            pushTexts(mv, 4);
            mv.visitInsn(ICONST_1);
            mv.visitMethodInsn(INVOKESTATIC, TINYFD, "tinyfd_messageBox", "(" + TEXT + TEXT + TEXT + TEXT + "Z)Z", false);
            mv.visitInsn(POP);
        });
    }

    /** Key lookups with a key read at runtime, with the literal GLFW_KEY_W and with GLFW_KEY_UNKNOWN, the way a keybind screen names keys. */
    private static byte[] keyLookups() {
        return method("lookups", "(II)V", mv -> {
            mv.visitVarInsn(ILOAD, 0);
            mv.visitVarInsn(ILOAD, 1);
            mv.visitMethodInsn(INVOKESTATIC, GLFW, "glfwGetKeyName", NAME_DESC, false);
            mv.visitInsn(POP);
            mv.visitIntInsn(BIPUSH, 87);
            mv.visitInsn(ICONST_0);
            mv.visitMethodInsn(INVOKESTATIC, GLFW, "glfwGetKeyName", NAME_DESC, false);
            mv.visitInsn(POP);
            mv.visitIntInsn(BIPUSH, 87);
            mv.visitVarInsn(ILOAD, 1);
            mv.visitMethodInsn(INVOKESTATIC, GLFW, "glfwGetKeyName", NAME_DESC, false);
            mv.visitInsn(POP);
            mv.visitInsn(ICONST_M1);
            mv.visitVarInsn(ILOAD, 1);
            mv.visitMethodInsn(INVOKESTATIC, GLFW, "glfwGetKeyName", NAME_DESC, false);
            mv.visitInsn(POP);
            mv.visitVarInsn(ILOAD, 0);
            mv.visitMethodInsn(INVOKESTATIC, GLFW, "glfwGetKeyScancode", "(I)I", false);
            mv.visitInsn(POP);
            mv.visitIntInsn(BIPUSH, 87);
            mv.visitMethodInsn(INVOKESTATIC, GLFW, "glfwGetKeyScancode", "(I)I", false);
            mv.visitInsn(POP);
        });
    }

    private static void pushTexts(MethodVisitor mv, int count) {
        for (int i = 0; i < count; i++) mv.visitLdcInsn("text " + i);
    }

    private static byte[] method(String name, String desc, Consumer<MethodVisitor> body) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC, "test/mod/Client", null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, name, desc, null, null);
        mv.visitCode();
        body.accept(mv);
        mv.visitInsn(RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** Register what a host of this version registers, through the same loader filter and host gate the entry points apply. */
    private void loadShimsFor(String loader, String host) {
        RetromodVersion.TARGET_MC_VERSION = host;
        List<String> loaderTypes = switch (loader) {
            case "fabric" -> List.of("fabric", "common");
            case "forge" -> List.of("forge", "common");
            case "neoforge" -> List.of("neoforge", "forge", "common");
            default -> throw new IllegalArgumentException("unknown loader " + loader);
        };
        for (VersionShim shim : ServiceLoader.load(VersionShim.class)) {
            if (!loaderTypes.contains(shim.getModLoaderType())) continue;
            if (ShimRegistry.isAvailableOnHost(shim, host)) shim.registerRedirects(transformer);
        }
    }

    private static List<String> calls(byte[] bytes) {
        List<String> out = new ArrayList<>();
        for (MethodNode m : node(bytes).methods) {
            for (AbstractInsnNode insn : m.instructions) {
                if (insn instanceof MethodInsnNode call) out.add(call.owner + "." + call.name);
            }
        }
        return out;
    }

    /** The calls into the rebuilt key class and the key translation, in order. */
    private static List<String> hostCallsIn(byte[] bytes, String name) {
        List<String> out = new ArrayList<>();
        for (AbstractInsnNode insn : method(bytes, name).instructions) {
            if (insn instanceof MethodInsnNode call && (call.owner.equals(KEYS) || call.owner.equals(POLY))) {
                out.add(call.owner + "." + call.name);
            }
        }
        return out;
    }

    private static MethodNode method(byte[] bytes, String name) {
        return node(bytes).methods.stream().filter(m -> m.name.equals(name)).findFirst().orElseThrow();
    }

    private static ClassNode node(byte[] bytes) {
        ClassNode cn = new ClassNode();
        new ClassReader(bytes).accept(cn, 0);
        return cn;
    }
}
