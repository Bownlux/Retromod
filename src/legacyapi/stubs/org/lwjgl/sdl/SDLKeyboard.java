// Compile-only stub of an LWJGL type the 26.3 and newer clients ship, for src/legacyapi; never packaged.
package org.lwjgl.sdl;

import java.nio.ShortBuffer;

public class SDLKeyboard {
    public static int SDL_GetKeyFromScancode(int scancode, short modstate, boolean keyEvent) { throw new UnsupportedOperationException(); }
    public static int SDL_GetScancodeFromKey(int key, ShortBuffer modstate) { throw new UnsupportedOperationException(); }
}
