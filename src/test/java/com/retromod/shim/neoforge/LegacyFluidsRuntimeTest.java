/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.neoforge;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/** An old fluid type, flowing fluid and entity override, run on 26.4-shaped stand-ins, reach the 26.4 fluid and its hooks. */
class LegacyFluidsRuntimeTest {

    private static final String ROOT = "com/retromod/legacyapi/neoforge/fluids/";
    private static final List<String> REBUILT = List.of(ROOT + "LegacyFluidType", ROOT + "LegacyFluidType$Properties",
            ROOT + "LegacyFluidType$DripstoneDripInfo",
            ROOT + "LegacyFluidTypes", ROOT + "LegacyFluidTypeRegister", ROOT + "LegacyFluidTypeHolder", ROOT + "LegacyFlowingFluid",
            ROOT + "LegacyFlowingFluid$Source", ROOT + "LegacyFlowingFluid$Flowing", ROOT + "LegacyFlowingFluid$Properties",
            "com/retromod/shim/common/embedded/LegacyLog", "com/retromod/legacyapi/minecraft/world/level/material/LegacyFluidSettings264");

    @Test
    void anOldFluidTypeSetsUpItsFluidAndAHostFluidReadsAsAType(@TempDir Path dir) throws Exception {
        try (URLClassLoader loader = load(dir)) {
            @SuppressWarnings("unchecked")
            List<String> log = (List<String>) loader.loadClass("mod.Scenario").getMethod("run").invoke(null);
            assertEquals(List.of(
                    "settings {bucket=oldmod:goo_bucket, canDrown=false, descriptionId=fluid_type.oldmod.goo, explosion=1.0,"
                            + " light=10, sound=goo_fill}",
                    "bucket oldmod:goo_bucket",
                    "flowing form shares the type true",
                    "lighter than air true",
                    "tick delay 20",
                    "pathfindable true, in the lava tag false",
                    "listed oldmod:goo true",
                    "water block.minecraft.water vanilla true air false",
                    "empty air true"), log,
                    "the type's settings reach the fluid, its bucket and lookups work, and host fluids read as types");
        }
    }

    @Test
    void aFluidThatNamesItsOwnTypeAndAnOldEntityOverrideReachThe264Hooks(@TempDir Path dir) throws Exception {
        try (URLClassLoader loader = load(dir)) {
            // The class redirect already ran on the mod entity; the adapter gives it the 26.4 hooks.
            Path crab = dir.resolve("out/mod/Crab.class");
            Files.write(crab, LegacyFluidHookAdapter.apply(Files.readAllBytes(crab), (child, ancestor) -> true));
            @SuppressWarnings("unchecked")
            List<String> log = (List<String>) loader.loadClass("mod.Scenario").getMethod("entities").invoke(null);
            assertEquals(List.of(
                    "own type found by scan true",
                    "own type read true",
                    "in a fluid false",
                    "in a fluid true, in water true, in blood false",
                    "pushed by water true, by blood false",
                    "dismounts in water false, in blood true",
                    "old calls pushed false, ridden false"), log,
                    "a fluid's own type is found, and the old overrides answer 26.4's hooks while their super calls reach the parent");
        }
    }

    private static Map<String, String> sources() {
        Map<String, String> s = new LinkedHashMap<>();
        s.put("net/minecraft/resources/Identifier.java", """
                package net.minecraft.resources;
                public record Identifier(String getNamespace, String getPath) {
                    public static Identifier fromNamespaceAndPath(String namespace, String path) { return new Identifier(namespace, path); }
                    public static Identifier withDefaultNamespace(String path) { return new Identifier("minecraft", path); }
                    @Override public String toString() { return getNamespace + ":" + getPath; }
                }""");
        s.put("net/minecraft/resources/ResourceKey.java", """
                package net.minecraft.resources;
                public final class ResourceKey<T> {
                    private final Identifier registry;
                    private final Identifier id;
                    private ResourceKey(Identifier registry, Identifier id) { this.registry = registry; this.id = id; }
                    public static <T> ResourceKey<T> create(ResourceKey<? extends net.minecraft.core.Registry<T>> registry, Identifier id) {
                        return new ResourceKey<>(registry.id, id);
                    }
                    public static <T> ResourceKey<net.minecraft.core.Registry<T>> createRegistryKey(Identifier id) {
                        return new ResourceKey<>(Identifier.withDefaultNamespace("root"), id);
                    }
                    public Identifier identifier() { return id; }
                    @Override public boolean equals(Object o) { return o instanceof ResourceKey<?> k && k.registry.equals(registry) && k.id.equals(id); }
                    @Override public int hashCode() { return id.hashCode(); }
                    @Override public String toString() { return id.toString(); }
                }""");
        s.put("net/minecraft/core/Registry.java", """
                package net.minecraft.core;
                import java.util.Optional;
                import net.minecraft.resources.*;
                public interface Registry<T> extends Iterable<T> {
                    int size();
                    Holder<T> wrapAsHolder(T value);
                    T getValue(Identifier id);
                    Identifier getKey(T value);
                    Optional<ResourceKey<T>> getResourceKey(T value);
                    boolean containsKey(Identifier id);
                    void put(Identifier id, T value);
                    static <V, T extends V> T register(Registry<V> registry, Identifier id, T value) { registry.put(id, value); return value; }
                }""");
        s.put("net/minecraft/core/DefaultedRegistry.java", """
                package net.minecraft.core;
                public interface DefaultedRegistry<T> extends Registry<T> {}""");
        s.put("net/minecraft/core/MappedRegistry.java", """
                package net.minecraft.core;
                import java.util.*;
                import net.minecraft.resources.*;
                public class MappedRegistry<T> implements DefaultedRegistry<T> {
                    private final ResourceKey<? extends Registry<T>> key;
                    private final Map<Identifier, T> values = new LinkedHashMap<>();
                    public MappedRegistry(ResourceKey<? extends Registry<T>> key, com.mojang.serialization.Lifecycle lifecycle, boolean intrusive) {
                        this.key = key;
                    }
                    public T getValue(Identifier id) { return values.get(id); }
                    public Identifier getKey(T value) {
                        for (Map.Entry<Identifier, T> e : values.entrySet()) if (e.getValue() == value) return e.getKey();
                        return null;
                    }
                    public Optional<ResourceKey<T>> getResourceKey(T value) {
                        return Optional.ofNullable(getKey(value)).map(id -> ResourceKey.create(key, id));
                    }
                    public boolean containsKey(Identifier id) { return values.containsKey(id); }
                    public void put(Identifier id, T value) { values.put(id, value); }
                    public int size() { return values.size(); }
                    public Iterator<T> iterator() { return values.values().iterator(); }
                    public Holder<T> wrapAsHolder(T value) { return () -> value; }
                }""");
        s.put("com/mojang/serialization/Lifecycle.java", """
                package com.mojang.serialization;
                public class Lifecycle { public static Lifecycle stable() { return new Lifecycle(); } }""");
        s.put("net/minecraft/core/Holder.java", """
                package net.minecraft.core;
                public interface Holder<T> {
                    T value();
                    class Reference<T> implements Holder<T> {
                        public T value() { throw new IllegalStateException("unbound"); }
                        public java.util.Set<String> tags;
                        public boolean is(net.minecraft.tags.TagKey<T> tag) {
                            if (tags == null) throw new IllegalStateException("Tags not bound");
                            return tags.contains(tag.id());
                        }
                        public net.minecraft.resources.ResourceKey<T> key() { throw new IllegalStateException("no key"); }
                    }
                }""");
        s.put("net/minecraft/core/registries/Registries.java", """
                package net.minecraft.core.registries;
                public class Registries {
                    public static final net.minecraft.resources.ResourceKey<? extends net.minecraft.core.Registry<?>> ITEM =
                            net.minecraft.resources.ResourceKey.createRegistryKey(net.minecraft.resources.Identifier.withDefaultNamespace("item"));
                }""");
        s.put("net/minecraft/core/registries/BuiltInRegistries.java", """
                package net.minecraft.core.registries;
                import net.minecraft.core.*;
                public class BuiltInRegistries {
                    public static DefaultedRegistry<net.minecraft.world.item.Item> ITEM;
                    public static DefaultedRegistry<net.minecraft.world.level.material.Fluid> FLUID;
                }""");
        s.put("net/minecraft/core/BlockPos.java", """
                package net.minecraft.core;
                public class BlockPos { public static final BlockPos ZERO = new BlockPos(); }""");
        for (String simple : List.of("net/minecraft/world/item/Item", "net/minecraft/world/level/block/Block",
                "net/minecraft/world/level/block/state/BlockState", "net/minecraft/network/chat/Component",
                "net/minecraft/world/item/ItemStack", "net/minecraft/server/level/ServerLevel", "net/minecraft/world/level/Level",
                "net/minecraft/world/phys/Vec3", "net/minecraft/world/entity/item/ItemEntity")) {
            String pkg = simple.substring(0, simple.lastIndexOf('/')).replace('/', '.');
            String name = simple.substring(simple.lastIndexOf('/') + 1);
            String body = switch (name) {
                case "Component" -> "public class Component { public static MutableComponent translatable(String key) { return new MutableComponent(); } }";
                case "ItemStack" -> "public class ItemStack { public static final ItemStack EMPTY = new ItemStack(); }";
                default -> "public class " + name + " {}";
            };
            s.put(simple + ".java", "package " + pkg + ";\n" + body);
        }
        for (String iface : List.of("net/minecraft/world/level/LevelReader", "net/minecraft/world/level/BlockGetter",
                "net/minecraft/world/level/BlockAndLightGetter", "net/minecraft/core/particles/ParticleOptions",
                "net/neoforged/bus/api/IEventBus")) {
            String pkg = iface.substring(0, iface.lastIndexOf('/')).replace('/', '.');
            s.put(iface + ".java", "package " + pkg + ";\npublic interface " + iface.substring(iface.lastIndexOf('/') + 1) + " {}");
        }
        s.put("net/minecraft/world/entity/Entity.java", """
                package net.minecraft.world.entity;
                import java.util.*;
                import net.minecraft.world.level.material.Fluid;
                public class Entity implements net.neoforged.neoforge.common.extensions.IEntityExtension {
                    private final Map<Fluid, Double> touching = new LinkedHashMap<>();
                    public Map<Fluid, Double> touching() { return touching; }
                }""");
        s.put("net/neoforged/neoforge/common/extensions/IEntityExtension.java", """
                package net.neoforged.neoforge.common.extensions;
                import java.util.Map;
                import net.minecraft.core.Holder;
                import net.minecraft.world.entity.Entity;
                import net.minecraft.world.level.material.Fluid;
                // Answers from the fluids the entity touches, as NeoForge 26.4 keeps a height for each fluid.
                public interface IEntityExtension {
                    Map<Fluid, Double> touching();
                    default double getFluidHeight(Fluid fluid) { return touching().getOrDefault(fluid, 0.0); }
                    default boolean isInFluidMatching(net.neoforged.neoforge.fluids.InFluidPredicate<Entity> predicate) {
                        for (Map.Entry<Fluid, Double> e : touching().entrySet()) {
                            if (predicate.test((Entity) this, () -> e.getKey(), e.getValue())) return true;
                        }
                        return false;
                    }
                    default boolean isPushedByFluid(Fluid fluid) { return true; }
                    default boolean dismountsUnderFluid(Holder<Fluid> fluid, Entity rider) { return true; }
                }""");
        s.put("net/neoforged/neoforge/fluids/InFluidPredicate.java", """
                package net.neoforged.neoforge.fluids;
                public interface InFluidPredicate<E extends net.minecraft.world.entity.Entity> {
                    boolean test(E entity, net.minecraft.core.Holder<net.minecraft.world.level.material.Fluid> fluid, double height);
                }""");
        s.put("net/neoforged/neoforge/common/util/Lazy.java", """
                package net.neoforged.neoforge.common.util;
                public final class Lazy<T> implements java.util.function.Supplier<T> {
                    private final java.util.function.Supplier<T> supplier;
                    private Lazy(java.util.function.Supplier<T> supplier) { this.supplier = supplier; }
                    public static <T> Lazy<T> of(java.util.function.Supplier<T> supplier) { return new Lazy<>(supplier); }
                    public T get() { return supplier.get(); }
                }""");
        s.put("mod/Crab.java", """
                package mod;
                import com.retromod.legacyapi.neoforge.fluids.*;
                import net.minecraft.world.entity.Entity;
                // An old mob's fluid overrides after the class redirect: blood never pushes it, and it can be ridden in water.
                public class Crab extends Entity {
                    public boolean isPushedByFluid(LegacyFluidType type) {
                        return type.getDescriptionId().contains("blood") ? false : LegacyFluidTypes.superIsPushedByFluid(this, type);
                    }
                    public boolean canBeRiddenUnderFluidType(LegacyFluidType type, Entity rider) {
                        return type.getDescriptionId().contains("water") || LegacyFluidTypes.superCanBeRiddenUnderFluidType(this, type, rider);
                    }
                }""");
        s.put("mod/OwnTypeFluid.java", """
                package mod;
                import com.retromod.legacyapi.neoforge.fluids.LegacyFluidType;
                import java.util.function.Supplier;
                import net.minecraft.world.level.material.Fluid;
                // A fluid that answers its own type, as a 26.3 mixin on a mod's FlowingFluid did; not public, as many are.
                final class OwnTypeFluid extends Fluid {
                    private final Supplier<Object> type;
                    OwnTypeFluid(Supplier<Object> type) { super(Fluid.Properties.of()); this.type = type; }
                    public LegacyFluidType getFluidType() { return (LegacyFluidType) type.get(); }
                }""");
        s.put("net/minecraft/network/chat/MutableComponent.java", "package net.minecraft.network.chat;\npublic class MutableComponent extends Component {}");
        s.put("net/minecraft/world/entity/LivingEntity.java", "package net.minecraft.world.entity;\npublic class LivingEntity extends Entity {}");
        s.put("net/minecraft/world/entity/Mob.java", "package net.minecraft.world.entity;\npublic class Mob extends LivingEntity {}");
        s.put("net/minecraft/world/entity/player/Player.java",
                "package net.minecraft.world.entity.player;\npublic class Player extends net.minecraft.world.entity.LivingEntity {}");
        s.put("net/minecraft/world/entity/vehicle/boat/AbstractBoat.java",
                "package net.minecraft.world.entity.vehicle.boat;\npublic class AbstractBoat extends net.minecraft.world.entity.Entity {}");
        s.put("net/minecraft/world/item/Rarity.java", "package net.minecraft.world.item;\npublic enum Rarity { COMMON }");
        s.put("net/minecraft/world/level/pathfinder/PathType.java", "package net.minecraft.world.level.pathfinder;\npublic enum PathType { WATER, WATER_BORDER }");
        s.put("net/minecraft/sounds/SoundEvent.java", """
                package net.minecraft.sounds;
                public record SoundEvent(String name) { @Override public String toString() { return name; } }""");
        s.put("net/minecraft/world/level/block/state/properties/Property.java",
                "package net.minecraft.world.level.block.state.properties;\npublic class Property<T> {}");
        s.put("net/minecraft/world/level/block/state/StateDefinition.java", """
                package net.minecraft.world.level.block.state;
                public class StateDefinition<O, S> {
                    public static class Builder<O, S> {
                        public Builder<O, S> add(net.minecraft.world.level.block.state.properties.Property<?>... properties) { return this; }
                    }
                }""");
        s.put("net/neoforged/neoforge/common/SoundAction.java", """
                package net.neoforged.neoforge.common;
                import java.util.*;
                public final class SoundAction {
                    private static final Map<String, SoundAction> ACTIONS = new HashMap<>();
                    private final String name;
                    private SoundAction(String name) { this.name = name; }
                    public static synchronized SoundAction get(String name) { return ACTIONS.computeIfAbsent(name, SoundAction::new); }
                    public String name() { return name; }
                }""");
        s.put("net/neoforged/neoforge/common/SoundActions.java", """
                package net.neoforged.neoforge.common;
                public final class SoundActions {
                    public static final SoundAction BUCKET_EMPTY = SoundAction.get("bucket_empty");
                    public static final SoundAction FLUID_VAPORIZE = SoundAction.get("fluid_vaporize");
                }""");
        s.put("net/neoforged/neoforge/fluids/ExtendedFluidProperties.java", """
                package net.neoforged.neoforge.fluids;
                import net.minecraft.world.item.Rarity;
                import net.minecraft.world.level.pathfinder.PathType;
                public final class ExtendedFluidProperties {
                    public final String descriptionId;
                    public ExtendedFluidProperties(String descriptionId) { this.descriptionId = descriptionId; }
                    public boolean canPushEntity() { return true; }
                    public boolean canDrown() { return true; }
                    public boolean canExtinguish() { return true; }
                    public boolean supportsBoating() { return true; }
                    public PathType getBlockPathType() { return PathType.WATER; }
                    public PathType getAdjacentBlockPathType() { return PathType.WATER_BORDER; }
                    public boolean canHydrate() { return true; }
                    public int getLightEmission() { return 0; }
                    public Rarity getRarity() { return Rarity.COMMON; }
                    public net.minecraft.sounds.SoundEvent getSound(net.neoforged.neoforge.common.SoundAction action) { return null; }
                    public String getDescriptionId() { return descriptionId; }
                }""");
        s.put("net/neoforged/neoforge/common/extensions/IFluidExtension.java", """
                package net.neoforged.neoforge.common.extensions;
                public interface IFluidExtension {
                    net.neoforged.neoforge.fluids.ExtendedFluidProperties getExtendedProperties();
                    default net.minecraft.world.item.ItemStack getBucket(net.neoforged.neoforge.fluids.FluidStack stack) {
                        return net.minecraft.world.item.ItemStack.EMPTY;
                    }
                }""");
        s.put("net/neoforged/neoforge/common/extensions/FluidPropertiesExtension.java", """
                package net.neoforged.neoforge.common.extensions;
                import net.minecraft.world.level.material.Fluid;
                // Records what the rebuilt fluid sets, as NeoForge's builder would keep it.
                public interface FluidPropertiesExtension {
                    private Fluid.Properties set(String key, Object value) { Fluid.Properties p = (Fluid.Properties) this; p.values.put(key, value); return p; }
                    default Fluid.Properties descriptionId(String id) { return set("descriptionId", id); }
                    default Fluid.Properties canPushEntity(boolean v) { return (Fluid.Properties) this; }
                    default Fluid.Properties canDrown(boolean v) { return set("canDrown", v); }
                    default Fluid.Properties canExtinguish(boolean v) { return (Fluid.Properties) this; }
                    default Fluid.Properties supportsBoating(boolean v) { return (Fluid.Properties) this; }
                    default Fluid.Properties pathType(net.minecraft.world.level.pathfinder.PathType v) { return (Fluid.Properties) this; }
                    default Fluid.Properties adjacentPathType(net.minecraft.world.level.pathfinder.PathType v) { return (Fluid.Properties) this; }
                    default Fluid.Properties canHydrate(boolean v) { return (Fluid.Properties) this; }
                    default Fluid.Properties lightEmission(int v) { return set("light", v); }
                    default Fluid.Properties rarity(net.minecraft.world.item.Rarity v) { return (Fluid.Properties) this; }
                    default Fluid.Properties sound(net.neoforged.neoforge.common.SoundAction a, net.minecraft.sounds.SoundEvent e) {
                        return set("sound " + a.name(), e);
                    }
                    default Fluid.Properties dripstoneTransfer(double chance, net.minecraft.core.particles.ParticleOptions particle,
                            java.util.function.Supplier<? extends net.minecraft.world.level.block.Block> cauldron, net.minecraft.sounds.SoundEvent sound) {
                        return set("drip", chance);
                    }
                }""");
        s.put("net/minecraft/world/level/material/Fluid.java", """
                package net.minecraft.world.level.material;
                import java.util.*;
                import net.minecraft.resources.ResourceKey;
                import net.minecraft.world.item.Item;
                public abstract class Fluid implements net.neoforged.neoforge.common.extensions.IFluidExtension {
                    public final Properties settings;
                    protected Fluid(Properties settings) { this.settings = settings; }
                    public ResourceKey<Item> getBucket() { return (ResourceKey<Item>) settings.values.get("bucket"); }
                    public Optional<net.minecraft.sounds.SoundEvent> getPickupSound() {
                        return Optional.ofNullable((net.minecraft.sounds.SoundEvent) settings.values.get("sound"));
                    }
                    public final FluidState defaultFluidState() { return new FluidState(this); }
                    private final net.minecraft.core.Holder.Reference<Fluid> holder = new net.minecraft.core.Holder.Reference<>();
                    public net.minecraft.core.Holder.Reference<Fluid> builtInRegistryHolder() { return holder; }
                    // 26.4's default settings: no fluid but water may be pathed through.
                    public boolean isPathfindable() { return false; }
                    public net.neoforged.neoforge.fluids.ExtendedFluidProperties getExtendedProperties() {
                        return new net.neoforged.neoforge.fluids.ExtendedFluidProperties((String) settings.values.get("descriptionId"));
                    }
                    public static class Properties implements net.neoforged.neoforge.common.extensions.FluidPropertiesExtension {
                        public final Map<String, Object> values = new TreeMap<>();
                        public static Properties of() { return new Properties(); }
                        public Properties bucketItem(ResourceKey<Item> item) { values.put("bucket", item); return this; }
                        public Properties soundEvent(net.minecraft.sounds.SoundEvent sound) { values.put("sound", sound); return this; }
                        public Properties explosionResistance(float r) { values.put("explosion", r); return this; }
                        public Properties fallDistanceMultiplier(float m) { return this; }
                    }
                }""");
        s.put("net/minecraft/world/level/material/FlowingFluid.java", """
                package net.minecraft.world.level.material;
                public abstract class FlowingFluid extends Fluid { protected FlowingFluid(Properties settings) { super(settings); } }""");
        s.put("net/minecraft/tags/TagKey.java", "package net.minecraft.tags;\npublic record TagKey<T>(String id) {}");
        s.put("net/minecraft/tags/FluidTags.java", """
                package net.minecraft.tags;
                public final class FluidTags {
                    public static final TagKey<net.minecraft.world.level.material.Fluid> WATER = new TagKey<>("minecraft:water");
                    public static final TagKey<net.minecraft.world.level.material.Fluid> LAVA = new TagKey<>("minecraft:lava");
                }""");
        s.put("net/minecraft/world/level/material/FluidState.java", """
                package net.minecraft.world.level.material;
                public final class FluidState {
                    private final Fluid fluid;
                    FluidState(Fluid fluid) { this.fluid = fluid; }
                    public Fluid getType() { return fluid; }
                    public boolean isEmpty() { return fluid == Fluids.EMPTY; }
                }""");
        s.put("net/minecraft/world/level/material/Fluids.java", """
                package net.minecraft.world.level.material;
                public class Fluids {
                    public static Fluid EMPTY;
                    public static FlowingFluid WATER;
                    public static FlowingFluid LAVA;
                }""");
        s.put("net/neoforged/neoforge/fluids/BaseFlowingFluid.java", """
                package net.neoforged.neoforge.fluids;
                public class BaseFlowingFluid extends net.minecraft.world.level.material.Fluid {
                    public BaseFlowingFluid(net.minecraft.world.level.material.Fluid.Properties settings, java.util.function.Supplier<?> block) {
                        super(settings);
                    }
                }""");
        s.put("net/neoforged/neoforge/fluids/FluidStack.java", """
                package net.neoforged.neoforge.fluids;
                public final class FluidStack { public net.minecraft.world.level.material.Fluid getFluid() { return null; } }""");
        s.put("net/neoforged/neoforge/fluids/FluidInteractionRegistry.java", """
                package net.neoforged.neoforge.fluids;
                public final class FluidInteractionRegistry {
                    public static void addInteraction(net.minecraft.world.level.material.Fluid fluid, InteractionInformation info) {}
                    public static final class InteractionInformation {
                        public InteractionInformation(net.minecraft.world.level.material.Fluid fluid, net.minecraft.world.level.block.state.BlockState state) {}
                        public InteractionInformation(net.minecraft.world.level.material.Fluid fluid,
                                java.util.function.Function<net.minecraft.world.level.material.FluidState, net.minecraft.world.level.block.state.BlockState> f) {}
                    }
                }""");
        s.put("net/neoforged/neoforge/registries/DeferredHolder.java", """
                package net.neoforged.neoforge.registries;
                import java.util.Optional;
                import java.util.function.Supplier;
                import net.minecraft.core.*;
                import net.minecraft.resources.*;
                public class DeferredHolder<R, T extends R> extends Holder.Reference<R> implements Supplier<T> {
                    private final ResourceKey<R> key;
                    protected DeferredHolder(ResourceKey<? extends Registry<R>> registryKey, ResourceKey<R> key) { this.key = key; }
                    public static <R, T extends R> DeferredHolder<R, T> create(ResourceKey<? extends Registry<R>> registryKey, Identifier id) {
                        return new DeferredHolder<>(registryKey, ResourceKey.create(registryKey, id));
                    }
                    @Override public T value() { throw new IllegalStateException("unbound " + key); }
                    public T get() { return value(); }
                    public Optional<T> asOptional() { return Optional.empty(); }
                    @Override public ResourceKey<R> key() { return key; }
                    public boolean isBound() { return false; }
                }""");
        s.put("net/neoforged/neoforge/registries/DeferredRegister.java", """
                package net.neoforged.neoforge.registries;
                import java.util.*;
                import java.util.function.*;
                import net.minecraft.core.Registry;
                import net.minecraft.resources.*;
                public class DeferredRegister<T> {
                    private final ResourceKey<? extends Registry<T>> key;
                    private final String namespace;
                    protected DeferredRegister(ResourceKey<? extends Registry<T>> key, String namespace) { this.key = key; this.namespace = namespace; }
                    public static <T> DeferredRegister<T> create(ResourceKey<? extends Registry<T>> key, String namespace) {
                        return new DeferredRegister<>(key, namespace);
                    }
                    public static <T> DeferredRegister<T> create(Registry<T> registry, String namespace) { throw new UnsupportedOperationException(); }
                    public <I extends T> DeferredHolder<T, I> register(String name, Function<Identifier, ? extends I> factory) {
                        return createHolder(key, Identifier.fromNamespaceAndPath(namespace, name));
                    }
                    public <I extends T> DeferredHolder<T, I> register(String name, Supplier<? extends I> factory) { return register(name, id -> factory.get()); }
                    protected <I extends T> DeferredHolder<T, I> createHolder(ResourceKey<? extends Registry<T>> key, Identifier id) {
                        return DeferredHolder.create(key, id);
                    }
                    public void register(net.neoforged.bus.api.IEventBus bus) { throw new IllegalStateException("no registry to fill"); }
                }""");
        s.put("mod/Scenario.java", """
                package mod;
                import com.retromod.legacyapi.neoforge.fluids.*;
                import java.util.*;
                import net.minecraft.core.*;
                import net.minecraft.core.registries.*;
                import net.minecraft.resources.*;
                import net.minecraft.sounds.SoundEvent;
                import net.minecraft.world.level.material.*;
                import net.neoforged.neoforge.registries.*;

                // A NeoForge 26.3 mod's fluid: a type from a register, a source and a flowing form, and a bucket.
                public final class Scenario {
                    static final class HostFluid extends Fluid {
                        HostFluid(String descriptionId) { super(Fluid.Properties.of().descriptionId(descriptionId)); }
                    }

                    public static List<String> run() {
                        List<String> log = new ArrayList<>();
                        MappedRegistry<Fluid> fluids = new MappedRegistry<>(null, null, false);
                        Fluid water = new HostFluid("block.minecraft.water");
                        Fluids.EMPTY = new HostFluid("block.minecraft.air");
                        fluids.put(Identifier.withDefaultNamespace("water"), water);
                        fluids.put(Identifier.withDefaultNamespace("empty"), Fluids.EMPTY);
                        BuiltInRegistries.FLUID = fluids;
                        BuiltInRegistries.ITEM = new MappedRegistry<>(null, null, false);

                        SoundEvent fill = new SoundEvent("goo_fill");
                        DeferredRegister<Object> types = LegacyFluidTypes.create(LegacyFluidTypes.fluidTypeKey(), "oldmod");
                        DeferredHolder<Object, Object> goo = types.register("goo", () -> new LegacyFluidType(LegacyFluidType.Properties.create()
                                .lightLevel(10).canDrown(false).density(-1).sound(LegacyFluidTypes.bucketFill(), fill)));
                        types.register((net.neoforged.bus.api.IEventBus) null);
                        DeferredHolder<Object, Object> bucket = DeferredHolder.create((ResourceKey) Registries.ITEM,
                                Identifier.fromNamespaceAndPath("oldmod", "goo_bucket"));
                        Fluid[] forms = new Fluid[2];
                        LegacyFlowingFluid.Properties properties = new LegacyFlowingFluid.Properties(goo, () -> forms[0], () -> forms[1])
                                .bucket(bucket).tickRate(20);
                        LegacyFlowingFluid source = new LegacyFlowingFluid.Source(properties);
                        LegacyFlowingFluid flowing = new LegacyFlowingFluid.Flowing(properties);
                        forms[0] = source;
                        forms[1] = flowing;

                        log.add("settings " + source.settings.values);
                        log.add("bucket " + source.getBucket());
                        log.add("flowing form shares the type " + (LegacyFluidTypes.forFluid(flowing) == goo.get()));
                        log.add("lighter than air " + ((LegacyFluidType) goo.get()).isLighterThanAir());
                        log.add("tick delay " + source.getTickDelay(null));
                        boolean untagged = source.isPathfindable();
                        source.builtInRegistryHolder().tags = Set.of("minecraft:lava");
                        log.add("pathfindable " + untagged + ", in the lava tag " + source.isPathfindable());
                        Identifier gooId = Identifier.fromNamespaceAndPath("oldmod", "goo");
                        log.add("listed " + gooId + " " + LegacyFluidTypes.fluidTypeRegistry().containsKey(gooId));
                        LegacyFluidType waterType = (LegacyFluidType) LegacyFluidTypes.waterType().value();
                        log.add("water " + waterType.getDescriptionId() + " vanilla " + waterType.isVanilla() + " air " + waterType.isAir());
                        log.add("empty air " + ((LegacyFluidType) LegacyFluidTypes.emptyType().value()).isAir());
                        return log;
                    }

                    public static List<String> entities() {
                        List<String> log = new ArrayList<>();
                        MappedRegistry<Fluid> fluids = new MappedRegistry<>(null, null, false);
                        Fluid water = new HostFluid("block.minecraft.water");
                        Fluids.EMPTY = new HostFluid("block.minecraft.air");
                        fluids.put(Identifier.withDefaultNamespace("water"), water);
                        fluids.put(Identifier.withDefaultNamespace("empty"), Fluids.EMPTY);
                        BuiltInRegistries.FLUID = fluids;
                        BuiltInRegistries.ITEM = new MappedRegistry<>(null, null, false);

                        DeferredRegister<Object> types = LegacyFluidTypes.create(LegacyFluidTypes.fluidTypeKey(), "oldmod");
                        DeferredHolder<Object, Object> blood = types.register("blood", () -> new LegacyFluidType(LegacyFluidType.Properties.create()));
                        Fluid bloodFluid = new OwnTypeFluid(blood);
                        fluids.put(Identifier.fromNamespaceAndPath("oldmod", "blood"), bloodFluid);
                        LegacyFluidType bloodType = (LegacyFluidType) blood.get();
                        log.add("own type found by scan " + (LegacyFluidTypes.fluidOf(bloodType) == bloodFluid));
                        log.add("own type read " + (LegacyFluidTypes.forFluid(bloodFluid) == bloodType));

                        Crab crab = new Crab();
                        log.add("in a fluid " + LegacyFluidTypes.isInFluidType(crab));
                        crab.touching().put(water, 0.4);
                        log.add("in a fluid " + LegacyFluidTypes.isInFluidType(crab) + ", in water "
                                + LegacyFluidTypes.isInFluidType(crab, LegacyFluidTypes.forFluid(water)) + ", in blood "
                                + LegacyFluidTypes.isInFluidType(crab, bloodType));
                        log.add("pushed by water " + crab.isPushedByFluid(water) + ", by blood " + crab.isPushedByFluid(bloodFluid));
                        log.add("dismounts in water " + crab.dismountsUnderFluid(fluids.wrapAsHolder(water), null) + ", in blood "
                                + crab.dismountsUnderFluid(fluids.wrapAsHolder(bloodFluid), null));
                        log.add("old calls pushed " + LegacyFluidTypes.isPushedByFluid(crab, bloodType) + ", ridden "
                                + LegacyFluidTypes.canBeRiddenUnderFluidType(crab, bloodType, null));
                        return log;
                    }
                }""");
        return s;
    }

    // Compiles the stand-ins against the rebuilt classes and loads both in one loader, as a mod jar would hold them.
    private static URLClassLoader load(Path dir) throws Exception {
        Path src = dir.resolve("src");
        Path out = dir.resolve("out");
        for (String rebuilt : REBUILT) {
            try (InputStream in = LegacyFluidsRuntimeTest.class.getClassLoader().getResourceAsStream(rebuilt + ".class")) {
                assertNotNull(in, rebuilt + " is on the test classpath");
                Path copy = out.resolve(rebuilt + ".class");
                Files.createDirectories(copy.getParent());
                Files.write(copy, in.readAllBytes());
            }
        }
        List<String> files = new ArrayList<>();
        for (Map.Entry<String, String> source : sources().entrySet()) {
            Path file = src.resolve(source.getKey());
            Files.createDirectories(file.getParent());
            Files.writeString(file, source.getValue());
            files.add(file.toString());
        }
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler, "a JDK compiler");
        List<String> args = new ArrayList<>(List.of("-nowarn", "-cp", out.toString(), "-d", out.toString()));
        args.addAll(files);
        assertEquals(0, compiler.run(null, null, null, args.toArray(new String[0])), "stand-ins compile");
        return new URLClassLoader(new URL[] {out.toUri().toURL()}, ClassLoader.getPlatformClassLoader());
    }
}
