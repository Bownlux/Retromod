/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.RetromodTransformer;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

import java.util.function.Function;

/** Sends old static GlStateManager calls to the rebuilt class on 26.4, which removed its GL wrappers and made its switches instance methods. */
final class LegacyGlStateManager264 {

    static final String GL = "com/mojang/renderpearl/backend/opengl/GlStateManager";
    static final String HELPER = RebuiltApiClasses.ROOT + "minecraft/client/renderer/LegacyGlStateManager";

    /** The static GL wrappers 26.3 had and 26.4 removed, by name and descriptor. */
    static final String[][] WRAPPERS = {
        {"_scissorBox", "(IIII)V"}, {"glGetProgrami", "(II)I"}, {"glAttachShader", "(II)V"}, {"glDeleteShader", "(I)V"},
        {"glCreateShader", "(I)I"}, {"glCompileShader", "(I)V"}, {"glGetShaderi", "(II)I"}, {"_glUseProgram", "(I)V"},
        {"glCreateProgram", "()I"}, {"glDeleteProgram", "(I)V"}, {"glLinkProgram", "(I)V"},
        {"_glGetUniformLocation", "(ILjava/lang/CharSequence;)I"}, {"_glUniform1i", "(II)V"},
        {"_glBindAttribLocation", "(IILjava/lang/CharSequence;)V"}, {"_glGenVertexArrays", "()I"}, {"_glBindBuffer", "(II)V"},
        {"_glBindVertexArray", "(I)V"}, {"_glBufferData", "(ILjava/nio/ByteBuffer;I)V"}, {"_glBufferData", "(IJI)V"},
        {"_glBufferSubData", "(IJLjava/nio/ByteBuffer;)V"}, {"_glMapBufferRange", "(IJJI)Ljava/nio/ByteBuffer;"},
        {"_glUnmapBuffer", "(I)V"}, {"_glBlitFrameBuffer", "(IIIIIIIIII)V"}, {"glGenFramebuffers", "()I"},
        {"_glFramebufferTexture2D", "(IIIII)V"}, {"_glReadBuffer", "(I)V"}, {"glBlendFuncSeparate", "(IIII)V"},
        {"glBlendEquationSeparate", "(II)V"}, {"glGetShaderInfoLog", "(II)Ljava/lang/String;"},
        {"glGetProgramInfoLog", "(II)Ljava/lang/String;"}, {"_polygonMode", "(II)V"}, {"_enableColorLogicOp", "()V"},
        {"_disableColorLogicOp", "()V"}, {"_logicOp", "(I)V"}, {"_texParameter", "(III)V"}, {"_getTexLevelParameter", "(III)I"},
        {"_texImage2D", "(IIIIIIIILjava/nio/ByteBuffer;)V"}, {"_texSubImage2D", "(IIIIIIIIJ)V"},
        {"_texSubImage2D", "(IIIIIIIILjava/nio/ByteBuffer;)V"}, {"_viewport", "(IIII)V"},
        {"_vertexAttribPointer", "(IIIZIJ)V"}, {"_vertexAttribIPointer", "(IIIIJ)V"}, {"_enableVertexAttribArray", "(I)V"},
        {"_drawElements", "(IIIJ)V"}, {"_drawArrays", "(III)V"}, {"_pixelStore", "(II)V"}, {"_readPixels", "(IIIIIIJ)V"},
        {"_getError", "()I"}, {"_getString", "(I)Ljava/lang/String;"}, {"_getInteger", "(I)I"}, {"_glFenceSync", "(II)J"},
        {"_glClientWaitSync", "(JIJ)I"}, {"_glDeleteSync", "(J)V"},
    };

    /** The static state switches 26.3 had, which 26.4 made instance methods of the device's state manager. */
    static final String[][] SWITCHES = {
        {"_disableScissorTest", "()V"}, {"_enableScissorTest", "()V"}, {"_disableDepthTest", "()V"}, {"_enableDepthTest", "()V"},
        {"_depthFunc", "(I)V"}, {"_depthMask", "(Z)V"}, {"_disableBlend", "(I)V"}, {"_enableBlend", "(I)V"},
        {"_blendFuncSeparate", "(IIII)V"}, {"_blendEquationSeparate", "(II)V"}, {"glShaderSource", "(ILjava/lang/String;)V"},
        {"_glBindFramebuffer", "(II)V"}, {"getFrameBuffer", "(I)I"}, {"_glDeleteFramebuffers", "(I)V"}, {"_enableCull", "()V"},
        {"_disableCull", "()V"}, {"_enablePolygonOffset", "()V"}, {"_disablePolygonOffset", "()V"}, {"_polygonOffset", "(FF)V"},
        {"_activeTexture", "(I)V"}, {"_genTexture", "()I"}, {"_deleteTexture", "(I)V"}, {"_bindTexture", "(I)V"},
        {"_colorMask", "(I)V"}, {"_colorMask", "(II)V"},
    };

    private LegacyGlStateManager264() {}

    static void register(RetromodTransformer t) {
        register(t, ClassResourceInspector::read);
    }

    static void register(RetromodTransformer t, Function<String, ClassNode> host) {
        // Offline the CLI may not read the GL classes, so the 26.4 shape this shim is registered for stands in.
        ClassNode gl = host.apply(GL);
        RebuiltApiClasses.registerTree(t, HELPER);
        for (String[] call : WRAPPERS) {
            if (gl == null || find(gl, call[0], call[1]) == null) redirect(t, call);
        }
        for (String[] call : SWITCHES) {
            MethodNode hostMethod = gl == null ? null : find(gl, call[0], call[1]);
            if (hostMethod != null && (hostMethod.access & Opcodes.ACC_STATIC) != 0) continue;
            redirect(t, call);
            // A mod built for 26.4 calls the instance switch under the same key, and keeps it.
            t.limitRedirectToStaticCalls(GL, call[0], call[1]);
        }
    }

    private static void redirect(RetromodTransformer t, String[] call) {
        t.registerMethodRedirect(GL, call[0], call[1], HELPER, call[0], call[1]);
    }

    private static MethodNode find(ClassNode owner, String name, String desc) {
        for (MethodNode method : owner.methods) {
            if (method.name.equals(name) && method.desc.equals(desc)) return method;
        }
        return null;
    }
}
