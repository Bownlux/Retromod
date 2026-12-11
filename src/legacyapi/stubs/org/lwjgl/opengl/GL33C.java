// Compile-only stub of the LWJGL class every host ships for src/legacyapi; never packaged.
package org.lwjgl.opengl;

import java.nio.ByteBuffer;

public class GL33C {
    protected GL33C() {}
    public static void glScissor(int x, int y, int width, int height) { throw new UnsupportedOperationException(); }
    public static int glGetProgrami(int program, int name) { throw new UnsupportedOperationException(); }
    public static void glAttachShader(int program, int shader) { throw new UnsupportedOperationException(); }
    public static void glDeleteShader(int shader) { throw new UnsupportedOperationException(); }
    public static int glCreateShader(int type) { throw new UnsupportedOperationException(); }
    public static void glCompileShader(int shader) { throw new UnsupportedOperationException(); }
    public static int glGetShaderi(int shader, int name) { throw new UnsupportedOperationException(); }
    public static void glUseProgram(int program) { throw new UnsupportedOperationException(); }
    public static int glCreateProgram() { throw new UnsupportedOperationException(); }
    public static void glDeleteProgram(int program) { throw new UnsupportedOperationException(); }
    public static void glLinkProgram(int program) { throw new UnsupportedOperationException(); }
    public static int glGetUniformLocation(int program, CharSequence name) { throw new UnsupportedOperationException(); }
    public static void glUniform1i(int location, int value) { throw new UnsupportedOperationException(); }
    public static void glBindAttribLocation(int program, int index, CharSequence name) { throw new UnsupportedOperationException(); }
    public static int glGenVertexArrays() { throw new UnsupportedOperationException(); }
    public static void glBindBuffer(int target, int buffer) { throw new UnsupportedOperationException(); }
    public static void glBindVertexArray(int array) { throw new UnsupportedOperationException(); }
    public static void glBufferData(int target, ByteBuffer data, int usage) { throw new UnsupportedOperationException(); }
    public static void glBufferData(int target, long size, int usage) { throw new UnsupportedOperationException(); }
    public static void glBufferSubData(int target, long offset, ByteBuffer data) { throw new UnsupportedOperationException(); }
    public static ByteBuffer glMapBufferRange(int target, long offset, long length, int access) { throw new UnsupportedOperationException(); }
    public static boolean glUnmapBuffer(int target) { throw new UnsupportedOperationException(); }
    public static void glBlitFramebuffer(int srcX0, int srcY0, int srcX1, int srcY1, int dstX0, int dstY0, int dstX1, int dstY1,
            int mask, int filter) { throw new UnsupportedOperationException(); }
    public static int glGenFramebuffers() { throw new UnsupportedOperationException(); }
    public static void glFramebufferTexture2D(int target, int attachment, int textarget, int texture, int level) {
        throw new UnsupportedOperationException();
    }
    public static void glReadBuffer(int src) { throw new UnsupportedOperationException(); }
    public static void glBlendFuncSeparate(int srcRgb, int dstRgb, int srcAlpha, int dstAlpha) { throw new UnsupportedOperationException(); }
    public static void glBlendEquationSeparate(int modeRgb, int modeAlpha) { throw new UnsupportedOperationException(); }
    public static String glGetShaderInfoLog(int shader, int maxLength) { throw new UnsupportedOperationException(); }
    public static String glGetProgramInfoLog(int program, int maxLength) { throw new UnsupportedOperationException(); }
    public static void glPolygonMode(int face, int mode) { throw new UnsupportedOperationException(); }
    public static void glEnable(int target) { throw new UnsupportedOperationException(); }
    public static void glDisable(int target) { throw new UnsupportedOperationException(); }
    public static void glLogicOp(int op) { throw new UnsupportedOperationException(); }
    public static void glTexParameteri(int target, int name, int param) { throw new UnsupportedOperationException(); }
    public static int glGetTexLevelParameteri(int target, int level, int name) { throw new UnsupportedOperationException(); }
    public static void glTexImage2D(int target, int level, int internalformat, int width, int height, int border, int format, int type,
            ByteBuffer pixels) { throw new UnsupportedOperationException(); }
    public static void glTexSubImage2D(int target, int level, int xoffset, int yoffset, int width, int height, int format, int type,
            long pixels) { throw new UnsupportedOperationException(); }
    public static void glTexSubImage2D(int target, int level, int xoffset, int yoffset, int width, int height, int format, int type,
            ByteBuffer pixels) { throw new UnsupportedOperationException(); }
    public static void glViewport(int x, int y, int w, int h) { throw new UnsupportedOperationException(); }
    public static void glVertexAttribPointer(int index, int size, int type, boolean normalized, int stride, long pointer) {
        throw new UnsupportedOperationException();
    }
    public static void glVertexAttribIPointer(int index, int size, int type, int stride, long pointer) { throw new UnsupportedOperationException(); }
    public static void glEnableVertexAttribArray(int index) { throw new UnsupportedOperationException(); }
    public static void glDrawElements(int mode, int count, int type, long indices) { throw new UnsupportedOperationException(); }
    public static void glDrawArrays(int mode, int first, int count) { throw new UnsupportedOperationException(); }
    public static void glPixelStorei(int name, int param) { throw new UnsupportedOperationException(); }
    public static void glReadPixels(int x, int y, int width, int height, int format, int type, long pixels) {
        throw new UnsupportedOperationException();
    }
    public static int glGetError() { throw new UnsupportedOperationException(); }
    public static String glGetString(int name) { throw new UnsupportedOperationException(); }
    public static int glGetInteger(int name) { throw new UnsupportedOperationException(); }
    public static long glFenceSync(int condition, int flags) { throw new UnsupportedOperationException(); }
    public static int glClientWaitSync(long sync, int flags, long timeout) { throw new UnsupportedOperationException(); }
    public static void glDeleteSync(long sync) { throw new UnsupportedOperationException(); }
}
