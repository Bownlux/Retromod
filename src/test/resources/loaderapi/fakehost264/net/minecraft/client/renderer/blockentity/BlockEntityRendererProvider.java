package net.minecraft.client.renderer.blockentity;

@FunctionalInterface
public interface BlockEntityRendererProvider<T, S> {
    Object create(Object context);
}
