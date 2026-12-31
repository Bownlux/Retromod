// Compile-only stub of an LWJGL type the 26.3 and newer clients ship, for src/legacyapi; never packaged.
package org.lwjgl.sdl;

public class SDLProperties {
    public static int SDL_CreateProperties() { throw new UnsupportedOperationException(); }
    public static void SDL_DestroyProperties(int props) { throw new UnsupportedOperationException(); }
    public static boolean SDL_SetStringProperty(int props, CharSequence name, CharSequence value) { throw new UnsupportedOperationException(); }
    public static boolean SDL_SetPointerProperty(int props, CharSequence name, long value) { throw new UnsupportedOperationException(); }
    public static boolean SDL_SetNumberProperty(int props, CharSequence name, long value) { throw new UnsupportedOperationException(); }
    public static boolean SDL_SetBooleanProperty(int props, CharSequence name, boolean value) { throw new UnsupportedOperationException(); }
}
