/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** The rebuilt fuel table reads, run against compiled stand-ins for a 26.4 host whose fuel times depend on the furnace. */
class LegacyFuelValueReadsRuntimeTest {

    private static final Path COMPILED = Path.of("target", "legacyapi-classes");
    private static final String READS = "com/retromod/legacyapi/minecraft/world/level/block/entity/LegacyFuelValueReads";
    private static final int FURNACE_TIME = 1600;
    private static final int FAST_TIME = 800;

    private BridgeHarness.Run run;

    @BeforeEach
    void loadHost(@TempDir Path dir) throws Exception {
        Map<String, byte[]> reads = Map.of(READS, Files.readAllBytes(COMPILED.resolve(READS + ".class")));
        run = new BridgeHarness.Run(BridgeHarness.compile(dir, HOST), reads);
    }

    @Test
    @DisplayName("a table bound to a blast furnace reads coal with that furnace's block, so it gets the fast time")
    void furnaceBoundTableReadsTheFurnacesBlock() throws Throwable {
        Object furnace = run.call("fixture/Fuels", "blastFurnace");

        assertEquals(FAST_TIME, burnDuration(run.call("fixture/Fuels", "tableOf", furnace), run.call("fixture/Fuels", "coal")),
                "26.4 halves coal's burn time in a fast-cooking furnace");
        assertSame(furnace, run.call("fixture/Fuels", "lastBlockEntity"), "the read names the furnace as its block entity");
    }

    @Test
    @DisplayName("a table bound to a level reads coal as a plain furnace would")
    void levelBoundTableReadsAPlainFurnace() throws Throwable {
        Object table = run.call("fixture/Fuels", "tableOf", run.call("fixture/Fuels", "serverLevel"));

        assertEquals(FURNACE_TIME, burnDuration(table, run.call("fixture/Fuels", "coal")));
    }

    @Test
    @DisplayName("a fixed burn time stays fixed in every table")
    void constantFuelStaysConstant() throws Throwable {
        Object planks = run.call("fixture/Fuels", "fixed", 300);
        Object blastTable = run.call("fixture/Fuels", "tableOf", run.call("fixture/Fuels", "blastFurnace"));
        Object levelTable = run.call("fixture/Fuels", "tableOf", run.call("fixture/Fuels", "serverLevel"));

        assertEquals(300, burnDuration(blastTable, planks));
        assertEquals(300, burnDuration(levelTable, planks));
        assertEquals(300, burnDuration(null, planks), "a number needs no world");
    }

    private int burnDuration(Object table, Object stack) throws Throwable {
        return (Integer) run.call(READS, "burnDuration", table, stack);
    }

    /** Stand-ins for the host types the reads use, a provider that halves coal in a fast-cooking furnace, and a fixture. */
    private static final Map<String, String> HOST = Map.ofEntries(
            Map.entry("it/unimi/dsi/fastutil/objects/Object2IntSortedMap.java",
                    "package it.unimi.dsi.fastutil.objects; public interface Object2IntSortedMap<K> {}"),
            Map.entry("net/minecraft/core/Vec3i.java", """
                    package net.minecraft.core;
                    public class Vec3i {
                        public final int x, y, z;
                        public Vec3i(int x, int y, int z) { this.x = x; this.y = y; this.z = z; }
                    }"""),
            Map.entry("net/minecraft/core/BlockPos.java", """
                    package net.minecraft.core;
                    public class BlockPos extends Vec3i {
                        public static final BlockPos ZERO = new BlockPos(0, 0, 0);
                        public BlockPos(int x, int y, int z) { super(x, y, z); }
                    }"""),
            Map.entry("net/minecraft/world/phys/Vec3.java", """
                    package net.minecraft.world.phys;
                    public final class Vec3 {
                        public static final Vec3 ZERO = new Vec3(0, 0, 0);
                        public final double x, y, z;
                        public Vec3(double x, double y, double z) { this.x = x; this.y = y; this.z = z; }
                        public static Vec3 atCenterOf(net.minecraft.core.Vec3i pos) { return new Vec3(pos.x + 0.5, pos.y + 0.5, pos.z + 0.5); }
                    }"""),
            Map.entry("net/minecraft/util/RandomSource.java", """
                    package net.minecraft.util;
                    public interface RandomSource { static RandomSource create() { return new RandomSource() {}; } }"""),
            Map.entry("net/minecraft/util/context/ContextKey.java",
                    "package net.minecraft.util.context; public final class ContextKey<T> {}"),
            Map.entry("net/minecraft/util/context/ContextKeySet.java",
                    "package net.minecraft.util.context; public final class ContextKeySet {}"),
            Map.entry("net/minecraft/world/level/Level.java", "package net.minecraft.world.level; public class Level {}"),
            Map.entry("net/minecraft/server/level/ServerLevel.java",
                    "package net.minecraft.server.level; public class ServerLevel extends net.minecraft.world.level.Level {}"),
            Map.entry("net/minecraft/world/entity/SlotProvider.java",
                    "package net.minecraft.world.entity; public interface SlotProvider {}"),
            Map.entry("net/minecraft/world/level/block/state/BlockState.java", """
                    package net.minecraft.world.level.block.state;
                    public final class BlockState {
                        private final net.minecraft.world.level.block.Block block;
                        public BlockState(net.minecraft.world.level.block.Block block) { this.block = block; }
                        public net.minecraft.world.level.block.Block getBlock() { return block; }
                    }"""),
            Map.entry("net/minecraft/world/level/block/Block.java", """
                    package net.minecraft.world.level.block;
                    public class Block {
                        private final net.minecraft.world.level.block.state.BlockState state = new net.minecraft.world.level.block.state.BlockState(this);
                        public net.minecraft.world.level.block.state.BlockState defaultBlockState() { return state; }
                    }"""),
            Map.entry("net/minecraft/world/level/block/Blocks.java", """
                    package net.minecraft.world.level.block;
                    public final class Blocks {
                        public static final Block FURNACE = new Block();
                        public static final Block BLAST_FURNACE = new Block();
                        public static final Block SMOKER = new Block();
                    }"""),
            Map.entry("net/minecraft/world/level/block/entity/BlockEntity.java", """
                    package net.minecraft.world.level.block.entity;
                    import net.minecraft.core.BlockPos;
                    import net.minecraft.world.level.Level;
                    import net.minecraft.world.level.block.state.BlockState;
                    public class BlockEntity {
                        private final BlockPos pos;
                        private final BlockState state;
                        private Level level;
                        public BlockEntity(BlockPos pos, BlockState state) { this.pos = pos; this.state = state; }
                        public Level getLevel() { return level; }
                        public void setLevel(Level level) { this.level = level; }
                        public BlockState getBlockState() { return state; }
                        public BlockPos getBlockPos() { return pos; }
                    }"""),
            Map.entry("net/minecraft/world/level/block/entity/FurnaceBlockEntity.java", """
                    package net.minecraft.world.level.block.entity;
                    public class FurnaceBlockEntity extends BlockEntity implements net.minecraft.world.entity.SlotProvider {
                        public FurnaceBlockEntity(net.minecraft.core.BlockPos pos, net.minecraft.world.level.block.state.BlockState state) { super(pos, state); }
                    }"""),
            Map.entry("net/minecraft/world/level/block/entity/BlastFurnaceBlockEntity.java", """
                    package net.minecraft.world.level.block.entity;
                    public class BlastFurnaceBlockEntity extends BlockEntity implements net.minecraft.world.entity.SlotProvider {
                        public BlastFurnaceBlockEntity(net.minecraft.core.BlockPos pos, net.minecraft.world.level.block.state.BlockState state) { super(pos, state); }
                    }"""),
            Map.entry("net/minecraft/world/level/storage/loot/LootParams.java", """
                    package net.minecraft.world.level.storage.loot;
                    import net.minecraft.util.context.ContextKey;
                    import java.util.HashMap;
                    import java.util.Map;
                    public final class LootParams {
                        final Map<ContextKey<?>, Object> values;
                        LootParams(Map<ContextKey<?>, Object> values) { this.values = values; }
                        public static final class Builder {
                            private final Map<ContextKey<?>, Object> values = new HashMap<>();
                            public Builder(net.minecraft.server.level.ServerLevel level) {}
                            public <T> Builder withParameter(ContextKey<T> key, T value) { values.put(key, value); return this; }
                            public LootParams create(net.minecraft.util.context.ContextKeySet set) { return new LootParams(values); }
                        }
                    }"""),
            Map.entry("net/minecraft/world/level/storage/loot/LootContext.java", """
                    package net.minecraft.world.level.storage.loot;
                    public final class LootContext {
                        private final LootParams params;
                        LootContext(LootParams params) { this.params = params; }
                        public Object getParameter(net.minecraft.util.context.ContextKey<?> key) { return params.values.get(key); }
                        public static final class Builder {
                            private final LootParams params;
                            public Builder(LootParams params) { this.params = params; }
                            public Builder withOptionalRandomSource(net.minecraft.util.RandomSource random) { return this; }
                            public LootContext create(java.util.Optional<?> sequence) { return new LootContext(params); }
                        }
                    }"""),
            Map.entry("net/minecraft/world/level/storage/loot/parameters/LootContextParams.java", """
                    package net.minecraft.world.level.storage.loot.parameters;
                    import net.minecraft.util.context.ContextKey;
                    public final class LootContextParams {
                        public static final ContextKey<net.minecraft.world.level.block.state.BlockState> BLOCK_STATE = new ContextKey<>();
                        public static final ContextKey<net.minecraft.world.level.block.entity.BlockEntity> BLOCK_ENTITY = new ContextKey<>();
                        public static final ContextKey<net.minecraft.world.phys.Vec3> ORIGIN = new ContextKey<>();
                        public static final ContextKey<net.minecraft.world.entity.SlotProvider> CONTAINER = new ContextKey<>();
                    }"""),
            Map.entry("net/minecraft/world/level/storage/loot/parameters/LootContextParamSets.java", """
                    package net.minecraft.world.level.storage.loot.parameters;
                    public final class LootContextParamSets {
                        public static final net.minecraft.util.context.ContextKeySet CONTAINER_PROCESS = new net.minecraft.util.context.ContextKeySet();
                    }"""),
            Map.entry("net/minecraft/world/level/storage/loot/providers/number/ints/ResolvableInt.java", """
                    package net.minecraft.world.level.storage.loot.providers.number.ints;
                    public interface ResolvableInt {
                        int get(net.minecraft.world.level.storage.loot.LootContext context, int fallback);
                        record Constant(int value) implements ResolvableInt {
                            public int get(net.minecraft.world.level.storage.loot.LootContext context, int fallback) { return value; }
                        }
                    }"""),
            Map.entry("net/minecraft/world/item/component/CookingFuel.java", """
                    package net.minecraft.world.item.component;
                    public record CookingFuel(net.minecraft.world.level.storage.loot.providers.number.ints.ResolvableInt burnTime) {}"""),
            Map.entry("net/minecraft/core/component/DataComponentType.java",
                    "package net.minecraft.core.component; public final class DataComponentType<T> {}"),
            Map.entry("net/minecraft/core/component/DataComponents.java", """
                    package net.minecraft.core.component;
                    public final class DataComponents {
                        public static final DataComponentType<net.minecraft.world.item.component.CookingFuel> COOKING_FUEL = new DataComponentType<>();
                    }"""),
            Map.entry("net/minecraft/world/item/ItemStack.java", """
                    package net.minecraft.world.item;
                    public final class ItemStack {
                        private final net.minecraft.world.item.component.CookingFuel fuel;
                        public ItemStack(net.minecraft.world.item.component.CookingFuel fuel) { this.fuel = fuel; }
                        public boolean isEmpty() { return false; }
                        public Object get(net.minecraft.core.component.DataComponentType<?> type) {
                            return type == net.minecraft.core.component.DataComponents.COOKING_FUEL ? fuel : null;
                        }
                    }"""),
            Map.entry("fixture/FastCookingTime.java", """
                    package fixture;
                    import net.minecraft.world.level.block.Block;
                    import net.minecraft.world.level.block.Blocks;
                    import net.minecraft.world.level.block.state.BlockState;
                    import net.minecraft.world.level.storage.loot.LootContext;
                    import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
                    import net.minecraft.world.level.storage.loot.providers.number.ints.ResolvableInt;
                    /** Coal's 26.4 time provider: 1600 ticks, halved when the block state is a fast-cooking furnace. */
                    public final class FastCookingTime implements ResolvableInt {
                        static LootContext last;
                        public int get(LootContext context, int fallback) {
                            last = context;
                            Block block = ((BlockState) context.getParameter(LootContextParams.BLOCK_STATE)).getBlock();
                            boolean fast = block == Blocks.BLAST_FURNACE || block == Blocks.SMOKER;
                            return fast ? 800 : 1600;
                        }
                    }"""),
            Map.entry("fixture/Fuels.java", """
                    package fixture;
                    import java.util.function.Supplier;
                    import net.minecraft.core.BlockPos;
                    import net.minecraft.server.level.ServerLevel;
                    import net.minecraft.world.item.ItemStack;
                    import net.minecraft.world.item.component.CookingFuel;
                    import net.minecraft.world.level.block.Blocks;
                    import net.minecraft.world.level.block.entity.BlastFurnaceBlockEntity;
                    import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
                    import net.minecraft.world.level.storage.loot.providers.number.ints.ResolvableInt;
                    public final class Fuels {
                        public static ItemStack coal() { return new ItemStack(new CookingFuel(new FastCookingTime())); }
                        public static ItemStack fixed(int ticks) { return new ItemStack(new CookingFuel(new ResolvableInt.Constant(ticks))); }
                        public static ServerLevel serverLevel() { return new ServerLevel(); }
                        /** A blast furnace standing in a server world. */
                        public static BlastFurnaceBlockEntity blastFurnace() {
                            BlastFurnaceBlockEntity furnace = new BlastFurnaceBlockEntity(new BlockPos(4, 64, -2), Blocks.BLAST_FURNACE.defaultBlockState());
                            furnace.setLevel(new ServerLevel());
                            return furnace;
                        }
                        /** An old fuel table bound to {@code owner}, as Retromod's table hands it out. */
                        public static Supplier<Object> tableOf(Object owner) { return () -> owner; }
                        public static Object lastBlockEntity() { return FastCookingTime.last.getParameter(LootContextParams.BLOCK_ENTITY); }
                    }"""));
}
