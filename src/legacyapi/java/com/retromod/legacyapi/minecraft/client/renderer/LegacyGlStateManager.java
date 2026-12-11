/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.renderer;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.backend.opengl.GlStateManager;
import com.retromod.shim.common.embedded.LegacyLog;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.ByteBuffer;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.lwjgl.opengl.GL33C;

/** GlStateManager's static calls on 26.4, which dropped its plain GL wrappers and made its state switches instance methods. */
public final class LegacyGlStateManager {

    private static final int GL_COLOR_LOGIC_OP = 0x0BF2;
    private static final Map<String, MethodHandle> SWITCHES = new ConcurrentHashMap<>();
    // The state manager of the device it was found on; the device lives as long as the game window.
    private static Object device;
    private static Object manager;

    private LegacyGlStateManager() {}

    // The plain GL wrappers 26.4 removed, each the same GL call 26.3 made.

    public static void _scissorBox(int x, int y, int width, int height) {
        RenderSystem.assertOnRenderThread();
        GL33C.glScissor(x, y, width, height);
    }

    public static int glGetProgrami(int program, int name) {
        RenderSystem.assertOnRenderThread();
        return GL33C.glGetProgrami(program, name);
    }

    public static void glAttachShader(int program, int shader) {
        RenderSystem.assertOnRenderThread();
        GL33C.glAttachShader(program, shader);
    }

    public static void glDeleteShader(int shader) {
        RenderSystem.assertOnRenderThread();
        GL33C.glDeleteShader(shader);
    }

    public static int glCreateShader(int type) {
        RenderSystem.assertOnRenderThread();
        return GL33C.glCreateShader(type);
    }

    public static void glCompileShader(int shader) {
        RenderSystem.assertOnRenderThread();
        GL33C.glCompileShader(shader);
    }

    public static int glGetShaderi(int shader, int name) {
        RenderSystem.assertOnRenderThread();
        return GL33C.glGetShaderi(shader, name);
    }

    public static void _glUseProgram(int program) {
        RenderSystem.assertOnRenderThread();
        GL33C.glUseProgram(program);
    }

    public static int glCreateProgram() {
        RenderSystem.assertOnRenderThread();
        return GL33C.glCreateProgram();
    }

    public static void glDeleteProgram(int program) {
        RenderSystem.assertOnRenderThread();
        GL33C.glDeleteProgram(program);
    }

    public static void glLinkProgram(int program) {
        RenderSystem.assertOnRenderThread();
        GL33C.glLinkProgram(program);
    }

    public static int _glGetUniformLocation(int program, CharSequence name) {
        RenderSystem.assertOnRenderThread();
        return GL33C.glGetUniformLocation(program, name);
    }

    public static void _glUniform1i(int location, int value) {
        RenderSystem.assertOnRenderThread();
        GL33C.glUniform1i(location, value);
    }

    public static void _glBindAttribLocation(int program, int index, CharSequence name) {
        RenderSystem.assertOnRenderThread();
        GL33C.glBindAttribLocation(program, index, name);
    }

    public static int _glGenVertexArrays() {
        RenderSystem.assertOnRenderThread();
        return GL33C.glGenVertexArrays();
    }

    public static void _glBindBuffer(int target, int buffer) {
        RenderSystem.assertOnRenderThread();
        GL33C.glBindBuffer(target, buffer);
    }

    public static void _glBindVertexArray(int array) {
        RenderSystem.assertOnRenderThread();
        GL33C.glBindVertexArray(array);
    }

    public static void _glBufferData(int target, ByteBuffer data, int usage) {
        RenderSystem.assertOnRenderThread();
        GL33C.glBufferData(target, data, usage);
    }

    public static void _glBufferData(int target, long size, int usage) {
        RenderSystem.assertOnRenderThread();
        GL33C.glBufferData(target, size, usage);
    }

    public static void _glBufferSubData(int target, long offset, ByteBuffer data) {
        RenderSystem.assertOnRenderThread();
        GL33C.glBufferSubData(target, offset, data);
    }

    public static ByteBuffer _glMapBufferRange(int target, long offset, long length, int access) {
        RenderSystem.assertOnRenderThread();
        return GL33C.glMapBufferRange(target, offset, length, access);
    }

    public static void _glUnmapBuffer(int target) {
        RenderSystem.assertOnRenderThread();
        GL33C.glUnmapBuffer(target);
    }

    public static void _glBlitFrameBuffer(int srcX0, int srcY0, int srcX1, int srcY1, int dstX0, int dstY0, int dstX1, int dstY1,
            int mask, int filter) {
        RenderSystem.assertOnRenderThread();
        GL33C.glBlitFramebuffer(srcX0, srcY0, srcX1, srcY1, dstX0, dstY0, dstX1, dstY1, mask, filter);
    }

    public static int glGenFramebuffers() {
        RenderSystem.assertOnRenderThread();
        return GL33C.glGenFramebuffers();
    }

    public static void _glFramebufferTexture2D(int target, int attachment, int textureTarget, int texture, int level) {
        RenderSystem.assertOnRenderThread();
        GL33C.glFramebufferTexture2D(target, attachment, textureTarget, texture, level);
    }

    public static void _glReadBuffer(int source) {
        RenderSystem.assertOnRenderThread();
        GL33C.glReadBuffer(source);
    }

    public static void glBlendFuncSeparate(int srcRgb, int dstRgb, int srcAlpha, int dstAlpha) {
        RenderSystem.assertOnRenderThread();
        GL33C.glBlendFuncSeparate(srcRgb, dstRgb, srcAlpha, dstAlpha);
    }

    public static void glBlendEquationSeparate(int modeRgb, int modeAlpha) {
        RenderSystem.assertOnRenderThread();
        GL33C.glBlendEquationSeparate(modeRgb, modeAlpha);
    }

    public static String glGetShaderInfoLog(int shader, int maxLength) {
        RenderSystem.assertOnRenderThread();
        return GL33C.glGetShaderInfoLog(shader, maxLength);
    }

    public static String glGetProgramInfoLog(int program, int maxLength) {
        RenderSystem.assertOnRenderThread();
        return GL33C.glGetProgramInfoLog(program, maxLength);
    }

    public static void _polygonMode(int face, int mode) {
        RenderSystem.assertOnRenderThread();
        GL33C.glPolygonMode(face, mode);
    }

    // 26.4 no longer tracks the color logic op, so the switches go to GL directly and nothing cached goes stale.
    public static void _enableColorLogicOp() {
        RenderSystem.assertOnRenderThread();
        GL33C.glEnable(GL_COLOR_LOGIC_OP);
    }

    public static void _disableColorLogicOp() {
        RenderSystem.assertOnRenderThread();
        GL33C.glDisable(GL_COLOR_LOGIC_OP);
    }

    public static void _logicOp(int op) {
        RenderSystem.assertOnRenderThread();
        GL33C.glLogicOp(op);
    }

    public static void _texParameter(int target, int name, int value) {
        RenderSystem.assertOnRenderThread();
        GL33C.glTexParameteri(target, name, value);
    }

    public static int _getTexLevelParameter(int target, int level, int name) {
        return GL33C.glGetTexLevelParameteri(target, level, name);
    }

    public static void _texImage2D(int target, int level, int internalFormat, int width, int height, int border, int format,
            int type, ByteBuffer pixels) {
        RenderSystem.assertOnRenderThread();
        GL33C.glTexImage2D(target, level, internalFormat, width, height, border, format, type, pixels);
    }

    public static void _texSubImage2D(int target, int level, int x, int y, int width, int height, int format, int type,
            long pixels) {
        RenderSystem.assertOnRenderThread();
        GL33C.glTexSubImage2D(target, level, x, y, width, height, format, type, pixels);
    }

    public static void _texSubImage2D(int target, int level, int x, int y, int width, int height, int format, int type,
            ByteBuffer pixels) {
        RenderSystem.assertOnRenderThread();
        GL33C.glTexSubImage2D(target, level, x, y, width, height, format, type, pixels);
    }

    public static void _viewport(int x, int y, int width, int height) {
        GL33C.glViewport(x, y, width, height);
    }

    public static void _vertexAttribPointer(int index, int size, int type, boolean normalized, int stride, long pointer) {
        RenderSystem.assertOnRenderThread();
        GL33C.glVertexAttribPointer(index, size, type, normalized, stride, pointer);
    }

    public static void _vertexAttribIPointer(int index, int size, int type, int stride, long pointer) {
        RenderSystem.assertOnRenderThread();
        GL33C.glVertexAttribIPointer(index, size, type, stride, pointer);
    }

    public static void _enableVertexAttribArray(int index) {
        RenderSystem.assertOnRenderThread();
        GL33C.glEnableVertexAttribArray(index);
    }

    public static void _drawElements(int mode, int count, int type, long indices) {
        RenderSystem.assertOnRenderThread();
        GL33C.glDrawElements(mode, count, type, indices);
    }

    public static void _drawArrays(int mode, int first, int count) {
        RenderSystem.assertOnRenderThread();
        GL33C.glDrawArrays(mode, first, count);
    }

    public static void _pixelStore(int name, int value) {
        RenderSystem.assertOnRenderThread();
        GL33C.glPixelStorei(name, value);
    }

    public static void _readPixels(int x, int y, int width, int height, int format, int type, long pixels) {
        RenderSystem.assertOnRenderThread();
        GL33C.glReadPixels(x, y, width, height, format, type, pixels);
    }

    public static int _getError() {
        RenderSystem.assertOnRenderThread();
        return GL33C.glGetError();
    }

    public static String _getString(int name) {
        RenderSystem.assertOnRenderThread();
        return GL33C.glGetString(name);
    }

    public static int _getInteger(int name) {
        RenderSystem.assertOnRenderThread();
        return GL33C.glGetInteger(name);
    }

    public static long _glFenceSync(int condition, int flags) {
        RenderSystem.assertOnRenderThread();
        return GL33C.glFenceSync(condition, flags);
    }

    public static int _glClientWaitSync(long sync, int flags, long timeout) {
        RenderSystem.assertOnRenderThread();
        return GL33C.glClientWaitSync(sync, flags, timeout);
    }

    public static void _glDeleteSync(long sync) {
        RenderSystem.assertOnRenderThread();
        GL33C.glDeleteSync(sync);
    }

    // The state switches, now on the device's state manager. They go through it rather than to GL, so the state it
    // caches stays true and the game's next draw does not skip a bind or a switch it thinks is already set.

    public static void _disableScissorTest() {
        call("_disableScissorTest", MethodType.methodType(void.class));
    }

    public static void _enableScissorTest() {
        call("_enableScissorTest", MethodType.methodType(void.class));
    }

    public static void _disableDepthTest() {
        call("_disableDepthTest", MethodType.methodType(void.class));
    }

    public static void _enableDepthTest() {
        call("_enableDepthTest", MethodType.methodType(void.class));
    }

    public static void _depthFunc(int function) {
        call("_depthFunc", MethodType.methodType(void.class, int.class), function);
    }

    public static void _depthMask(boolean mask) {
        call("_depthMask", MethodType.methodType(void.class, boolean.class), mask);
    }

    public static void _disableBlend(int buffer) {
        call("_disableBlend", MethodType.methodType(void.class, int.class), buffer);
    }

    public static void _enableBlend(int buffer) {
        call("_enableBlend", MethodType.methodType(void.class, int.class), buffer);
    }

    public static void _blendFuncSeparate(int srcRgb, int dstRgb, int srcAlpha, int dstAlpha) {
        call("_blendFuncSeparate", MethodType.methodType(void.class, int.class, int.class, int.class, int.class),
                srcRgb, dstRgb, srcAlpha, dstAlpha);
    }

    public static void _blendEquationSeparate(int modeRgb, int modeAlpha) {
        call("_blendEquationSeparate", MethodType.methodType(void.class, int.class, int.class), modeRgb, modeAlpha);
    }

    public static void glShaderSource(int shader, String source) {
        call("glShaderSource", MethodType.methodType(void.class, int.class, String.class), shader, source);
    }

    public static void _glBindFramebuffer(int target, int framebuffer) {
        call("_glBindFramebuffer", MethodType.methodType(void.class, int.class, int.class), target, framebuffer);
    }

    public static int getFrameBuffer(int target) {
        Object bound = call("getFrameBuffer", MethodType.methodType(int.class, int.class), target);
        return bound instanceof Integer framebuffer ? framebuffer : 0;
    }

    public static void _glDeleteFramebuffers(int framebuffer) {
        call("_glDeleteFramebuffers", MethodType.methodType(void.class, int.class), framebuffer);
    }

    public static void _enableCull() {
        call("_enableCull", MethodType.methodType(void.class));
    }

    public static void _disableCull() {
        call("_disableCull", MethodType.methodType(void.class));
    }

    public static void _enablePolygonOffset() {
        call("_enablePolygonOffset", MethodType.methodType(void.class));
    }

    public static void _disablePolygonOffset() {
        call("_disablePolygonOffset", MethodType.methodType(void.class));
    }

    public static void _polygonOffset(float factor, float units) {
        call("_polygonOffset", MethodType.methodType(void.class, float.class, float.class), factor, units);
    }

    public static void _activeTexture(int texture) {
        call("_activeTexture", MethodType.methodType(void.class, int.class), texture);
    }

    public static int _genTexture() {
        Object texture = call("_genTexture", MethodType.methodType(int.class));
        return texture instanceof Integer id ? id : 0;
    }

    public static void _deleteTexture(int texture) {
        call("_deleteTexture", MethodType.methodType(void.class, int.class), texture);
    }

    public static void _bindTexture(int texture) {
        call("_bindTexture", MethodType.methodType(void.class, int.class), texture);
    }

    public static void _colorMask(int mask) {
        call("_colorMask", MethodType.methodType(void.class, int.class), mask);
    }

    public static void _colorMask(int buffer, int mask) {
        call("_colorMask", MethodType.methodType(void.class, int.class, int.class), buffer, mask);
    }

    /** Runs one state switch on the device's state manager, or skips it once noted when the device has no GL state manager. */
    private static Object call(String name, MethodType type, Object... arguments) {
        RenderSystem.assertOnRenderThread();
        Object target = manager();
        if (target == null) {
            LegacyLog.warnOnce("gl state " + name, "An old mod called GlStateManager." + name + ", and the graphics device has "
                    + "no OpenGL state manager, so Retromod skipped the call.");
            return null;
        }
        MethodHandle handle = SWITCHES.computeIfAbsent(name + type.toMethodDescriptorString(), key -> find(name, type));
        if (handle == null) return null;
        Object[] all = new Object[arguments.length + 1];
        all[0] = target;
        System.arraycopy(arguments, 0, all, 1, arguments.length);
        try {
            return handle.invokeWithArguments(all);
        } catch (RuntimeException | Error thrown) {
            throw thrown;
        } catch (Throwable checked) {
            throw new IllegalStateException(checked);
        }
    }

    private static MethodHandle find(String name, MethodType type) {
        try {
            return MethodHandles.publicLookup().findVirtual(GlStateManager.class, name, type);
        } catch (ReflectiveOperationException absent) {
            LegacyLog.warnOnce("gl state " + name, "This Minecraft has no GlStateManager." + name + type
                    + ", so Retromod skipped an old mod's call to it.");
            return null;
        }
    }

    // The GL device behind the game's device, which keeps its backend in a field and answers stateManager().
    private static Object manager() {
        Object current = RenderSystem.tryGetDevice();
        if (current == null) return null;
        if (current != device) {
            manager = stateManagerOf(current);
            device = current;
        }
        return manager;
    }

    private static Object stateManagerOf(Object frontend) {
        for (Class<?> type = frontend.getClass(); type != null; type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers()) || field.getType().isPrimitive()) continue;
                try {
                    field.setAccessible(true);
                    Object backend = field.get(frontend);
                    Object found = backend == null ? null : answer(backend);
                    if (found != null) return found;
                } catch (ReflectiveOperationException | RuntimeException closed) {
                    // Try the next field.
                }
            }
        }
        return null;
    }

    // stateManager() on the backend, when it is the GL one; the backend class itself is package-private.
    private static Object answer(Object backend) throws ReflectiveOperationException {
        for (Class<?> type = backend.getClass(); type != null; type = type.getSuperclass()) {
            for (Method method : type.getDeclaredMethods()) {
                if (method.getParameterCount() != 0 || method.getReturnType() != GlStateManager.class) continue;
                method.setAccessible(true);
                return method.invoke(backend);
            }
        }
        return null;
    }
}
