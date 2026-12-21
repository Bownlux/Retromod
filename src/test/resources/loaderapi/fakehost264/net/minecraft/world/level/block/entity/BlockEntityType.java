package net.minecraft.world.level.block.entity;

public final class BlockEntityType<T> {
    private final String name;
    public BlockEntityType(String name) { this.name = name; }
    @Override public String toString() { return name; }
}
