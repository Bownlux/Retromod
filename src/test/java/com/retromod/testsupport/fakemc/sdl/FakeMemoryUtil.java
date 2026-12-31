/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testsupport.fakemc.sdl;

import java.nio.Buffer;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

/** Stands in for LWJGL's {@code MemoryUtil} over the fake memory. */
public final class FakeMemoryUtil {
    public static ByteBuffer memUTF8(CharSequence text) {
        byte[] bytes = text.toString().getBytes(StandardCharsets.UTF_8);
        ByteBuffer buffer = ByteBuffer.allocate(bytes.length + 1);
        buffer.put(bytes).put((byte) 0).flip();
        return buffer;
    }

    public static String memUTF8(long address) {
        return (String) SdlFakeState.memory.get(address);
    }

    public static long memGetAddress(long address) {
        Object value = SdlFakeState.memory.get(address);
        return value instanceof Long pointer ? pointer : 0L;
    }

    public static void memFree(Buffer buffer) {
        if (buffer != null) SdlFakeState.freed.incrementAndGet();
    }
}
