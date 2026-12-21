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

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A 26.3 mod's own fluid classes build, answer and spread as one 26.4 fluid, and its vanilla fluid calls still run. */
class LegacyModFluids264Test {

    private static final String MATERIAL = "net.minecraft.world.level.material.";
    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        RetromodTransformer.getInstance().clearRedirectsForTesting();
    }

    @Test
    @DisplayName("An old flowing fluid builds without 26.3's constructor and moves onto the rebuilt base")
    void anOldFlowingFluidBuilds(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir);
        Object source = newFluid(run, "mod.GooFluid$Source");
        Object flowing = newFluid(run, "mod.GooFluid$Flowing");
        assertEquals(LegacyModFluids264.FLOWING_BASE, superOf(run, "mod/GooFluid"));
        assertEquals("[level, source]", run.loadClass(MATERIAL + "Fluid").getMethod("propertyNames").invoke(flowing).toString(),
                "the flowing form's own level property gives way to the one 26.4's fluid has");
        assertTrue(run.loadClass(MATERIAL + "Fluid").isInstance(source));
    }

    @Test
    @DisplayName("Source and level answers come from the state, so the source fluid's flowing states spread as 26.4's do")
    void oneFluidAnswersFromItsState(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir);
        Object source = newFluid(run, "mod.GooFluid$Source");
        Object full = call(run, source, "defaultFluidState");
        Object three = run.loadClass(MATERIAL + "FlowingFluid").getMethod("getFlowing", int.class).invoke(source, 3);
        assertEquals(Boolean.TRUE, call(run, full, "isSource"));
        assertEquals(8, call(run, full, "getAmount"));
        assertEquals(Boolean.FALSE, call(run, three, "isSource"), "26.3's source form answered true for every state");
        assertEquals(3, call(run, three, "getAmount"), "and 8 for every amount");
    }

    @Test
    @DisplayName("26.4's bucket and replacement questions reach the old overrides")
    void bucketAndReplacement(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir);
        Object source = newFluid(run, "mod.GooFluid$Source");
        Field bucket = run.loadClass("mod.GooFluid").getField("BUCKET");
        Class<?> item = run.loadClass("net.minecraft.world.item.Item");
        bucket.set(null, item.getConstructor(String.class).newInstance("goo_bucket"));
        assertEquals("minecraft:goo_bucket", newBucket(run, source).toString(), "the old item becomes its id");
        bucket.set(null, null);
        assertEquals("minecraft:air", newBucket(run, source).toString(), "no item is no bucket, as 26.4 says it");

        Object state = call(run, source, "defaultFluidState");
        Method replace = run.loadClass(MATERIAL + "FluidState").getMethod("canBeReplacedWith",
                run.loadClass("net.minecraft.world.level.BlockGetter"), run.loadClass("net.minecraft.core.BlockPos"),
                run.loadClass(MATERIAL + "FluidState"), run.loadClass("net.minecraft.core.Direction"));
        Object water = call(run, run.loadClass(MATERIAL + "Fluids").getField("WATER").get(null), "defaultFluidState");
        assertEquals(Boolean.TRUE, replace.invoke(state, null, null, water, direction(run, "DOWN")), "the old answer: from above");
        assertEquals(Boolean.FALSE, replace.invoke(state, null, null, water, direction(run, "UP")));
        assertEquals(Boolean.FALSE, replace.invoke(state, null, null, state, direction(run, "DOWN")), "never by its own source");
    }

    @Test
    @DisplayName("Drag, fog and fall answers follow the fluid's tags, as 26.3 decided them")
    void settingsFollowTags(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir);
        Object source = newFluid(run, "mod.GooFluid$Source");
        assertEquals(0.91F, call(run, source, "getDrag"), "before tags are bound, the fluid is neither water nor lava");
        tag(run, source, Set.of());
        assertEquals(0.91F, call(run, source, "getDrag"), "a fluid in neither tag slows a flying mob as air did on 26.3");
        assertEquals(1.0F, call(run, source, "getFallDistanceMultiplier"), "and keeps the whole fall, where 26.4's default cancels it");
        assertEquals("NONE", call(run, source, "getFogType").toString());
        tag(run, source, Set.of("minecraft:water"));
        assertEquals(0.8F, call(run, source, "getDrag"), "a fluid in the water tag drags like water");
        assertEquals("WATER", call(run, source, "getFogType").toString());
        assertEquals(Boolean.TRUE, call(run, source, "getUseCameraPositionForFogDetection"));
        tag(run, source, Set.of("minecraft:lava"));
        assertEquals(0.5F, call(run, source, "getFallDistanceMultiplier"), "and one in the lava tag keeps half a fall, as lava");
        assertEquals("LAVA", call(run, source, "getFogType").toString());
    }

    @Test
    @DisplayName("Mobs may path through an old fluid's block unless the fluid is in the lava tag, as on 26.3")
    void pathfindingFollowsTheLavaTag(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir);
        Object source = newFluid(run, "mod.GooFluid$Source");
        assertEquals(Boolean.TRUE, call(run, source, "isPathfindable"), "before tags are bound, the fluid is not lava");
        tag(run, source, Set.of());
        assertEquals(Boolean.TRUE, call(run, source, "isPathfindable"), "26.4's default settings would say false");
        tag(run, source, Set.of("minecraft:water"));
        assertEquals(Boolean.TRUE, call(run, source, "isPathfindable"));
        tag(run, source, Set.of("minecraft:lava"));
        assertEquals(Boolean.FALSE, call(run, source, "isPathfindable"));
    }

    @Test
    @DisplayName("An old plain fluid builds, keeps its own answers, never falls and answers its bucket")
    void plainFluid(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir);
        Object milk = newFluid(run, "mod.Milk");
        assertEquals(LegacyModFluids264.FLUID_BASE, superOf(run, "mod/Milk"));
        Object state = call(run, milk, "defaultFluidState");
        assertEquals(Boolean.TRUE, call(run, state, "isSource"));
        assertEquals(Boolean.FALSE, call(run, state, "isFalling"));
        assertEquals("minecraft:milk_bucket", newBucket(run, milk).toString());
    }

    @Test
    @DisplayName("Water's and lava's old nested forms are the fluid itself, and FALLING set on a fluid state keeps what 26.4 can")
    void vanillaForms(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir);
        assertEquals("lava ticks", run.call("mod/Calls", "lavaTick"), "the cast to the old source class holds");
        assertEquals(Boolean.TRUE, run.call("mod/Calls", "isWaterSource"));
        Object water = run.loadClass(MATERIAL + "Fluids").getField("WATER").get(null);
        Object three = run.loadClass(MATERIAL + "FlowingFluid").getMethod("getFlowing", int.class).invoke(water, 3);
        Object source = call(run, water, "defaultFluidState");
        assertEquals(source, run.call("mod/Calls", "setFalling", source, false), "a source has no falling form to leave");
        assertEquals(three, run.call("mod/Calls", "setFalling", three, false));
        Object falling = run.call("mod/Calls", "setFalling", three, true);
        assertEquals(Boolean.TRUE, call(run, falling, "isFalling"), "a flowing state falls when it is full on 26.4");
        assertEquals(source, run.call("mod/Calls", "setFalling", source, true));
    }

    // ---- helpers ----

    private static BridgeHarness.Run run(Path dir) throws Exception {
        Map<String, byte[]> host = BridgeHarness.compile(dir.resolve("new"), host264());
        Map<String, byte[]> old = BridgeHarness.compile(dir.resolve("old"), oldMod());
        Map<String, byte[]> mod = BridgeHarness.transform("26.4", LegacyWorldContent264::register, BridgeHarness.only(old, "mod/"), host);
        return new BridgeHarness.Run(host, mod);
    }

    private static Object newFluid(BridgeHarness.Run run, String name) throws Exception {
        return run.loadClass(name).getConstructor().newInstance();
    }

    private static String superOf(BridgeHarness.Run run, String name) throws Exception {
        return run.loadClass(name.replace('/', '.')).getSuperclass().getName().replace('.', '/');
    }

    private static Object call(BridgeHarness.Run run, Object target, String name) throws Exception {
        Method method = findMethod(target.getClass(), name);
        method.setAccessible(true);
        return method.invoke(target);
    }

    private static Method findMethod(Class<?> type, String name) {
        for (Class<?> c = type; c != null; c = c.getSuperclass()) {
            for (Method method : c.getDeclaredMethods()) {
                if (method.getName().equals(name) && method.getParameterCount() == 0 && !method.isSynthetic()) return method;
            }
        }
        throw new AssertionError("no method " + name + " on " + type);
    }

    // 26.4's getBucket(), which returns the item's id; the class also keeps 26.3's, which returns the item.
    private static Object newBucket(BridgeHarness.Run run, Object fluid) throws Exception {
        Class<?> key = run.loadClass("net.minecraft.resources.ResourceKey");
        for (Method method : fluid.getClass().getMethods()) {
            if (method.getName().equals("getBucket") && method.getReturnType() == key) return method.invoke(fluid);
        }
        throw new AssertionError("no 26.4 getBucket() on " + fluid.getClass());
    }

    private static void tag(BridgeHarness.Run run, Object fluid, Set<String> tags) throws Exception {
        Object holder = call(run, fluid, "builtInRegistryHolder");
        holder.getClass().getField("tags").set(holder, tags);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object direction(BridgeHarness.Run run, String name) throws Exception {
        return Enum.valueOf((Class) run.loadClass("net.minecraft.core.Direction"), name);
    }

    // A 26.3 mod: a flowing fluid in two forms, a plain fluid, and calls on water's and lava's nested forms.
    private static Map<String, String> oldMod() {
        Map<String, String> sources = host263();
        sources.put("mod/GooFluid.java", """
                package mod;
                import net.minecraft.core.BlockPos;
                import net.minecraft.core.Direction;
                import net.minecraft.world.item.Item;
                import net.minecraft.world.level.BlockGetter;
                import net.minecraft.world.level.block.state.StateDefinition;
                import net.minecraft.world.level.material.FlowingFluid;
                import net.minecraft.world.level.material.Fluid;
                import net.minecraft.world.level.material.FluidState;
                public abstract class GooFluid extends FlowingFluid {
                    public static Item BUCKET;
                    public Fluid getFlowing() { return this; }
                    public Fluid getSource() { return this; }
                    public Item getBucket() { return BUCKET; }
                    public boolean canBeReplacedWith(FluidState state, BlockGetter level, BlockPos pos, Fluid other, Direction direction) {
                        return direction == Direction.DOWN && other != this;
                    }
                    public static class Source extends GooFluid {
                        public int getAmount(FluidState state) { return 8; }
                        public boolean isSource(FluidState state) { return true; }
                    }
                    public static class Flowing extends GooFluid {
                        protected void createFluidStateDefinition(StateDefinition.Builder<Fluid, FluidState> builder) {
                            super.createFluidStateDefinition(builder);
                            builder.add(LEVEL);
                        }
                        public int getAmount(FluidState state) { return state.getValue(LEVEL); }
                        public boolean isSource(FluidState state) { return false; }
                    }
                }
                """);
        sources.put("mod/Milk.java", """
                package mod;
                import net.minecraft.core.BlockPos;
                import net.minecraft.core.Direction;
                import net.minecraft.world.item.Item;
                import net.minecraft.world.level.BlockGetter;
                import net.minecraft.world.level.material.Fluid;
                import net.minecraft.world.level.material.FluidState;
                public class Milk extends Fluid {
                    public Item getBucket() { return new Item("milk_bucket"); }
                    protected boolean canBeReplacedWith(FluidState state, BlockGetter level, BlockPos pos, Fluid other, Direction direction) {
                        return true;
                    }
                    public boolean isSource(FluidState state) { return true; }
                    public int getAmount(FluidState state) { return 0; }
                }
                """);
        sources.put("mod/Calls.java", """
                package mod;
                import net.minecraft.world.level.material.FlowingFluid;
                import net.minecraft.world.level.material.FluidState;
                import net.minecraft.world.level.material.Fluids;
                import net.minecraft.world.level.material.LavaFluid;
                import net.minecraft.world.level.material.WaterFluid;
                public class Calls {
                    public static String lavaTick() { return ((LavaFluid.Source) Fluids.LAVA).animateTick(); }
                    public static boolean isWaterSource() { return Fluids.WATER instanceof WaterFluid.Source; }
                    public static FluidState setFalling(FluidState state, boolean falling) {
                        return (FluidState) state.setValue(FlowingFluid.FALLING, falling);
                    }
                }
                """);
        return sources;
    }

    // 26.3's shapes, only as far as the old mod names them.
    private static Map<String, String> host263() {
        Map<String, String> s = common();
        s.put("net/minecraft/world/level/block/state/StateDefinition.java", """
                package net.minecraft.world.level.block.state;
                public class StateDefinition<O, S> {
                    public static class Builder<O, S> {
                        public Builder<O, S> add(net.minecraft.world.level.block.state.properties.Property<?>... properties) { return this; }
                    }
                }
                """);
        s.put("net/minecraft/world/level/material/FluidState.java", """
                package net.minecraft.world.level.material;
                import net.minecraft.world.level.block.state.properties.Property;
                public final class FluidState {
                    public <T extends Comparable<T>> T getValue(Property<T> property) { return null; }
                    public <T extends Comparable<T>, V extends T> Object setValue(Property<T> property, V value) { return this; }
                }
                """);
        s.put("net/minecraft/world/level/material/Fluid.java", """
                package net.minecraft.world.level.material;
                import net.minecraft.core.BlockPos;
                import net.minecraft.core.Direction;
                import net.minecraft.world.level.BlockGetter;
                public abstract class Fluid {
                    protected void createFluidStateDefinition(net.minecraft.world.level.block.state.StateDefinition.Builder<Fluid, FluidState> builder) {}
                    public abstract net.minecraft.world.item.Item getBucket();
                    protected abstract boolean canBeReplacedWith(FluidState state, BlockGetter level, BlockPos pos, Fluid other, Direction direction);
                    public abstract boolean isSource(FluidState state);
                    public abstract int getAmount(FluidState state);
                }
                """);
        s.put("net/minecraft/world/level/material/FlowingFluid.java", """
                package net.minecraft.world.level.material;
                import net.minecraft.world.level.block.state.properties.BooleanProperty;
                import net.minecraft.world.level.block.state.properties.IntegerProperty;
                public abstract class FlowingFluid extends Fluid {
                    public static final BooleanProperty FALLING = null;
                    public static final IntegerProperty LEVEL = null;
                    public abstract Fluid getFlowing();
                    public abstract Fluid getSource();
                }
                """);
        s.put("net/minecraft/world/level/material/LavaFluid.java", """
                package net.minecraft.world.level.material;
                public abstract class LavaFluid extends FlowingFluid {
                    public String animateTick() { return "lava ticks"; }
                    public abstract static class Source extends LavaFluid {}
                }
                """);
        s.put("net/minecraft/world/level/material/WaterFluid.java", """
                package net.minecraft.world.level.material;
                public abstract class WaterFluid extends FlowingFluid {
                    public abstract static class Source extends WaterFluid {}
                }
                """);
        s.put("net/minecraft/world/level/material/Fluids.java", """
                package net.minecraft.world.level.material;
                public class Fluids { public static final FlowingFluid WATER = null; public static final FlowingFluid LAVA = null; }
                """);
        return s;
    }

    // 26.4's shapes: one fluid per kind, built from settings, holding its source and level properties.
    private static Map<String, String> host264() {
        Map<String, String> s = common();
        s.put("net/minecraft/resources/Identifier.java", """
                package net.minecraft.resources;
                public record Identifier(String namespace, String path) {
                    public static Identifier withDefaultNamespace(String path) { return new Identifier("minecraft", path); }
                    public String toString() { return namespace + ":" + path; }
                }
                """);
        s.put("net/minecraft/resources/ResourceKey.java", """
                package net.minecraft.resources;
                public final class ResourceKey<T> {
                    private final Identifier id;
                    private ResourceKey(Identifier id) { this.id = id; }
                    public static <T> ResourceKey<T> create(ResourceKey<? extends net.minecraft.core.Registry<T>> registry, Identifier id) {
                        return new ResourceKey<>(id);
                    }
                    public String toString() { return id.toString(); }
                }
                """);
        s.put("net/minecraft/core/Registry.java", """
                package net.minecraft.core;
                public interface Registry<T> { java.util.Optional<net.minecraft.resources.ResourceKey<T>> getResourceKey(T value); }
                """);
        s.put("net/minecraft/core/DefaultedRegistry.java", "package net.minecraft.core; public interface DefaultedRegistry<T> extends Registry<T> {}");
        s.put("net/minecraft/core/registries/Registries.java", """
                package net.minecraft.core.registries;
                import net.minecraft.resources.Identifier;
                import net.minecraft.resources.ResourceKey;
                public class Registries {
                    public static final ResourceKey<net.minecraft.core.Registry<net.minecraft.world.item.Item>> ITEM =
                            ResourceKey.create(null, Identifier.withDefaultNamespace("item"));
                }
                """);
        s.put("net/minecraft/core/registries/BuiltInRegistries.java", """
                package net.minecraft.core.registries;
                import java.util.Optional;
                import net.minecraft.resources.Identifier;
                import net.minecraft.resources.ResourceKey;
                import net.minecraft.world.item.Item;
                public class BuiltInRegistries {
                    public static final net.minecraft.core.DefaultedRegistry<Item> ITEM =
                            item -> Optional.of(ResourceKey.create(Registries.ITEM, Identifier.withDefaultNamespace(item.name)));
                }
                """);
        s.put("net/minecraft/tags/TagKey.java", "package net.minecraft.tags; public record TagKey<T>(String id) {}");
        s.put("net/minecraft/tags/FluidTags.java", """
                package net.minecraft.tags;
                import net.minecraft.world.level.material.Fluid;
                public final class FluidTags {
                    public static final TagKey<Fluid> WATER = new TagKey<>("minecraft:water");
                    public static final TagKey<Fluid> LAVA = new TagKey<>("minecraft:lava");
                }
                """);
        s.put("net/minecraft/core/Holder.java", """
                package net.minecraft.core;
                public interface Holder<T> {
                    class Reference<T> implements Holder<T> {
                        public java.util.Set<String> tags;
                        public boolean is(net.minecraft.tags.TagKey<T> tag) {
                            if (tags == null) throw new IllegalStateException("Tags not bound");
                            return tags.contains(tag.id());
                        }
                    }
                }
                """);
        s.put("net/minecraft/world/level/Level.java", "package net.minecraft.world.level; public class Level {}");
        s.put("net/minecraft/world/level/block/state/BlockState.java", """
                package net.minecraft.world.level.block.state;
                public class BlockState {
                    public boolean hasProperty(net.minecraft.world.level.block.state.properties.Property<?> property) { return false; }
                    public <T extends Comparable<T>> T getValue(net.minecraft.world.level.block.state.properties.Property<T> property) { return null; }
                }
                """);
        s.put("net/minecraft/world/level/block/state/StateDefinition.java", """
                package net.minecraft.world.level.block.state;
                import java.util.Map;
                import java.util.TreeMap;
                import net.minecraft.world.level.block.state.properties.Property;
                public class StateDefinition<O, S> {
                    public static class Builder<O, S> {
                        public final Map<String, Property<?>> properties = new TreeMap<>();
                        public Builder<O, S> add(Property<?>... added) {
                            for (Property<?> property : added) {
                                if (properties.containsKey(property.getName())) throw new IllegalArgumentException("duplicate property: " + property.getName());
                                properties.put(property.getName(), property);
                            }
                            return this;
                        }
                    }
                }
                """);
        s.put("net/minecraft/world/level/material/FogType.java", "package net.minecraft.world.level.material; public enum FogType { LAVA, WATER, NONE }");
        s.put("net/minecraft/world/level/material/FluidState.java", """
                package net.minecraft.world.level.material;
                import java.util.Map;
                import java.util.TreeMap;
                import net.minecraft.core.BlockPos;
                import net.minecraft.core.Direction;
                import net.minecraft.world.level.BlockGetter;
                import net.minecraft.world.level.block.state.properties.Property;
                public final class FluidState {
                    private final Fluid owner;
                    private final Map<String, Comparable<?>> values;
                    private final Map<String, Property<?>> properties;
                    FluidState(Fluid owner, Map<String, Property<?>> properties, Map<String, Comparable<?>> values) {
                        this.owner = owner;
                        this.properties = properties;
                        this.values = values;
                    }
                    public Fluid getType() { return owner; }
                    public boolean isSource() { return owner.isSource(this); }
                    public boolean isFalling() { return owner.isFalling(this); }
                    public int getAmount() { return owner.getAmount(this); }
                    public boolean hasProperty(Property<?> property) { return properties.get(property.getName()) == property; }
                    @SuppressWarnings("unchecked")
                    public <T extends Comparable<T>> T getValue(Property<T> property) {
                        if (!hasProperty(property)) throw new IllegalArgumentException("Cannot get property " + property.getName());
                        return (T) values.get(property.getName());
                    }
                    public <T extends Comparable<T>, V extends T> Object setValue(Property<T> property, V value) {
                        if (!hasProperty(property)) throw new IllegalArgumentException("Cannot set property " + property.getName());
                        Map<String, Comparable<?>> changed = new TreeMap<>(values);
                        changed.put(property.getName(), value);
                        return new FluidState(owner, properties, changed);
                    }
                    public boolean canBeReplacedWith(BlockGetter level, BlockPos pos, FluidState other, Direction direction) {
                        return owner.canBeReplacedWith(this, level, pos, other, direction);
                    }
                    public boolean equals(Object other) {
                        return other instanceof FluidState state && state.owner == owner && state.values.equals(values);
                    }
                    public int hashCode() { return values.hashCode(); }
                    public String toString() { return owner + values.toString(); }
                }
                """);
        s.put("net/minecraft/world/level/material/Fluid.java", """
                package net.minecraft.world.level.material;
                import java.util.Map;
                import java.util.TreeMap;
                import net.minecraft.core.BlockPos;
                import net.minecraft.core.Direction;
                import net.minecraft.core.Holder;
                import net.minecraft.core.registries.Registries;
                import net.minecraft.resources.Identifier;
                import net.minecraft.resources.ResourceKey;
                import net.minecraft.world.item.Item;
                import net.minecraft.world.level.BlockGetter;
                import net.minecraft.world.level.Level;
                import net.minecraft.world.level.block.state.StateDefinition;
                public abstract class Fluid {
                    private final Properties properties;
                    private final Holder.Reference<Fluid> holder = new Holder.Reference<>();
                    private final StateDefinition.Builder<Fluid, FluidState> definition = new StateDefinition.Builder<>();
                    private final FluidState defaultFluidState;
                    protected Fluid(Properties properties) {
                        this.properties = properties;
                        createFluidStateDefinition(definition);
                        Map<String, Comparable<?>> values = new TreeMap<>();
                        definition.properties.forEach((name, property) -> values.put(name, property.first()));
                        defaultFluidState = makeDefaultState(new FluidState(this, definition.properties, values));
                    }
                    protected void createFluidStateDefinition(StateDefinition.Builder<Fluid, FluidState> builder) {}
                    protected FluidState makeDefaultState(FluidState state) { return state; }
                    public final FluidState defaultFluidState() { return defaultFluidState; }
                    public java.util.Set<String> propertyNames() { return definition.properties.keySet(); }
                    public ResourceKey<Item> getBucket() { return properties.bucketItem; }
                    public float getDrag() { return properties.drag; }
                    public float getFallDistanceMultiplier() { return properties.fall; }
                    public double getFlowScale(Level level) { return 0; }
                    public FogType getFogType() { return properties.fog; }
                    public boolean getUseCameraPositionForFogDetection() { return properties.cameraFog; }
                    public boolean isPathfindable() { return properties.pathfindable; }
                    public Holder.Reference<Fluid> builtInRegistryHolder() { return holder; }
                    protected abstract boolean canBeReplacedWith(FluidState state, BlockGetter level, BlockPos pos, FluidState other, Direction direction);
                    public abstract boolean isSource(FluidState state);
                    public abstract boolean isFalling(FluidState state);
                    public abstract int getAmount(FluidState state);
                    public static class Properties {
                        ResourceKey<Item> bucketItem = ResourceKey.create(Registries.ITEM, Identifier.withDefaultNamespace("air"));
                        float drag = 1.0F;
                        float fall;
                        FogType fog = FogType.NONE;
                        boolean cameraFog;
                        boolean pathfindable;
                        private Properties() {}
                        public static Properties of() { return new Properties(); }
                        public Properties drag(float drag) { this.drag = drag; return this; }
                        public Properties fallDistanceMultiplier(float fall) { this.fall = fall; return this; }
                        public Properties fogType(FogType fog) { this.fog = fog; return this; }
                        public Properties useCameraPositionForFogDetection() { cameraFog = true; return this; }
                        public Properties pathfindable() { pathfindable = true; return this; }
                    }
                }
                """);
        s.put("net/minecraft/world/level/material/FlowingFluid.java", """
                package net.minecraft.world.level.material;
                import net.minecraft.core.BlockPos;
                import net.minecraft.core.Direction;
                import net.minecraft.world.level.BlockGetter;
                import net.minecraft.world.level.block.state.StateDefinition;
                import net.minecraft.world.level.block.state.properties.BooleanProperty;
                import net.minecraft.world.level.block.state.properties.IntegerProperty;
                public abstract class FlowingFluid extends Fluid {
                    public static final BooleanProperty SOURCE = BooleanProperty.create("source");
                    public static final IntegerProperty LEVEL = new IntegerProperty("level", 1);
                    protected FlowingFluid(Fluid.Properties properties) { super(properties); }
                    protected void createFluidStateDefinition(StateDefinition.Builder<Fluid, FluidState> builder) {
                        builder.add(SOURCE);
                        builder.add(LEVEL);
                    }
                    protected FluidState makeDefaultState(FluidState state) {
                        return (FluidState) ((FluidState) state.setValue(SOURCE, true)).setValue(LEVEL, 8);
                    }
                    public FluidState getFlowing(int level) {
                        return (FluidState) ((FluidState) defaultFluidState().setValue(LEVEL, level)).setValue(SOURCE, false);
                    }
                    public boolean isSource(FluidState state) { return state.getValue(SOURCE); }
                    public boolean isFalling(FluidState state) { return !state.getValue(SOURCE) && state.getValue(LEVEL) == 8; }
                    public int getAmount(FluidState state) { return state.getValue(LEVEL); }
                }
                """);
        s.put("net/minecraft/world/level/material/WaterFluid.java", """
                package net.minecraft.world.level.material;
                public class WaterFluid extends FlowingFluid {
                    public WaterFluid(Fluid.Properties properties) { super(properties); }
                    protected boolean canBeReplacedWith(FluidState state, net.minecraft.world.level.BlockGetter level,
                            net.minecraft.core.BlockPos pos, FluidState other, net.minecraft.core.Direction direction) { return false; }
                    public String toString() { return "water"; }
                }
                """);
        s.put("net/minecraft/world/level/material/LavaFluid.java", """
                package net.minecraft.world.level.material;
                public class LavaFluid extends FlowingFluid {
                    public LavaFluid(Fluid.Properties properties) { super(properties); }
                    protected boolean canBeReplacedWith(FluidState state, net.minecraft.world.level.BlockGetter level,
                            net.minecraft.core.BlockPos pos, FluidState other, net.minecraft.core.Direction direction) { return false; }
                    public String animateTick() { return "lava ticks"; }
                    public String toString() { return "lava"; }
                }
                """);
        s.put("net/minecraft/world/level/material/Fluids.java", """
                package net.minecraft.world.level.material;
                public class Fluids {
                    public static final FlowingFluid WATER = new WaterFluid(Fluid.Properties.of().drag(0.8F).fogType(FogType.WATER)
                            .useCameraPositionForFogDetection().pathfindable());
                    public static final FlowingFluid LAVA = new LavaFluid(Fluid.Properties.of().drag(0.5F).fogType(FogType.LAVA)
                            .fallDistanceMultiplier(0.5F));
                }
                """);
        return s;
    }

    // Types both shapes share.
    private static Map<String, String> common() {
        Map<String, String> s = new HashMap<>();
        s.put("net/minecraft/core/BlockPos.java", "package net.minecraft.core; public class BlockPos {}");
        s.put("net/minecraft/core/Direction.java", "package net.minecraft.core; public enum Direction { DOWN, UP }");
        s.put("net/minecraft/world/level/BlockGetter.java", "package net.minecraft.world.level; public interface BlockGetter {}");
        s.put("net/minecraft/world/item/Item.java", """
                package net.minecraft.world.item;
                public class Item {
                    public final String name;
                    public Item(String name) { this.name = name; }
                }
                """);
        s.put("net/minecraft/world/level/block/state/properties/Property.java", """
                package net.minecraft.world.level.block.state.properties;
                public abstract class Property<T extends Comparable<T>> {
                    private final String name;
                    protected Property(String name) { this.name = name; }
                    public String getName() { return name; }
                    public abstract T first();
                }
                """);
        s.put("net/minecraft/world/level/block/state/properties/BooleanProperty.java", """
                package net.minecraft.world.level.block.state.properties;
                public final class BooleanProperty extends Property<Boolean> {
                    private BooleanProperty(String name) { super(name); }
                    public static BooleanProperty create(String name) { return new BooleanProperty(name); }
                    public Boolean first() { return false; }
                }
                """);
        s.put("net/minecraft/world/level/block/state/properties/IntegerProperty.java", """
                package net.minecraft.world.level.block.state.properties;
                public final class IntegerProperty extends Property<Integer> {
                    private final int min;
                    public IntegerProperty(String name, int min) { super(name); this.min = min; }
                    public Integer first() { return min; }
                }
                """);
        return s;
    }
}
