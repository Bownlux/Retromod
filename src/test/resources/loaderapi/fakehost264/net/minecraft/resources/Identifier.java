package net.minecraft.resources;

public final class Identifier {
    private final String text;
    private Identifier(String text) { this.text = text; }
    public static Identifier fromNamespaceAndPath(String namespace, String path) { return new Identifier(namespace + ":" + path); }
    @Override public boolean equals(Object other) { return other instanceof Identifier id && id.text.equals(text); }
    @Override public int hashCode() { return text.hashCode(); }
    @Override public String toString() { return text; }
}
