/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.fabric;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.polyfill.fabric.FabricRegistryPolyfill;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Decocraft 3.0.7 and 3.0.9 build their seat type with FabricEntityTypeBuilder. Fabric API 26.1 still ships the class,
 * its living and mob forms included, but not the nameless build() they call, and it is no FabricEntityType.Builder,
 * whose create is on an interface (#448). Fabric API 26.2 dropped the class.
 */
class FabricEntityTypeBuilder261Test {

    private static final String OLD = LegacyFabricEntityTypeBuilderBridge.OLD;
    private static final String VANILLA = LegacyFabricEntityTypeBuilderBridge.BUILDER;

    private String savedTarget;
    private RetromodTransformer transformer;

    @BeforeEach
    void setUp() {
        savedTarget = RetromodVersion.TARGET_MC_VERSION;
        transformer = RetromodTransformer.getInstance();
        transformer.clearRedirectsForTesting();
    }

    @AfterEach
    void reset() {
        ClassResourceInspector.setOfflineHost(null);
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        transformer.clearRedirectsForTesting();
    }

    @Test
    @DisplayName("on 26.1, whose old builder only builds from a key, the builder stays and only build() and spawnGroup change")
    void builderWithoutNamelessBuildKeepsTheHostClass() {
        RetromodVersion.TARGET_MC_VERSION = "26.1.2";
        ClassResourceInspector.setOfflineHost(hostWithBuilder(false));

        registerLikeTheGame();

        assertNull(transformer.getClassRedirects().get(OLD),
                "Fabric API 26.1 still has createLiving, createMob and their builders, which the vanilla builder lacks");
        MethodNode make = method(transformer.transformClass(livingBuild(), "test/Kiwi"), "make");
        List<String> calls = calls(make);
        assertEquals(List.of(OLD + ".createLiving", OLD + "$Living.mobCategory",
                "com/retromod/polyfill/minecraft/RetroEntityTypeBuild.buildOfficial"), calls,
                "the nameless build() must go to the bridge, which builds under the registered id");
    }

    @ParameterizedTest(name = "a mod built for {0}")
    @ValueSource(strings = {"1.21.11", "26.1"})
    @DisplayName("where Fabric API dropped the builder, every mod's calls take the vanilla builder, one built for 26.1 too")
    void missingBuilderTakesTheVanillaRoute(String source) {
        RetromodVersion.TARGET_MC_VERSION = "26.3";
        // A 26.1 mod names the builder its Fabric API still shipped, which 26.2 removed.
        transformer.setModSourceVersion(source);
        try {
            registerLikeTheGame();

            assertEquals(VANILLA, transformer.getClassRedirects().get(OLD));
            assertTrue(transformer.getSyntheticClasses().containsKey(LegacyFabricEntityTypeBuilderBridge.HELPER));
            List<String> calls = calls(method(transformer.transformClass(createAndBuild(), "test/Seat"), "make"));
            assertEquals(List.of(LegacyFabricEntityTypeBuilderBridge.HELPER + ".create", VANILLA + ".build"), calls,
                    "no call may stay on the builder 26.3 does not have");
        } finally {
            transformer.setModSourceVersion(null);
        }
    }

    @Test
    @DisplayName("a 26.x host whose old builder still has the nameless build() keeps it as it is")
    void builderWithNamelessBuildIsKept() {
        RetromodVersion.TARGET_MC_VERSION = "26.1.2";
        ClassResourceInspector.setOfflineHost(hostWithBuilder(true));

        registerLikeTheGame();

        assertNull(transformer.getClassRedirects().get(OLD));
    }

    @Test
    @DisplayName("a host before 26.1 keeps its old builder, since the vanilla route uses 26.x names")
    void olderHostKeepsItsBuilder() {
        RetromodVersion.TARGET_MC_VERSION = "1.21.11";
        ClassResourceInspector.setOfflineHost(hostWithBuilder(false));

        new FabricRegistryPolyfill().registerPolyfills(transformer);

        assertNull(transformer.getClassRedirects().get(OLD));
    }

    /** {@code FabricEntityTypeBuilder.create(category, factory).build(key)}, as a 26.1 mod writes it. */
    private static byte[] createAndBuild() {
        String category = "Lnet/minecraft/world/entity/MobCategory;";
        String factory = "Lnet/minecraft/world/entity/EntityType$EntityFactory;";
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "test/Seat", null, "java/lang/Object", null);
        org.objectweb.asm.MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "make",
                "()Lnet/minecraft/world/entity/EntityType;", null, null);
        mv.visitCode();
        mv.visitInsn(Opcodes.ACONST_NULL);
        mv.visitInsn(Opcodes.ACONST_NULL);
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, OLD, "create", "(" + category + factory + ")L" + OLD + ";", false);
        mv.visitInsn(Opcodes.ACONST_NULL);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, OLD, "build",
                "(Lnet/minecraft/resources/ResourceKey;)Lnet/minecraft/world/entity/EntityType;", false);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** {@code FabricEntityTypeBuilder.createLiving().spawnGroup(null).build()}, as Kiwi's 1.20.1 builder writes it. */
    private static byte[] livingBuild() {
        String living = OLD + "$Living";
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "test/Kiwi", null, "java/lang/Object", null);
        org.objectweb.asm.MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "make",
                "()Lnet/minecraft/world/entity/EntityType;", null, null);
        mv.visitCode();
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, OLD, "createLiving", "()L" + living + ";", false);
        mv.visitInsn(Opcodes.ACONST_NULL);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, living, "spawnGroup",
                "(Lnet/minecraft/world/entity/MobCategory;)L" + living + ";", false);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, living, "build", "()Lnet/minecraft/world/entity/EntityType;", false);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static MethodNode method(byte[] bytes, String name) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node.methods.stream().filter(m -> m.name.equals(name)).findFirst().orElseThrow();
    }

    private static List<String> calls(MethodNode method) {
        List<String> calls = new ArrayList<>();
        for (AbstractInsnNode insn : method.instructions.toArray()) {
            if (insn instanceof MethodInsnNode call) calls.add(call.owner + "." + call.name);
        }
        return calls;
    }

    // Shims register before polyfills, as at pre-launch and in the CLI.
    private void registerLikeTheGame() {
        new Fabric_1_21_11_to_26_1().registerRedirects(transformer);
        new FabricRegistryPolyfill().registerPolyfills(transformer);
    }

    /** A class loader that answers the old builder class, as the CLI's --host-jar loader answers the host's classes. */
    private static ClassLoader hostWithBuilder(boolean namelessBuild) {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, OLD, null, "java/lang/Object", null);
        String key = "(Lnet/minecraft/resources/ResourceKey;)Lnet/minecraft/world/entity/EntityType;";
        cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "build", key, null, null).visitEnd();
        if (namelessBuild) {
            cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "build", "()Lnet/minecraft/world/entity/EntityType;", null, null)
                    .visitEnd();
        }
        cw.visitEnd();
        byte[] bytes = cw.toByteArray();
        return new ClassLoader(null) {
            @Override
            public InputStream getResourceAsStream(String name) {
                return name.equals(OLD + ".class") ? new ByteArrayInputStream(bytes) : null;
            }
        };
    }
}
