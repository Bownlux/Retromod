// Compile-only stub of an LWJGL type the 26.3 and newer clients ship, for src/legacyapi; never packaged.
package org.lwjgl.sdl;

import java.nio.ByteBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.Struct;
import org.lwjgl.system.StructBuffer;

public class SDL_MessageBoxButtonData extends Struct<SDL_MessageBoxButtonData> {
    public static SDL_MessageBoxButtonData.Buffer calloc(int capacity, MemoryStack stack) { throw new UnsupportedOperationException(); }
    public SDL_MessageBoxButtonData flags(int value) { throw new UnsupportedOperationException(); }
    public SDL_MessageBoxButtonData buttonID(int value) { throw new UnsupportedOperationException(); }
    public SDL_MessageBoxButtonData text(ByteBuffer value) { throw new UnsupportedOperationException(); }

    public static class Buffer extends StructBuffer<SDL_MessageBoxButtonData, Buffer> {
    }
}
