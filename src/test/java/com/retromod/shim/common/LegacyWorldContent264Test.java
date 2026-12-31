/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A 26.3 mod's fluid, structure start and biome calls run on 26.4's one-fluid, null-start and block-biome shapes. */
class LegacyWorldContent264Test {

    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        RetromodTransformer.getInstance().clearRedirectsForTesting();
    }

    @Test
    @DisplayName("Water's source state, its source fluid and a fluid tag check answer as 26.3 did")
    void fluids(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir);
        assertEquals("water source", run.call("mod/Calls", "sourceState").toString(), "getSource(false) is the source state");
        assertEquals("water", run.call("mod/Calls", "sourceFluid").toString(), "water is its own source fluid now");
        assertEquals(Boolean.TRUE, run.call("mod/Calls", "isWater"), "the tag check goes through the registry holder");
    }

    @Test
    @DisplayName("A missing structure start is invalid and is the old INVALID_START; a start with pieces is valid")
    void structureStarts(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir);
        assertNull(run.call("mod/Calls", "invalidStart"));
        assertEquals(Boolean.FALSE, run.call("mod/Calls", "valid", (Object) null));
        Object start = run.loadClass("net.minecraft.world.level.levelgen.structure.StructureStart").getConstructor(int.class).newInstance(2);
        assertEquals(Boolean.TRUE, run.call("mod/Calls", "valid", start));
    }

    @Test
    @DisplayName("Quart reads become block reads at the quart's first block, and the old manager reads the level")
    void quartBiomes(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir);
        Object level = run.loadClass("net.minecraft.world.level.Level").getConstructor().newInstance();
        assertEquals("biome at 4,8,12", run.call("mod/Calls", "noiseBiome", level).toString());
        assertEquals("biome at 5,6,7", run.call("mod/Calls", "managerBiome", level).toString());
    }

    @Test
    @DisplayName("An old dispense behavior extends the rebuilt base, and its registration goes to the rebuilt registry")
    void dispensers(@TempDir Path dir) throws Exception {
        Map<String, byte[]> old = BridgeHarness.compile(dir.resolve("old"), dispenserMod());
        Map<String, byte[]> mod = BridgeHarness.transform("26.4", LegacyDispensers264::register, BridgeHarness.only(old, "mod/"), Map.of());
        org.objectweb.asm.tree.ClassNode node = new org.objectweb.asm.tree.ClassNode();
        new org.objectweb.asm.ClassReader(mod.get("mod/Launch")).accept(node, 0);
        assertEquals(LegacyDispensers264.REBUILT + "LegacyDefaultDispenseItemBehavior", node.superName);
        assertTrue(BridgeHarness.calls(mod.get("mod/Register"), "register").contains(LegacyDispensers264.DISPENSERS
                + ".registerBehavior(Lnet/minecraft/world/level/ItemLike;L" + LegacyDispensers264.BEHAVIOR + ";)V"));
        assertFalse(BridgeHarness.calls(mod.get("mod/Register"), "register").stream().anyMatch(c -> c.contains("DispenserBlock")));
    }

    @Test
    @DisplayName("An old boat behavior places the boat on water, and anywhere else drops it with the plain click as 26.3 did")
    void boatDispense(@TempDir Path dir) throws Throwable {
        Map<String, String> oldSources = dispenserMod();
        oldSources.put("net/minecraft/world/entity/EntityType.java", "package net.minecraft.world.entity; public class EntityType<T> {}");
        oldSources.put("net/minecraft/core/dispenser/BoatDispenseItemBehavior.java", """
                package net.minecraft.core.dispenser;
                public class BoatDispenseItemBehavior extends DefaultDispenseItemBehavior {
                    public BoatDispenseItemBehavior(net.minecraft.world.entity.EntityType<?> type) {}
                }
                """);
        oldSources.put("mod/Boats.java", """
                package mod;
                public class Boats {
                    public static Object dispense(net.minecraft.core.dispenser.BlockSource source, net.minecraft.world.item.ItemStack stack) {
                        return new net.minecraft.core.dispenser.BoatDispenseItemBehavior(null).dispense(source, stack);
                    }
                }
                """);
        Map<String, byte[]> host = BridgeHarness.compile(dir.resolve("new"), dispenser264());
        Map<String, byte[]> old = BridgeHarness.compile(dir.resolve("old"), oldSources);
        BridgeHarness.Run run = new BridgeHarness.Run(host,
                BridgeHarness.transform("26.4", LegacyDispensers264::register, BridgeHarness.only(old, "mod/"), host));
        assertEquals("[boat, event 1000, smoke]", dispenseBoat(run, true));
        assertEquals("[dropped 1, event 1000, smoke, event 1000, smoke]", dispenseBoat(run, false),
                "26.3 handed the boat to a default behavior, which drops it, and played its own click, never the failure click");
    }

    private static String dispenseBoat(BridgeHarness.Run run, boolean water) throws Throwable {
        Object level = run.loadClass("net.minecraft.server.level.ServerLevel").getConstructor().newInstance();
        Object state = run.loadClass("net.minecraft.world.level.block.state.BlockState").getConstructor().newInstance();
        Class<?> sourceType = run.loadClass("net.minecraft.core.dispenser.BlockSource");
        Object source = sourceType.getConstructors()[0].newInstance(level, null, state, water);
        Object stack = run.loadClass("net.minecraft.world.item.ItemStack").getConstructor(int.class).newInstance(1);
        run.call("mod/Boats", "dispense", source, stack);
        return level.getClass().getField("events").get(level).toString();
    }

    // 26.4's dispenser pieces the rebuilt behaviors call, recording what each one does.
    private static Map<String, String> dispenser264() {
        Map<String, String> sources = new HashMap<>();
        sources.put("net/minecraft/core/Direction.java", "package net.minecraft.core; public enum Direction { NORTH }");
        sources.put("net/minecraft/core/BlockPos.java", "package net.minecraft.core; public class BlockPos {}");
        sources.put("net/minecraft/core/Position.java", "package net.minecraft.core; public interface Position {}");
        sources.put("net/minecraft/world/entity/EntityType.java", "package net.minecraft.world.entity; public class EntityType<T> {}");
        sources.put("net/minecraft/world/level/Level.java", "package net.minecraft.world.level; public class Level {}");
        sources.put("net/minecraft/server/level/ServerLevel.java", """
                package net.minecraft.server.level;
                public class ServerLevel extends net.minecraft.world.level.Level {
                    public final java.util.List<String> events = new java.util.ArrayList<>();
                    public void levelEvent(int type, net.minecraft.core.BlockPos pos, int data) { events.add("event " + type); }
                }
                """);
        sources.put("net/minecraft/world/item/ItemStack.java", """
                package net.minecraft.world.item;
                public class ItemStack {
                    public int count;
                    public ItemStack(int count) { this.count = count; }
                    public ItemStack split(int amount) { count -= amount; return new ItemStack(amount); }
                }
                """);
        sources.put("net/minecraft/world/level/block/state/properties/Property.java",
                "package net.minecraft.world.level.block.state.properties; public abstract class Property<T extends Comparable<T>> {}");
        sources.put("net/minecraft/world/level/block/state/properties/EnumProperty.java",
                "package net.minecraft.world.level.block.state.properties; public class EnumProperty<T extends Enum<T>> extends Property<T> {}");
        sources.put("net/minecraft/world/level/block/DispenserBlock.java", """
                package net.minecraft.world.level.block;
                public class DispenserBlock {
                    public static final net.minecraft.world.level.block.state.properties.EnumProperty<net.minecraft.core.Direction> FACING =
                            new net.minecraft.world.level.block.state.properties.EnumProperty<>();
                }
                """);
        sources.put("net/minecraft/world/level/block/state/BlockState.java", """
                package net.minecraft.world.level.block.state;
                public class BlockState {
                    @SuppressWarnings("unchecked")
                    public <T extends Comparable<T>> T getValue(net.minecraft.world.level.block.state.properties.Property<T> property) {
                        return (T) net.minecraft.core.Direction.NORTH;
                    }
                }
                """);
        sources.put("net/minecraft/core/dispenser/BlockSource.java", """
                package net.minecraft.core.dispenser;
                public record BlockSource(net.minecraft.server.level.ServerLevel level, net.minecraft.core.BlockPos pos,
                        net.minecraft.world.level.block.state.BlockState state, boolean water) {}
                """);
        sources.put("net/minecraft/core/dispenser/DispenseBehavior.java", """
                package net.minecraft.core.dispenser;
                import net.minecraft.world.item.ItemStack;
                public interface DispenseBehavior {
                    DispenseResult execute(BlockSource source, ItemStack stack);
                    static void playDefaultAnimation(BlockSource source, net.minecraft.core.Direction direction) { source.level().events.add("smoke"); }
                    static DispenseResult consumeWithRemainder(BlockSource source, ItemStack stack, ItemStack remainder) { return new DispenseResult.Success(stack); }
                    interface DispenseResult {
                        record Success(ItemStack remaining) implements DispenseResult {}
                        record Failure() implements DispenseResult {}
                    }
                }
                """);
        sources.put("net/minecraft/core/dispenser/DropItemDispenseBehavior.java", """
                package net.minecraft.core.dispenser;
                public class DropItemDispenseBehavior {
                    public static net.minecraft.core.Direction spawnItem(BlockSource source, net.minecraft.world.item.ItemStack stack) {
                        source.level().events.add("dropped " + stack.count);
                        return net.minecraft.core.Direction.NORTH;
                    }
                    public static void spawnItem(net.minecraft.world.level.Level level, net.minecraft.world.item.ItemStack stack, int accuracy,
                            net.minecraft.core.Direction direction, net.minecraft.core.Position position) {}
                }
                """);
        sources.put("net/minecraft/core/dispenser/PlaceBoatDispenseBehavior.java", """
                package net.minecraft.core.dispenser;
                public class PlaceBoatDispenseBehavior implements DispenseBehavior {
                    public static final PlaceBoatDispenseBehavior INSTANCE = new PlaceBoatDispenseBehavior();
                    public DispenseResult execute(BlockSource source, net.minecraft.world.item.ItemStack stack) {
                        if (!source.water()) return new DispenseResult.Failure();
                        source.level().events.add("boat");
                        stack.split(1);
                        return new DispenseResult.Success(stack);
                    }
                }
                """);
        return sources;
    }

    // 26.3's item dispenser API as a mod compiles against it.
    private static Map<String, String> dispenserMod() {
        Map<String, String> sources = new HashMap<>();
        sources.put("net/minecraft/world/level/ItemLike.java", "package net.minecraft.world.level; public interface ItemLike {}");
        sources.put("net/minecraft/world/item/ItemStack.java", "package net.minecraft.world.item; public class ItemStack {}");
        sources.put("net/minecraft/core/dispenser/BlockSource.java", "package net.minecraft.core.dispenser; public class BlockSource {}");
        sources.put("net/minecraft/core/dispenser/DispenseItemBehavior.java", """
                package net.minecraft.core.dispenser;
                public interface DispenseItemBehavior { net.minecraft.world.item.ItemStack dispense(BlockSource source, net.minecraft.world.item.ItemStack stack); }
                """);
        sources.put("net/minecraft/core/dispenser/DefaultDispenseItemBehavior.java", """
                package net.minecraft.core.dispenser;
                public class DefaultDispenseItemBehavior implements DispenseItemBehavior {
                    public final net.minecraft.world.item.ItemStack dispense(BlockSource source, net.minecraft.world.item.ItemStack stack) { return execute(source, stack); }
                    protected net.minecraft.world.item.ItemStack execute(BlockSource source, net.minecraft.world.item.ItemStack stack) { return stack; }
                }
                """);
        sources.put("net/minecraft/world/level/block/DispenserBlock.java", """
                package net.minecraft.world.level.block;
                public class DispenserBlock {
                    public static void registerBehavior(net.minecraft.world.level.ItemLike item, net.minecraft.core.dispenser.DispenseItemBehavior behavior) {}
                }
                """);
        sources.put("mod/Launch.java", """
                package mod;
                public class Launch extends net.minecraft.core.dispenser.DefaultDispenseItemBehavior {
                    @Override protected net.minecraft.world.item.ItemStack execute(net.minecraft.core.dispenser.BlockSource source, net.minecraft.world.item.ItemStack stack) { return stack; }
                }
                """);
        sources.put("mod/Register.java", """
                package mod;
                public class Register {
                    public static void register(net.minecraft.world.level.ItemLike item) {
                        net.minecraft.world.level.block.DispenserBlock.registerBehavior(item, new Launch());
                    }
                }
                """);
        return sources;
    }

    @Test
    @DisplayName("Lithostitched's read of VerticalAnchor.BOTTOM and TOP, private on 26.4, goes through bottom() and top()")
    void anchorConstants(@TempDir Path dir) throws Throwable {
        String anchor = "net/minecraft/world/level/levelgen/VerticalAnchor";
        Map<String, String> newer = new HashMap<>();
        newer.put(anchor + ".java", """
                package net.minecraft.world.level.levelgen;
                public record VerticalAnchor(int offset) {
                    private static final VerticalAnchor BOTTOM = new VerticalAnchor(0);
                    private static final VerticalAnchor TOP = new VerticalAnchor(-1);
                    public static VerticalAnchor bottom() { return BOTTOM; }
                    public static VerticalAnchor top() { return TOP; }
                }
                """);
        Map<String, String> older = new HashMap<>();
        older.put(anchor + ".java", """
                package net.minecraft.world.level.levelgen;
                public interface VerticalAnchor { VerticalAnchor BOTTOM = null; VerticalAnchor TOP = null; }
                """);
        older.put("mod/Anchors.java", """
                package mod;
                import net.minecraft.world.level.levelgen.VerticalAnchor;
                public class Anchors {
                    public static Object bottom() { return VerticalAnchor.BOTTOM; }
                    public static Object top() { return VerticalAnchor.TOP; }
                }
                """);
        Map<String, byte[]> host = BridgeHarness.compile(dir.resolve("new"), newer);
        Map<String, byte[]> old = BridgeHarness.compile(dir.resolve("old"), older);
        Map<String, byte[]> mod = BridgeHarness.transform("26.4", LegacyWorldContent264::register, BridgeHarness.only(old, "mod/"), host);
        BridgeHarness.Run run = new BridgeHarness.Run(host, mod);
        assertSame(run.call(anchor, "bottom"), run.call("mod/Anchors", "bottom"));
        assertSame(run.call(anchor, "top"), run.call("mod/Anchors", "top"));
    }

    private static BridgeHarness.Run run(Path dir) throws Exception {
        Map<String, byte[]> host = BridgeHarness.compile(dir.resolve("new"), host(true));
        Map<String, byte[]> old = BridgeHarness.compile(dir.resolve("old"), oldMod());
        Map<String, byte[]> mod = BridgeHarness.transform("26.4", LegacyWorldContent264::register, BridgeHarness.only(old, "mod/"), host);
        return new BridgeHarness.Run(host, mod);
    }

    private static Map<String, String> oldMod() {
        Map<String, String> sources = host(false);
        sources.put("mod/Calls.java", """
                package mod;
                import net.minecraft.tags.TagKey;
                import net.minecraft.world.level.Level;
                import net.minecraft.world.level.levelgen.structure.StructureStart;
                import net.minecraft.world.level.material.Fluids;
                public class Calls {
                    public static Object sourceState() { return Fluids.WATER.getSource(false); }
                    public static Object sourceFluid() { return Fluids.WATER.getSource(); }
                    public static boolean isWater() { return Fluids.WATER.is(new TagKey<>("minecraft:water")); }
                    public static Object invalidStart() { return StructureStart.INVALID_START; }
                    public static boolean valid(StructureStart start) { return start.isValid(); }
                    public static Object noiseBiome(Level level) { return level.getNoiseBiome(1, 2, 3); }
                    public static Object managerBiome(Level level) { return level.getBiomeManager().getBiome(5, 6, 7); }
                }
                """);
        return sources;
    }

    // 26.3 (source and flowing fluids, empty starts, quart biomes, a biome manager) or 26.4 (one fluid, null starts, block biomes).
    private static Map<String, String> host(boolean is264) {
        Map<String, String> sources = new HashMap<>();
        sources.put("net/minecraft/tags/TagKey.java", "package net.minecraft.tags; public record TagKey<T>(String id) {}");
        sources.put("net/minecraft/core/Holder.java", """
                package net.minecraft.core;
                public interface Holder<T> {
                    boolean is(net.minecraft.tags.TagKey<T> tag);
                    class Reference<T> implements Holder<T> {
                        public boolean is(net.minecraft.tags.TagKey<T> tag) { return tag.id().equals("minecraft:water"); }
                    }
                    record Named<T>(String name) implements Holder<T> {
                        public boolean is(net.minecraft.tags.TagKey<T> tag) { return false; }
                        public String toString() { return name; }
                    }
                }
                """);
        sources.put("net/minecraft/core/QuartPos.java", """
                package net.minecraft.core;
                public final class QuartPos {
                    public static int toBlock(int quart) { return quart << 2; }
                    public static int fromBlock(int block) { return block >> 2; }
                }
                """);
        sources.put("net/minecraft/world/level/material/FluidState.java",
                "package net.minecraft.world.level.material; public record FluidState(String name) { public String toString() { return name; } }");
        sources.put("net/minecraft/world/level/material/Fluid.java", """
                package net.minecraft.world.level.material;
                public abstract class Fluid {
                    public net.minecraft.core.Holder.Reference<Fluid> builtInRegistryHolder() { return new net.minecraft.core.Holder.Reference<>(); }
                    public final FluidState defaultFluidState() { return new FluidState(this + " default"); }
                    %s
                }
                """.formatted(is264 ? "" : "public boolean is(net.minecraft.tags.TagKey<Fluid> tag) { return true; }"));
        sources.put("net/minecraft/world/level/material/FlowingFluid.java", """
                package net.minecraft.world.level.material;
                public abstract class FlowingFluid extends Fluid {
                    %s
                }
                """.formatted(is264 ? "public FluidState getSource() { return new FluidState(this + \" source\"); }"
                : "public abstract Fluid getSource(); public FluidState getSource(boolean falling) { return null; }"));
        sources.put("net/minecraft/world/level/material/WaterFluid.java", """
                package net.minecraft.world.level.material;
                public class WaterFluid extends FlowingFluid {
                    %s
                    public String toString() { return "water"; }
                }
                """.formatted(is264 ? "" : "public Fluid getSource() { return this; }"));
        sources.put("net/minecraft/world/level/material/Fluids.java", """
                package net.minecraft.world.level.material;
                public class Fluids { public static final FlowingFluid WATER = new WaterFluid(); }
                """);
        sources.put("net/minecraft/world/level/levelgen/structure/StructureStart.java", """
                package net.minecraft.world.level.levelgen.structure;
                public final class StructureStart {
                    %s
                    private final java.util.List<Object> pieces = new java.util.ArrayList<>();
                    public StructureStart(int pieces) { for (int i = 0; i < pieces; i++) this.pieces.add(i); }
                    public java.util.List<?> getPieces() { return pieces; }
                }
                """.formatted(is264 ? "" : "public static final StructureStart INVALID_START = new StructureStart(0); public boolean isValid() { return !pieces.isEmpty(); }"));
        sources.put("net/minecraft/world/level/biome/Biome.java", "package net.minecraft.world.level.biome; public class Biome {}");
        sources.put("net/minecraft/world/level/biome/NoiseBiomeResolver.java", """
                package net.minecraft.world.level.biome;
                public interface NoiseBiomeResolver { net.minecraft.core.Holder<Biome> getNoiseBiome(int x, int y, int z); }
                """);
        sources.put("net/minecraft/world/level/biome/BiomeManager.java", """
                package net.minecraft.world.level.biome;
                import net.minecraft.core.Holder;
                public class BiomeManager {
                    public BiomeManager(NoiseBiomeResolver source, long seed) {}
                    public Holder<Biome> getBiome(int x, int y, int z) { return null; }
                    public Holder<Biome> getNoiseBiome(int x, int y, int z) { return null; }
                }
                """);
        sources.put("net/minecraft/world/level/LevelReader.java", """
                package net.minecraft.world.level;
                import net.minecraft.core.Holder;
                import net.minecraft.world.level.biome.Biome;
                public interface LevelReader {
                    %s
                }
                """.formatted(is264
                ? "default Holder<Biome> getBiome(int x, int y, int z) { return new Holder.Named<>(\"biome at \" + x + \",\" + y + \",\" + z); }"
                        + " Holder<Biome> getUncachedBiome(int x, int y, int z);"
                : "Holder<Biome> getNoiseBiome(int x, int y, int z); net.minecraft.world.level.biome.BiomeManager getBiomeManager();"));
        sources.put("net/minecraft/world/level/Level.java", """
                package net.minecraft.world.level;
                public class Level implements LevelReader {
                    %s
                }
                """.formatted(is264 ? "public net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome> getUncachedBiome(int x, int y, int z) { return null; }"
                : "public net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome> getNoiseBiome(int x, int y, int z) { return null; }"
                        + " public net.minecraft.world.level.biome.BiomeManager getBiomeManager() { return null; }"));
        return sources;
    }
}
