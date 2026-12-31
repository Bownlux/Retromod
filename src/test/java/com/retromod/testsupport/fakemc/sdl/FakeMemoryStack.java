/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testsupport.fakemc.sdl;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;

/** Stands in for LWJGL's {@code MemoryStack} with heap buffers. */
public final class FakeMemoryStack implements AutoCloseable {
    public static FakeMemoryStack stackPush() {
        return new FakeMemoryStack();
    }

    public ByteBuffer UTF8(CharSequence text) {
        return FakeMemoryUtil.memUTF8(text);
    }

    public IntBuffer callocInt(int count) {
        return IntBuffer.allocate(count);
    }

    @Override
    public void close() {
    }
}
