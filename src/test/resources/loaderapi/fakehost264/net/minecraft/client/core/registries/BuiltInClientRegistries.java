package net.minecraft.client.core.registries;

import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;

public final class BuiltInClientRegistries {
    public static final Registry<net.minecraft.client.renderer.entity.EntityRendererProvider<?>> ENTITY_RENDERER = new MappedRegistry<>();
    public static final Registry<net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider<?, ?>> BLOCK_ENTITY_RENDERER = new MappedRegistry<>();
    private BuiltInClientRegistries() {}
}
