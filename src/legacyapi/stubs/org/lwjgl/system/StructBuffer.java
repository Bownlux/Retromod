// Compile-only stub of an LWJGL type the 26.3 and newer clients ship, for src/legacyapi; never packaged.
package org.lwjgl.system;

// get(int) erases to Struct on the host, so calls on a struct buffer link only through this generic shape.
public abstract class StructBuffer<T extends Struct<T>, SELF extends StructBuffer<T, SELF>> {
    public T get(int index) { throw new UnsupportedOperationException(); }
}
