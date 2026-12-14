/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.forge;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.shim.api.forge.ForgeEventApiShim;
import com.retromod.util.McReflect;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** A Forge mod reads Forge's {@code VersionInfo} on NeoForge, whose record renamed two members and lacks two others. */
class ForgeVersionInfoOnNeoForgeTest {

    private static final String FORGE_INFO = "net/minecraftforge/fml/loading/VersionInfo";
    private static final String NEO_INFO = LegacyFmlEnvironmentBridge.VERSION_INFO;
    private static final String STRING = "()Ljava/lang/String;";
    private static final String READER = "test/ForgeVersionReader";
    private static final String HOME = System.getProperty("user.home");
    // NeoForge's FML loader jars found on this machine, by the NeoForge release that ships them.
    private static final Map<String, Path> FML_LOADERS = Map.of(
            "1.21.1", Path.of(HOME, "Library/Application Support/PrismLauncher/libraries/net/neoforged/fancymodloader/loader/4.0.45/loader-4.0.45.jar"),
            "1.21.11", Path.of(HOME, "Development/Minecraft/RetroMod/.retromod-work/issuetest/s7gaps/fedora/sv/hostjars/n2111/loader-10.0.36.jar"),
            "26.1", Path.of(HOME, "Library/Application Support/PrismLauncher/libraries/net/neoforged/fancymodloader/loader/11.0.13/loader-11.0.13.jar"),
            "26.2", Path.of(HOME, "Library/Application Support/PrismLauncher/libraries/net/neoforged/fancymodloader/loader/12.0.0/loader-12.0.0.jar"),
            "26.3", Path.of(HOME, "Development/Minecraft/RetroMod/.retromod-work/issuetest/v264/h263neo/fml-loader-12.0.8.jar"),
            "26.4", Path.of(HOME, "Development/Minecraft/RetroMod/.retromod-work/issuetest/v264/h264neo/fml-loader-13.0.0.jar"));

    private final RetromodTransformer transformer = RetromodTransformer.getInstance();
    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;
    private final boolean savedNeoForge = McReflect.isForceNeoForge();

    @BeforeEach
    void setUp() {
        transformer.clearRedirectsForTesting();
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        McReflect.setForceNeoForge(true);
    }

    @AfterEach
    void tearDown() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        McReflect.setForceNeoForge(savedNeoForge);
        transformer.clearRedirectsForTesting();
    }

    @Test
    @DisplayName("Through the Forge event API shim, every Forge VersionInfo member reaches NeoForge's record or a helper")
    void everyMemberLinksOnNeoForge() {
        new ForgeEventApiShim().registerRedirects(transformer);
        List<String> calls = calls(transformer.transformClass(forgeVersionReader(), READER));

        assertTrue(calls.contains(NEO_INFO + ".neoForgeVersion" + STRING), calls.toString());
        assertTrue(calls.contains(NEO_INFO + ".neoFormVersion" + STRING), "Forge's MCP is NeoForge's NeoForm: " + calls);
        assertTrue(calls.contains(NEO_INFO + ".mcAndNeoFormVersion" + STRING), calls.toString());
        assertTrue(calls.contains(NEO_INFO + ".mcVersion" + STRING), calls.toString());
        String fromInfo = "(L" + NEO_INFO + ";)Ljava/lang/String;";
        assertTrue(calls.contains(LegacyFmlEnvironmentBridge.VERSION_HELPER + ".forgeGroup" + fromInfo), calls.toString());
        assertTrue(calls.contains(LegacyFmlEnvironmentBridge.VERSION_HELPER + ".mcAndForgeVersion" + fromInfo), calls.toString());
        assertTrue(calls.stream().noneMatch(call -> call.contains("net/minecraftforge/")), calls.toString());
        assertTrue(transformer.getSyntheticClasses().containsKey(LegacyFmlEnvironmentBridge.VERSION_HELPER));
    }

    @Test
    @DisplayName("A host record without a NeoForge member keeps the Forge call it would replace")
    void aHostWithoutTheMemberKeepsTheCall() {
        transformer.registerClassRedirect(FORGE_INFO, NEO_INFO);
        ClassNode host = new ClassNode();
        host.name = NEO_INFO;
        host.methods = new ArrayList<>(List.of(method("neoForgeVersion"), method("mcVersion")));
        LegacyFmlEnvironmentBridge.registerVersionInfo(transformer, host);
        List<String> calls = calls(transformer.transformClass(forgeVersionReader(), READER));

        assertTrue(calls.contains(NEO_INFO + ".neoForgeVersion" + STRING), calls.toString());
        assertTrue(calls.contains(NEO_INFO + ".mcpVersion" + STRING), "no neoFormVersion to read: " + calls);
        assertTrue(calls.contains(NEO_INFO + ".mcAndMCPVersion" + STRING), calls.toString());
    }

    @Test
    @DisplayName("The helper answers NeoForge's group and the game and loader versions joined as Forge joined them")
    void theHelperAnswersFromTheRecord() throws Exception {
        ClassLoader loader = new ClassLoader(getClass().getClassLoader()) {
            private final Map<String, byte[]> classes = Map.of(
                    NEO_INFO, versionRecord(), LegacyFmlEnvironmentBridge.VERSION_HELPER,
                    LegacyFmlEnvironmentBridge.generateVersionHelper());

            @Override
            protected Class<?> findClass(String name) throws ClassNotFoundException {
                byte[] bytes = classes.get(name.replace('.', '/'));
                if (bytes == null) throw new ClassNotFoundException(name);
                return defineClass(name, bytes, 0, bytes.length);
            }
        };
        Class<?> record = loader.loadClass(NEO_INFO.replace('/', '.'));
        Object info = record.getConstructor().newInstance();
        Class<?> helper = loader.loadClass(LegacyFmlEnvironmentBridge.VERSION_HELPER.replace('/', '.'));
        assertEquals("26.4-26.4.0.0-beta", helper.getMethod("mcAndForgeVersion", record).invoke(null, info));
        assertEquals("net.neoforged", helper.getMethod("forgeGroup", record).invoke(null, info));
    }

    @Test
    @DisplayName("Every NeoForge FML loader on this machine has the members the redirects and the helper name")
    void theTargetsExistOnEveryCheckedLoader() throws Exception {
        int checked = 0;
        for (Map.Entry<String, Path> loader : FML_LOADERS.entrySet()) {
            if (!Files.isRegularFile(loader.getValue())) continue;
            try (ZipFile jar = new ZipFile(loader.getValue().toFile())) {
                ClassNode record = new ClassNode();
                new ClassReader(jar.getInputStream(jar.getEntry(NEO_INFO + ".class")).readAllBytes())
                        .accept(record, ClassReader.SKIP_CODE);
                List<String> members = record.methods.stream().map(m -> m.name + m.desc).toList();
                for (String target : List.of("neoForgeVersion", "neoFormVersion", "mcAndNeoFormVersion", "mcVersion")) {
                    assertTrue(members.contains(target + STRING), "NeoForge " + loader.getKey() + " lacks " + target);
                }
                checked++;
            }
        }
        assumeTrue(checked > 0, "no NeoForge FML loader jar on this machine");
    }

    // ---- fixtures ----

    /** Reads every member of Forge's version record, as crash reporters and version checks do. */
    private static byte[] forgeVersionReader() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, READER, null, "java/lang/Object", null);
        for (String member : List.of("forgeVersion", "mcVersion", "mcpVersion", "forgeGroup", "mcAndForgeVersion",
                "mcAndMCPVersion")) {
            MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, member,
                    "(L" + FORGE_INFO + ";)Ljava/lang/String;", null, null);
            mv.visitCode();
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, FORGE_INFO, member, STRING, false);
            mv.visitInsn(Opcodes.ARETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** A stand-in of NeoForge's record that answers 26.4's game and loader versions. */
    private static byte[] versionRecord() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, NEO_INFO, null, "java/lang/Object", null);
        MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        for (String[] member : new String[][] {{"mcVersion", "26.4"}, {"neoForgeVersion", "26.4.0.0-beta"}}) {
            MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, member[0], STRING, null, null);
            mv.visitCode();
            mv.visitLdcInsn(member[1]);
            mv.visitInsn(Opcodes.ARETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static MethodNode method(String name) {
        return new MethodNode(Opcodes.ACC_PUBLIC, name, STRING, null, null);
    }

    private static List<String> calls(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        List<String> calls = new ArrayList<>();
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof MethodInsnNode call) calls.add(call.owner + "." + call.name + call.desc);
            }
        }
        return calls;
    }
}
