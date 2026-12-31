/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.world.level.block.entity;

import it.unimi.dsi.fastutil.objects.Object2IntSortedMap;
import java.util.Optional;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.SlotProvider;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CookingFuel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.level.storage.loot.providers.number.ints.ResolvableInt;
import net.minecraft.world.phys.Vec3;

/** The 26.1 fuel table reads on hosts that keep fuel in the {@code cooking_fuel} item component, from 26.3. */
public final class LegacyFuelValueReads {

    private LegacyFuelValueReads() {}

    /** Old {@code FuelValues.isFuel(stack)}: whether the stack's item burns. */
    public static boolean isFuel(Object values, ItemStack stack) {
        return stack.get(DataComponents.COOKING_FUEL) != null;
    }

    /** Old {@code FuelValues.burnDuration(stack)}: the burn time in the table's furnace or a plain one, or 0 for no fuel. */
    public static int burnDuration(Object values, ItemStack stack) {
        if (stack.isEmpty()) return 0;
        CookingFuel fuel = stack.get(DataComponents.COOKING_FUEL);
        if (fuel == null) return 0;
        ResolvableInt time = fuel.burnTime();
        // A number needs no world, so it also answers on a client; old mods' fuels are numbers.
        if (time instanceof ResolvableInt.Constant constant) return constant.value();
        // A named provider, as every vanilla fuel is on 26.4, is computed for a furnace in a server world.
        Object owner = values instanceof Supplier<?> table ? table.get() : null;
        // A table bound to a furnace reads with the same block, block entity, position and slots as that furnace's own
        // read, so a blast furnace or smoker gets its faster time.
        if (owner instanceof BlockEntity furnace && owner instanceof SlotProvider slots
                && furnace.getLevel() instanceof ServerLevel server) {
            return burnTime(time, server, furnace.getBlockState(), furnace, Vec3.atCenterOf(furnace.getBlockPos()), slots);
        }
        if (!(owner instanceof ServerLevel server)) return 0;
        FurnaceBlockEntity furnace = new FurnaceBlockEntity(BlockPos.ZERO, Blocks.FURNACE.defaultBlockState());
        return burnTime(time, server, Blocks.FURNACE.defaultBlockState(), furnace, Vec3.ZERO, furnace);
    }

    /** The provider's value for a furnace with this block, block entity, position and slots. */
    private static int burnTime(ResolvableInt time, ServerLevel server, BlockState state, BlockEntity furnace, Vec3 origin,
            SlotProvider slots) {
        LootParams params = new LootParams.Builder(server)
                .withParameter(LootContextParams.BLOCK_STATE, state)
                .withParameter(LootContextParams.BLOCK_ENTITY, furnace)
                .withParameter(LootContextParams.ORIGIN, origin)
                .withParameter(LootContextParams.CONTAINER, slots)
                .create(LootContextParamSets.CONTAINER_PROCESS);
        // A random of its own, so a read never advances the world's.
        return time.get(new LootContext.Builder(params).withOptionalRandomSource(RandomSource.create()).create(Optional.empty()), 0);
    }

    /** The old builder's {@code values} field, which old mods widen and edit: the builder's own table of items to burn times. */
    public static Object2IntSortedMap<?> builderValues(Object builder) {
        return (Object2IntSortedMap<?>) ((Supplier<?>) builder).get();
    }
}
