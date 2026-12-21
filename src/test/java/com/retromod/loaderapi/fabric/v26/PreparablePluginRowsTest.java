/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.loaderapi.LoaderApiContext;
import com.retromod.loaderapi.LoaderApiRuntime;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A 1.20.3 to 1.21.1 preparable model loading plugin and its data loader reach 26.x's renamed and reshaped plugin API. */
class PreparablePluginRowsTest {

    private static final String PLUGIN = PreparablePluginRows.PREPARABLE;
    private static final String LOADER = PreparablePluginRows.DATA_LOADER;
    private static final String HELPER = PreparablePluginRows.HELPER;
    private static final String CONTEXT = "net/fabricmc/fabric/api/client/model/loading/v1/ModelLoadingPlugin$Context";
    private static final String OLD_LOAD = PreparablePluginRows.OLD_LOAD;
    private static final String INITIALIZE = PreparablePluginRows.INITIALIZE;
    private static final String MOD_CLASS = "test/oldmod/ModelSetup";

    private final RetromodTransformer transformer = RetromodTransformer.getInstance();
    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @BeforeEach
    void registerRuntime() {
        transformer.clearRedirectsForTesting();
        RetromodVersion.TARGET_MC_VERSION = "26.3";
        LoaderApiRuntime.prepareForced(transformer, new LoaderApiContext("fabric", "26.3", LoaderApiContext.TransformPath.TEST, null));
    }

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        transformer.setModSourceVersion(null);
        transformer.clearRedirectsForTesting();
    }

    @Test
    @DisplayName("An old data loader lambda is built as the rebuilt loader, whose host method passes the resource manager on")
    void dataLoaderLambdaIsAdapted() {
        transformer.setModSourceVersion("1.21.1");
        InvokeDynamicInsnNode lambda = lambda(transform(lambdaClass(LOADER, "load", OLD_LOAD)));
        assertEquals("()L" + HELPER + "$DataLoader;", lambda.desc, "the lambda implements the rebuilt loader");
        MethodInsnNode wrap = (MethodInsnNode) lambda.getNext();
        assertEquals(HELPER + ".wrap(L" + HELPER + "$DataLoader;)L" + LOADER + ";", wrap.owner + "." + wrap.name + wrap.desc,
                "the mod's code still sees the host loader type");
        assertTrue(transformer.getSyntheticClasses().containsKey(HELPER + "$DataLoader"), "the rebuilt loader travels with the mod");
    }

    @Test
    @DisplayName("An old plugin lambda implements initialize, the name 26.x calls")
    void pluginLambdaIsRenamed() {
        transformer.setModSourceVersion("1.21.1");
        InvokeDynamicInsnNode lambda = lambda(transform(lambdaClass(PLUGIN, "onInitializeModelLoader", INITIALIZE)));
        assertEquals("initialize", lambda.name);
    }

    @Test
    @DisplayName("Old plugin and loader classes take the rebuilt interfaces; a 1.21.4 plugin keeps the host's")
    void classesTakeTheRebuiltInterfaces() {
        transformer.setModSourceVersion("1.21.1");
        assertEquals(List.of(HELPER + "$Plugin", HELPER + "$DataLoader"), transform(implementing(PLUGIN, LOADER)).interfaces);
        transformer.setModSourceVersion("1.21.4");
        assertEquals(PLUGIN, transform(implementing(PLUGIN, LOADER)).interfaces.get(0), "a 1.21.4 plugin already has initialize");
    }

    @Test
    @DisplayName("Old calls reach initialize and the helper that runs an old loader with a resource manager")
    void oldCallsAreRedirected() {
        ClassNode out = transform(callClass());
        List<String> calls = new ArrayList<>();
        for (MethodNode method : out.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof MethodInsnNode call) calls.add(call.owner + "." + call.name + call.desc);
            }
        }
        assertEquals(List.of(PLUGIN + ".initialize" + INITIALIZE, HELPER + ".load(L" + LOADER + ";" + OLD_LOAD.substring(1)), calls);
    }

    // ---- fixtures ----

    private ClassNode transform(byte[] bytes) {
        byte[] out = transformer.transformClass(bytes, MOD_CLASS);
        ClassNode node = new ClassNode();
        new ClassReader(out != null ? out : bytes).accept(node, 0);
        return node;
    }

    static InvokeDynamicInsnNode lambda(ClassNode node) {
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof InvokeDynamicInsnNode indy) return indy;
            }
        }
        throw new AssertionError("no lambda");
    }

    // A class whose make() builds a lambda of iface from a static method with the SAM's shape.
    static byte[] lambdaClass(String iface, String sam, String samDesc) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, MOD_CLASS, null, "java/lang/Object", null);
        MethodVisitor body = cw.visitMethod(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "lambda$0", samDesc, null, null);
        body.visitCode();
        if (Type.getReturnType(samDesc).getSort() == Type.VOID) body.visitInsn(Opcodes.RETURN);
        else {
            body.visitInsn(Opcodes.ACONST_NULL);
            body.visitInsn(Opcodes.ARETURN);
        }
        body.visitMaxs(0, 0);
        body.visitEnd();
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "make", "()L" + iface + ";", null, null);
        mv.visitCode();
        Handle metafactory = new Handle(Opcodes.H_INVOKESTATIC, "java/lang/invoke/LambdaMetafactory", "metafactory",
                "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodType;"
                        + "Ljava/lang/invoke/MethodHandle;Ljava/lang/invoke/MethodType;)Ljava/lang/invoke/CallSite;", false);
        mv.visitInvokeDynamicInsn(sam, "()L" + iface + ";", metafactory, Type.getMethodType(samDesc),
                new Handle(Opcodes.H_INVOKESTATIC, MOD_CLASS, "lambda$0", samDesc, false), Type.getMethodType(samDesc));
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    // A class that implements the old plugin and loader with their old methods.
    private static byte[] implementing(String... interfaces) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, MOD_CLASS, null, "java/lang/Object", interfaces);
        MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "onInitializeModelLoader", INITIALIZE, null, null);
        init.visitCode();
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        MethodVisitor load = cw.visitMethod(Opcodes.ACC_PUBLIC, "load", OLD_LOAD, null, null);
        load.visitCode();
        load.visitInsn(Opcodes.ACONST_NULL);
        load.visitInsn(Opcodes.ARETURN);
        load.visitMaxs(0, 0);
        load.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    // A class that calls the old plugin and loader methods on objects it was handed.
    private static byte[] callClass() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, MOD_CLASS, null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "run",
                "(L" + PLUGIN + ";L" + LOADER + ";L" + CONTEXT + ";)V", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitInsn(Opcodes.ACONST_NULL);
        mv.visitVarInsn(Opcodes.ALOAD, 2);
        mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, PLUGIN, "onInitializeModelLoader", INITIALIZE, true);
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitInsn(Opcodes.ACONST_NULL);
        mv.visitInsn(Opcodes.ACONST_NULL);
        mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, LOADER, "load", OLD_LOAD, true);
        mv.visitInsn(Opcodes.POP);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }
}
