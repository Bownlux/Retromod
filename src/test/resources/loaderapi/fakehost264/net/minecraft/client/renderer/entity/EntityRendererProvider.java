package net.minecraft.client.renderer.entity;

@FunctionalInterface
public interface EntityRendererProvider<T> {
    Object create(Object context);
}
