/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.neoforge;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.tree.ClassNode;

import java.util.function.Function;

import static org.objectweb.asm.Opcodes.*;

/** Answers NeoForge 26.3's pipeline precompile calls, which 26.4 replaced with layout-bound static registration. */
public final class LegacyNeoForgePipelines264 {

    static final String EVENT = "net/neoforged/neoforge/client/event/RegisterRenderPipelinesEvent";
    static final String HELPER = "com/retromod/generated/LegacyNeoForgePipelines264";
    // 26.3 kept pipelines under renderpearl and 26.4 moved them back to blaze3d.
    static final String OLD_PIPELINE = "Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;";
    static final String PIPELINE = "Lcom/mojang/blaze3d/pipeline/RenderPipeline;";
    static final String OIT_SET = "Lnet/minecraft/client/renderer/oit/OitPipelineSet;";
    static final String FIRST_HOST = "26.4";

    private LegacyNeoForgePipelines264() {}

    /** The NeoForge 26.4 shim calls this. */
    public static void register(RetromodTransformer t) {
        register(t, ClassResourceInspector::read);
    }

    static void register(RetromodTransformer t, Function<String, ClassNode> host) {
        if (!hostLacksOldCalls(host.apply(EVENT))) return;
        t.registerSyntheticClass(HELPER, generateHelper());
        // On 26.4 a pipeline nobody registered compiles the first time it draws, from the pipeline cache, so the
        // old calls only lose the startup precompile. Precompiling for a guessed layout could fail on a pipeline
        // the guess does not fit, so they are left to the cache. A call names either pipeline class.
        for (String pipeline : new String[] {OLD_PIPELINE, PIPELINE}) {
            redirect(t, "registerPipeline", pipeline, PIPELINE);
            redirect(t, "registerOptionalPipeline", pipeline, PIPELINE);
        }
        redirect(t, "registerOitPipelineSet", OIT_SET, OIT_SET);
    }

    private static void redirect(RetromodTransformer t, String name, String argument, String helperArgument) {
        t.registerMethodRedirect(EVENT, name, "(" + argument + ")V", HELPER, name, "(L" + EVENT + ";" + helperArgument + ")V", true);
    }

    /** Whether the host's pipeline event lacks the 26.3 calls; offline or unreadable, by target version. */
    static boolean hostLacksOldCalls(ClassNode event) {
        if (event == null) return RetromodVersion.compareMcVersions(RetromodVersion.TARGET_MC_VERSION, FIRST_HOST) >= 0;
        return event.methods.stream().noneMatch(m -> m.name.equals("registerPipeline"));
    }

    /** The three old calls, each taking the event first and doing nothing. */
    static byte[] generateHelper() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_FINAL | ACC_SUPER, HELPER, null, "java/lang/Object", null);
        for (String[] call : new String[][] {
            {"registerPipeline", PIPELINE}, {"registerOptionalPipeline", PIPELINE}, {"registerOitPipelineSet", OIT_SET},
        }) {
            MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, call[0], "(L" + EVENT + ";" + call[1] + ")V", null, null);
            mv.visitCode();
            mv.visitInsn(RETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }
        cw.visitEnd();
        return cw.toByteArray();
    }
}
