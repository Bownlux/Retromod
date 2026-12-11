package net.minecraft.core.registries;

import net.minecraft.core.DefaultedRegistry;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;

public final class BuiltInRegistries {
    public static final DefaultedRegistry<net.minecraft.world.entity.EntityType<?>> ENTITY_TYPE = new MappedRegistry<>();
    public static final Registry<net.minecraft.world.level.block.entity.BlockEntityType<?>> BLOCK_ENTITY_TYPE = new MappedRegistry<>();
    public static final Registry<net.minecraft.commands.arguments.SerializableArgument.Type<?>> COMMAND_ARGUMENT_TYPE = new MappedRegistry<>();
    private BuiltInRegistries() {}
}
