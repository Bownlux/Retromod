// Compile-only stub of a fastutil type every host ships for src/legacyapi; never packaged.
package it.unimi.dsi.fastutil.ints;

public class Int2ObjectOpenHashMap<V> implements Int2ObjectMap<V> {
    public V get(int key) { throw new UnsupportedOperationException(); }
    public V put(int key, V value) { throw new UnsupportedOperationException(); }
    public V remove(int key) { throw new UnsupportedOperationException(); }
    public boolean containsKey(int key) { throw new UnsupportedOperationException(); }
}
