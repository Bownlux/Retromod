// Compile-only stub of an LWJGL type the 26.3 and newer clients ship, for src/legacyapi; never packaged.
package org.lwjgl.sdl;

import java.nio.ByteBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.Struct;

public class SDL_MessageBoxData extends Struct<SDL_MessageBoxData> {
    public static SDL_MessageBoxData calloc(MemoryStack stack) { throw new UnsupportedOperationException(); }
    public SDL_MessageBoxData flags(int value) { throw new UnsupportedOperationException(); }
    public SDL_MessageBoxData title(ByteBuffer value) { throw new UnsupportedOperationException(); }
    public SDL_MessageBoxData message(ByteBuffer value) { throw new UnsupportedOperationException(); }
    // Sets the button count too.
    public SDL_MessageBoxData buttons(SDL_MessageBoxButtonData.Buffer value) { throw new UnsupportedOperationException(); }
}
