package net.minecraft.resources;

public final class ResourceKey<T> {
    private final Identifier id;
    public ResourceKey(Identifier id) { this.id = id; }
    public Identifier identifier() { return id; }
}
