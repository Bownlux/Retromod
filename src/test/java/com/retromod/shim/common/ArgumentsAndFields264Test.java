/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.core.VersionShim;
import com.retromod.shim.ShimRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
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
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.AnalyzerException;
import org.objectweb.asm.tree.analysis.BasicVerifier;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.ServiceLoader;
import java.util.function.Consumer;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Mods built for 26.3 that extend ItemArgument, keep a build context as a provider, or write dye, block sound and sky fields. */
class ArgumentsAndFields264Test {

    private static final String ITEM_ARGUMENT = "net/minecraft/commands/arguments/item/ItemArgument";
    private static final String BUILD_CONTEXT = "net/minecraft/commands/CommandBuildContext";
    private static final String PROVIDER = "net/minecraft/core/HolderLookup$Provider";
    private static final String KEY = "Lnet/minecraft/resources/ResourceKey;";
    private static final String DYE = "net/minecraft/world/item/DyeColor";
    private static final String BLOCK = "net/minecraft/world/level/block/Block";
    private static final String SOUND = "Lnet/minecraft/world/level/block/SoundType;";
    private static final String SKY = "net/minecraft/client/renderer/SkyRenderer";
    private static final String TARGET = "Lcom/mojang/blaze3d/pipeline/RenderTarget;";

    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @TempDir
    Path tempDir;

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        ClassResourceInspector.setOfflineHost(null);
        RetromodTransformer t = RetromodTransformer.getInstance();
        t.setModSourceJar(null);
        t.setModSourceVersion(null);
        t.clearRedirectsForTesting();
    }

    @Test
    void anItemArgumentSubclassExtendsTheRebuiltArgument() {
        RetromodTransformer t = registered();
        // Sophisticated Backpacks' BackpackItemArgumentType: super(context) with its own filtering context.
        ClassWriter cw = writer("probe/BackpackItemArgumentType", ITEM_ARGUMENT, null);
        MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(L" + BUILD_CONTEXT + ";)V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitVarInsn(Opcodes.ALOAD, 1);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, ITEM_ARGUMENT, "<init>", "(L" + BUILD_CONTEXT + ";)V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        cw.visitEnd();
        byte[] out = t.transformClass(cw.toByteArray(), "probe/BackpackItemArgumentType");
        ClassNode node = read(out);

        assertEquals(LegacyArgumentsAndFields264.ITEM_ARGUMENT, node.superName, "26.4's ItemArgument has a private constructor");
        assertTrue(calls(method(node, "<init>"), LegacyArgumentsAndFields264.ITEM_ARGUMENT, "<init>", "(L" + BUILD_CONTEXT + ";)V"));
        assertNotNull(t.getSyntheticClasses().get(LegacyArgumentsAndFields264.ITEM_ARGUMENT), "the rebuilt argument ships with the mod");
        assertVerifies(out);
    }

    @Test
    void aModsOwnBuildContextStaysAProviderAndProviderCallsReachTheHelper() {
        RetromodTransformer t = registered();
        t.setModSourceVersion("26.3");
        ClassNode context = read(t.transformClass(writer("probe/FilteringContext", "java/lang/Object", BUILD_CONTEXT).toByteArray(),
                "probe/FilteringContext"));
        assertEquals(List.of(LegacyArgumentsAndFields264.PROVIDER_CONTEXT), context.interfaces,
                "26.4's build context is no provider, and the mod's lookup still answers as one");

        byte[] mod = probe("probe/Lookups", cw -> {
            call(cw, "lookup", "(L" + PROVIDER + ";" + KEY + ")Ljava/util/Optional;", Opcodes.INVOKEINTERFACE, PROVIDER, "lookup");
            call(cw, "keys", "(L" + PROVIDER + ";)Ljava/util/stream/Stream;", Opcodes.INVOKEINTERFACE, PROVIDER, "listRegistryKeys");
            call(cw, "lookupOrThrow", "(L" + PROVIDER + ";" + KEY + ")Lnet/minecraft/core/HolderLookup$RegistryLookup;",
                    Opcodes.INVOKEINTERFACE, PROVIDER, "lookupOrThrow");
            call(cw, "context", "(L" + BUILD_CONTEXT + ";" + KEY + ")Ljava/util/Optional;", Opcodes.INVOKEINTERFACE, BUILD_CONTEXT, "lookup");
        });
        byte[] out = t.transformClass(mod, "probe/Lookups");
        ClassNode node = read(out);
        String lookups = LegacyArgumentsAndFields264.LOOKUPS;
        assertTrue(calls(method(node, "lookup"), lookups, "lookup", "(Ljava/lang/Object;" + KEY + ")Ljava/util/Optional;"));
        assertTrue(calls(method(node, "keys"), lookups, "listRegistryKeys", "(Ljava/lang/Object;)Ljava/util/stream/Stream;"));
        assertTrue(calls(method(node, "lookupOrThrow"), lookups, "lookupOrThrow", null));
        assertTrue(calls(method(node, "context"), lookups, "lookup", null));
        assertVerifies(out);
    }

    @Test
    void providerCallsReachTheHelperThroughTheShimChainOnlyInAJarThatNamesTheBuildContext() throws IOException {
        RetromodTransformer t = neoForgeChainFrom263();
        byte[] mod = probe("probe/Lookups", cw -> call(cw, "lookup", "(L" + PROVIDER + ";" + KEY + ")Ljava/util/Optional;",
                Opcodes.INVOKEINTERFACE, PROVIDER, "lookup"));
        byte[] context = writer("probe/FilteringContext", "java/lang/Object", BUILD_CONTEXT).toByteArray();

        t.setModSourceJar(jar("names-context.jar", mod, context));
        assertTrue(calls(method(read(t.transformClass(mod, "probe/Lookups")), "lookup"), LegacyArgumentsAndFields264.LOOKUPS,
                "lookup", null), "Sophisticated Backpacks names the build context and calls the provider on one");

        t.setModSourceJar(jar("no-context.jar", mod));
        assertTrue(calls(method(read(t.transformClass(mod, "probe/Lookups")), "lookup"), PROVIDER, "lookup", null),
                "a mod that never names the build context holds only real providers, so its calls stay as written");
    }

    @Test
    void aSuperCallToTheProvidersLookupOrThrowStaysOnTheHost() {
        RetromodTransformer t = registered();
        t.setModSourceVersion("26.3");
        // The helper calls lookupOrThrow virtually, which would run this override again.
        String desc = "(" + KEY + ")Lnet/minecraft/core/HolderLookup$RegistryLookup;";
        ClassWriter cw = writer("probe/OwnProvider", "java/lang/Object", PROVIDER);
        MethodVisitor override = cw.visitMethod(Opcodes.ACC_PUBLIC, "lookupOrThrow", desc, null, null);
        override.visitCode();
        override.visitVarInsn(Opcodes.ALOAD, 0);
        override.visitVarInsn(Opcodes.ALOAD, 1);
        override.visitMethodInsn(Opcodes.INVOKESPECIAL, PROVIDER, "lookupOrThrow", desc, true);
        override.visitInsn(Opcodes.ARETURN);
        override.visitMaxs(0, 0);
        override.visitEnd();
        cw.visitEnd();
        MethodNode out = method(read(t.transformClass(cw.toByteArray(), "probe/OwnProvider")), "lookupOrThrow");

        assertTrue(calls(out, PROVIDER, "lookupOrThrow", desc));
        assertFalse(calls(out, LegacyArgumentsAndFields264.LOOKUPS, "lookupOrThrow", null));
    }

    @Test
    void aBuildContextFromA264ModKeepsItsInterface() {
        RetromodTransformer t = registered();
        t.setModSourceVersion("26.4");
        ClassNode context = read(t.transformClass(writer("probe/NewContext", "java/lang/Object", BUILD_CONTEXT).toByteArray(),
                "probe/NewContext"));
        assertEquals(List.of(BUILD_CONTEXT), context.interfaces);
    }

    @Test
    void dyeColorFieldWritesAndReadsGoThroughTheRebuiltTables() {
        RetromodTransformer t = registered();
        byte[] mod = probe("probe/Recolor", cw -> {
            for (String field : new String[] {"textureDiffuseColor", "fireworkColor", "textColor"}) {
                MethodVisitor write = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "set" + field, "(L" + DYE + ";I)V", null, null);
                write.visitCode();
                write.visitVarInsn(Opcodes.ALOAD, 0);
                write.visitVarInsn(Opcodes.ILOAD, 1);
                write.visitFieldInsn(Opcodes.PUTFIELD, DYE, field, "I");
                write.visitInsn(Opcodes.RETURN);
                write.visitMaxs(0, 0);
                write.visitEnd();
                MethodVisitor read = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "get" + field, "(L" + DYE + ";)I", null, null);
                read.visitCode();
                read.visitVarInsn(Opcodes.ALOAD, 0);
                read.visitFieldInsn(Opcodes.GETFIELD, DYE, field, "I");
                read.visitInsn(Opcodes.IRETURN);
                read.visitMaxs(0, 0);
                read.visitEnd();
            }
        });
        byte[] out = t.transformClass(mod, "probe/Recolor");
        ClassNode node = read(out);
        String colors = LegacyArgumentsAndFields264.DYE_COLORS;
        assertTrue(calls(method(node, "settextureDiffuseColor"), colors, "setTextureDiffuseColor", "(L" + DYE + ";I)V"));
        assertTrue(calls(method(node, "setfireworkColor"), colors, "setFireworkColor", null));
        assertTrue(calls(method(node, "settextColor"), colors, "setTextColor", null));
        assertTrue(calls(method(node, "gettextColor"), colors, "textColor", "(L" + DYE + ";)I"));
        assertFalse(touchesField(node, DYE), "26.4's DyeColor has none of these fields");
        assertVerifies(out);
    }

    @Test
    void blockSoundTypeFieldAndSkyTargetGoThroughHelpers() {
        RetromodTransformer t = registered();
        byte[] mod = probe("probe/BlockAndSky", cw -> {
            MethodVisitor swap = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "swap", "(L" + BLOCK + ";" + SOUND + ")" + SOUND, null, null);
            swap.visitCode();
            swap.visitVarInsn(Opcodes.ALOAD, 0);
            swap.visitFieldInsn(Opcodes.GETFIELD, BLOCK, "soundType", SOUND);
            swap.visitVarInsn(Opcodes.ALOAD, 0);
            swap.visitVarInsn(Opcodes.ALOAD, 1);
            swap.visitFieldInsn(Opcodes.PUTFIELD, BLOCK, "soundType", SOUND);
            swap.visitInsn(Opcodes.ARETURN);
            swap.visitMaxs(0, 0);
            swap.visitEnd();
            MethodVisitor sky = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "sky", "(L" + SKY + ";" + TARGET + ")V", null, null);
            sky.visitCode();
            sky.visitVarInsn(Opcodes.ALOAD, 0);
            sky.visitVarInsn(Opcodes.ALOAD, 1);
            sky.visitFieldInsn(Opcodes.PUTFIELD, SKY, "renderTarget", TARGET);
            sky.visitInsn(Opcodes.RETURN);
            sky.visitMaxs(0, 0);
            sky.visitEnd();
        });
        byte[] out = t.transformClass(mod, "probe/BlockAndSky");
        ClassNode node = read(out);
        String sounds = LegacyArgumentsAndFields264.SOUND_TYPES;
        assertTrue(calls(method(node, "swap"), sounds, "blockSoundType", null), "26.4 keeps a sound set key on the block");
        assertTrue(calls(method(node, "swap"), sounds, "setBlockSoundType", null));
        assertTrue(calls(method(node, "sky"), LegacyArgumentsAndFields264.SKY_TARGET, "setRenderTarget", null),
                "26.4's sky draws into the main target, so the write has nothing of its own to change");
        assertFalse(touchesField(node, BLOCK) || touchesField(node, SKY));
        assertVerifies(out);
    }

    // ---- helpers ------------------------------------------------------------------------------

    private static RetromodTransformer registered() {
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        RetromodTransformer t = RetromodTransformer.getInstance();
        t.clearRedirectsForTesting();
        Mc26_3To26_4CoreMoves.register(t);
        return t;
    }

    /** The chain a NeoForge 26.3 mod takes to 26.4, from the registered shims as the CLI and the game find it. */
    private static RetromodTransformer neoForgeChainFrom263() {
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        RetromodTransformer t = RetromodTransformer.getInstance();
        t.clearRedirectsForTesting();
        ShimRegistry registry = new ShimRegistry();
        ServiceLoader.load(VersionShim.class).forEach(registry::register);
        for (VersionShim shim : registry.findShimChain("neoforge", "26.3", "26.4")) shim.registerRedirects(t);
        t.setModSourceVersion("26.3");
        return t;
    }

    private Path jar(String name, byte[]... classes) throws IOException {
        Path jar = tempDir.resolve(name);
        try (OutputStream file = Files.newOutputStream(jar); JarOutputStream out = new JarOutputStream(file)) {
            for (byte[] bytes : classes) {
                out.putNextEntry(new JarEntry(new ClassReader(bytes).getClassName() + ".class"));
                out.write(bytes);
                out.closeEntry();
            }
        }
        return jar;
    }

    private static ClassWriter writer(String name, String superName, String iface) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, name, null, superName, iface == null ? null : new String[] {iface});
        return cw;
    }

    private static byte[] probe(String name, Consumer<ClassWriter> body) {
        ClassWriter cw = writer(name, "java/lang/Object", null);
        body.accept(cw);
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** A static method that passes its arguments to one call on the first of them and returns the result. */
    private static void call(ClassWriter cw, String method, String methodDesc, int opcode, String owner, String name) {
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, method, methodDesc, null, null);
        mv.visitCode();
        Type[] arguments = Type.getArgumentTypes(methodDesc);
        StringBuilder callDesc = new StringBuilder("(");
        int slot = 0;
        for (int i = 0; i < arguments.length; i++) {
            mv.visitVarInsn(arguments[i].getOpcode(Opcodes.ILOAD), slot);
            slot += arguments[i].getSize();
            if (i > 0) callDesc.append(arguments[i].getDescriptor());
        }
        Type returned = Type.getReturnType(methodDesc);
        callDesc.append(')').append(returned.getDescriptor());
        mv.visitMethodInsn(opcode, owner, name, callDesc.toString(), opcode == Opcodes.INVOKEINTERFACE);
        mv.visitInsn(returned.getOpcode(Opcodes.IRETURN));
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static ClassNode read(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static MethodNode method(ClassNode node, String name) {
        return node.methods.stream().filter(method -> method.name.equals(name)).findFirst()
                .orElseThrow(() -> new AssertionError("no " + name + " in " + node.name));
    }

    private static boolean calls(MethodNode method, String owner, String name, String desc) {
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call && call.owner.equals(owner) && call.name.equals(name)
                    && (desc == null || call.desc.equals(desc))) {
                return true;
            }
        }
        return false;
    }

    private static boolean touchesField(ClassNode node, String owner) {
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof FieldInsnNode field && field.owner.equals(owner)) return true;
            }
        }
        return false;
    }

    private static void assertVerifies(byte[] bytes) {
        ClassNode node = read(bytes);
        for (MethodNode method : node.methods) {
            try {
                new Analyzer<>(new BasicVerifier()).analyze(node.name, method);
            } catch (AnalyzerException e) {
                throw new AssertionError(node.name + "." + method.name + method.desc + ": " + e.getMessage(), e);
            }
        }
    }
}
