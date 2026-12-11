package net.minecraft.world.entity;

public final class EntityType<T> {
    private final String name;
    public EntityType(String name) { this.name = name; }
    @Override public String toString() { return name; }
}
