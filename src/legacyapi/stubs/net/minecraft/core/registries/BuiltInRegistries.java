// Compile-only stub of a Forge 26.2 and 26.3 host type for src/legacyapi; never packaged.
package net.minecraft.core.registries;

import net.minecraft.core.DefaultedRegistry;
import net.minecraft.world.level.block.Block;

public class BuiltInRegistries {
    public static final net.minecraft.core.Registry<net.minecraft.commands.arguments.SerializableArgument.Type<?>> COMMAND_ARGUMENT_TYPE = null;
    public static final DefaultedRegistry<net.minecraft.world.entity.npc.villager.VillagerType> VILLAGER_TYPE = null;
    public static final DefaultedRegistry<net.minecraft.world.entity.npc.villager.VillagerProfession> VILLAGER_PROFESSION = null;
    public static final DefaultedRegistry<Block> BLOCK = null;
    public static final net.minecraft.core.Registry<net.minecraft.sounds.SoundEvent> SOUND_EVENT = null;
    public static final DefaultedRegistry<net.minecraft.world.entity.EntityType<?>> ENTITY_TYPE = null;
    public static final net.minecraft.core.component.DataComponentInitializers DATA_COMPONENT_INITIALIZERS = null;
    public static final net.minecraft.core.Registry<net.minecraft.world.level.gamerules.GameRule<?>> GAME_RULE = null;
    // 26.4 and newer.
    public static final net.minecraft.core.Registry<com.mojang.serialization.MapCodec<? extends net.minecraft.world.level.levelgen.structure.templatesystem.RuleTest>> RULE_TEST_TYPE = null;
    public static final net.minecraft.core.DefaultedRegistry<net.minecraft.world.level.gameevent.GameEvent> GAME_EVENT = null;
    public static <T> net.minecraft.core.HolderGetter<T> acquireBootstrapRegistrationLookup(net.minecraft.core.Registry<T> registry) { throw new UnsupportedOperationException(); }
    private BuiltInRegistries() {}
    public static final net.minecraft.core.DefaultedRegistry<net.minecraft.world.item.Item> ITEM = null;
    public static final net.minecraft.core.Registry<net.minecraft.world.level.block.entity.BlockEntityType<?>> BLOCK_ENTITY_TYPE = null;
    public static final net.minecraft.core.DefaultedRegistry<net.minecraft.world.level.material.Fluid> FLUID = null;
    public static final net.minecraft.core.Registry<? extends net.minecraft.core.Registry<?>> REGISTRY = null;
    public static final net.minecraft.core.Registry<net.minecraft.core.particles.ParticleType<?>> PARTICLE_TYPE = null;
    public static final net.minecraft.core.Registry<net.minecraft.world.inventory.MenuType<?>> MENU = null;
}
