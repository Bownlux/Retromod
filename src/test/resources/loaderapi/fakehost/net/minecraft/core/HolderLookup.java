package net.minecraft.core;

public interface HolderLookup<T> {
    interface Provider {
        java.util.Optional<?> lookup(net.minecraft.resources.ResourceKey<?> registry);
    }
}
