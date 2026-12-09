package net.minecraft;

/** Identifier, by its intermediary name. */
public final class class_2960 {
    private final String namespace;
    private final String path;

    private class_2960(String namespace, String path) {
        this.namespace = namespace;
        this.path = path;
    }

    public static class_2960 method_60655(String namespace, String path) { return new class_2960(namespace, path); }

    @Override public String toString() { return namespace + ":" + path; }
    @Override public boolean equals(Object o) { return o instanceof class_2960 other && toString().equals(other.toString()); }
    @Override public int hashCode() { return toString().hashCode(); }
}
