// Compile-only stub of an LWJGL type the 26.3 and newer clients ship, for src/legacyapi; never packaged.
package org.lwjgl.system;

public interface Pointer {
    // Not a compile-time constant on the host, so the stub keeps javac from inlining it.
    int POINTER_SIZE = Integer.parseInt("8");
}
