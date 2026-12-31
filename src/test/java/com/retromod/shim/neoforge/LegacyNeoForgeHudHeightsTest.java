/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.neoforge;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.RetromodTransformer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static com.retromod.shim.neoforge.LegacyNeoForgeHudHeights.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.objectweb.asm.Opcodes.*;

/** An old NeoForge HUD layer that reads and sets {@code Gui.leftHeight} reaches the heights on the host's {@code Hud}. */
class LegacyNeoForgeHudHeightsTest {

    private static final String MOD = "mod/HudLayer";

    private final RetromodTransformer transformer = RetromodTransformer.getInstance();

    @BeforeEach
    void clean() {
        transformer.clearRedirectsForTesting();
    }

    private final ClassLoader savedHost = ClassResourceInspector.offlineHost();

    @AfterEach
    void restore() {
        transformer.clearRedirectsForTesting();
        ClassResourceInspector.setOfflineHost(savedHost);
    }

    @Test
    @DisplayName("A read and a write of the old Gui fields become calls to the helper, which reach gui.hud")
    void oldFieldsGoThroughTheHud() {
        LegacyNeoForgeHudHeights.register(transformer, host(true));

        ClassNode out = node(transformer.transformClass(modClass(), MOD + ".class"));

        List<String> calls = new ArrayList<>();
        for (AbstractInsnNode insn : method(out, "layer").instructions) {
            if (insn instanceof MethodInsnNode call) calls.add(call.owner + "." + call.name + call.desc);
        }
        assertEquals(List.of(HELPER + ".leftHeight(L" + GUI + ";)I", HELPER + ".setRightHeight(L" + GUI + ";I)V"), calls);
        assertTrue(transformer.getSyntheticClasses().containsKey(HELPER));
    }

    @Test
    @DisplayName("The NeoForge 26.1 to 26.2 shim sends the old Gui fields to the Hud on a host shaped like NeoForge 26.4")
    void shimBridgesTheHeightsOn264(@TempDir Path dir) throws Exception {
        Path jar = dir.resolve("neoforge-client-26.4.jar");
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            for (byte[] bytes : List.of(fakeGui(), fakeHud())) {
                out.putNextEntry(new JarEntry(node(bytes).name + ".class"));
                out.write(bytes);
                out.closeEntry();
            }
        }
        ClassResourceInspector.setOfflineHost(new URLClassLoader(new URL[] {jar.toUri().toURL()}, null));
        new NeoForge_26_1_to_26_2().registerRedirects(transformer);

        ClassNode out = node(transformer.transformClass(modClass(), MOD + ".class"));

        List<String> calls = new ArrayList<>();
        for (AbstractInsnNode insn : method(out, "layer").instructions) {
            if (insn instanceof MethodInsnNode call) calls.add(call.owner + "." + call.name + call.desc);
        }
        assertEquals(List.of(HELPER + ".leftHeight(L" + GUI + ";)I", HELPER + ".setRightHeight(L" + GUI + ";I)V"), calls);
    }

    @Test
    @DisplayName("The helper reads and writes the Hud's fields, and gives 0 while the Hud is not built")
    void helperReachesTheHud() throws Exception {
        ClassLoader loader = new ClassLoader(getClass().getClassLoader()) {
            private final Map<String, byte[]> classes = Map.of(GUI, fakeGui(), HUD, fakeHud(), HELPER, generateHelper());

            @Override
            protected Class<?> findClass(String name) throws ClassNotFoundException {
                byte[] bytes = classes.get(name.replace('.', '/'));
                if (bytes == null) throw new ClassNotFoundException(name);
                return defineClass(name, bytes, 0, bytes.length);
            }
        };
        Class<?> guiClass = loader.loadClass(GUI.replace('/', '.'));
        Class<?> hudClass = loader.loadClass(HUD.replace('/', '.'));
        Class<?> helper = loader.loadClass(HELPER.replace('/', '.'));
        Object gui = guiClass.getConstructor().newInstance();
        Method left = helper.getMethod("leftHeight", guiClass);
        Method setRight = helper.getMethod("setRightHeight", guiClass, int.class);

        assertEquals(0, left.invoke(null, gui), "no Hud yet");
        setRight.invoke(null, gui, 7);

        Object hud = hudClass.getConstructor().newInstance();
        hudClass.getField("leftHeight").setInt(hud, 49);
        guiClass.getField("hud").set(gui, hud);
        assertEquals(49, left.invoke(null, gui));
        setRight.invoke(null, gui, 39);
        assertEquals(39, hudClass.getField("rightHeight").getInt(hud));
    }

    @Test
    @DisplayName("A host whose Gui still has the heights, or that cannot be read, keeps the old fields")
    void otherHostsKeepTheFields() {
        LegacyNeoForgeHudHeights.register(transformer, host(false));
        assertFalse(transformer.getSyntheticClasses().containsKey(HELPER));
        LegacyNeoForgeHudHeights.register(transformer, name -> null);
        assertFalse(transformer.getSyntheticClasses().containsKey(HELPER));
    }

    @Test
    @DisplayName("The real NeoForge clients: 26.1.2 keeps the heights on Gui, 26.4.1 has them on Hud")
    void realNeoForgeClients() throws Exception {
        Path old = Path.of(System.getProperty("user.home"), "Library", "Application Support", "PrismLauncher", "libraries", "net",
                "neoforged", "minecraft-client-patched", "26.1.2.60-beta", "minecraft-client-patched-26.1.2.60-beta.jar");
        Path current = Path.of(System.getProperty("user.home"), "Development", "Minecraft", "RetroMod", ".retromod-work",
                "poc-changedb", "corpus-nf261", "hosts", "minecraft-client-patched-26.4.1.4-beta.jar");
        Assumptions.assumeTrue(Files.isRegularFile(old) && Files.isRegularFile(current), "no NeoForge 26.1.2 or 26.4.1 client jar");
        try (ZipFile oldZip = new ZipFile(old.toFile()); ZipFile currentZip = new ZipFile(current.toFile())) {
            assertFalse(heightsMovedToHud(read(oldZip, GUI), read(oldZip, HUD)), "NeoForge 26.1.2");
            assertTrue(heightsMovedToHud(read(currentZip, GUI), read(currentZip, HUD)), "NeoForge 26.4.1");
        }
    }

    /** {@code static void layer(Gui gui) { int left = gui.leftHeight; gui.rightHeight = left; }} */
    private static byte[] modClass() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V21, ACC_PUBLIC | ACC_SUPER, MOD, null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "layer", "(L" + GUI + ";)V", null, null);
        mv.visitCode();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitVarInsn(ALOAD, 0);
        mv.visitFieldInsn(GETFIELD, GUI, "leftHeight", "I");
        mv.visitFieldInsn(PUTFIELD, GUI, "rightHeight", "I");
        mv.visitInsn(RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** A host whose Gui reaches a Hud, with the heights on the Hud when {@code moved}, else on the Gui. */
    private static Function<String, ClassNode> host(boolean moved) {
        ClassNode gui = new ClassNode();
        gui.name = GUI;
        gui.fields.add(new FieldNode(ACC_PUBLIC | ACC_FINAL, "hud", "L" + HUD + ";", null, null));
        ClassNode hud = new ClassNode();
        hud.name = HUD;
        for (String height : HEIGHTS) (moved ? hud : gui).fields.add(new FieldNode(ACC_PUBLIC, height, "I", null, null));
        return name -> name.equals(GUI) ? gui : name.equals(HUD) ? hud : null;
    }

    private static byte[] fakeGui() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, GUI, null, "java/lang/Object", null);
        cw.visitField(ACC_PUBLIC, "hud", "L" + HUD + ";", null, null).visitEnd();
        emptyConstructor(cw);
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] fakeHud() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, HUD, null, "java/lang/Object", null);
        for (String height : HEIGHTS) cw.visitField(ACC_PUBLIC, height, "I", null, null).visitEnd();
        emptyConstructor(cw);
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static void emptyConstructor(ClassWriter cw) {
        MethodVisitor init = cw.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(ALOAD, 0);
        init.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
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
