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

/** The rebuilt particle, renderer and menu screen events post while 26.4-shaped client registries fill, and register into them. */
class LegacyClientRegistrationsRuntimeTest {

    private static final String ROOT = "com/retromod/legacyapi/neoforge/client/registries/";
    private static final List<String> REBUILT = List.of(ROOT + "LegacyClientRegistrations", ROOT + "LegacyClientRegistrationPost",
            ROOT + "LegacyClientRegistrationPost$Kind", ROOT + "LegacyRegistryEvent", ROOT + "LegacyRegistryEvent$Entry",
            ROOT + "LegacyParticleProvidersEvent", ROOT + "LegacyRenderersEvent", ROOT + "LegacyMenuScreensEvent",
            ROOT + "LegacyItemModelsEvent", ROOT + "LegacyItemTintSourcesEvent", ROOT + "LegacyConditionalPropertiesEvent",
            ROOT + "LegacyRangeSelectPropertiesEvent", ROOT + "LegacySelectPropertiesEvent", ROOT + "LegacySpecialModelRenderersEvent",
            ROOT + "LegacySpriteSourcesEvent", ROOT + "LegacyModelLoadersEvent", ROOT + "LegacyBlockStateModelsEvent",
            ROOT + "LegacyDebugEntriesEvent", ROOT + "LegacyDebugEntriesEvent$Include", ROOT + "LegacyEnvironmentRenderersEvent",
            "com/retromod/shim/common/embedded/LegacyLog");

    // 26.4-shaped stand-ins for the loader and game types the rebuilt classes name, and a mod with old handlers.
    private static final Map<String, String> SOURCES = sources();

    @Test
    void eachOldEventRunsOnceAndFillsOnlyItsOwnRegistries(@TempDir Path dir) throws Exception {
        try (URLClassLoader loader = load(dir)) {
            @SuppressWarnings("unchecked")
            List<String> log = (List<String>) loader.loadClass("mod.Scenario").getMethod("run").invoke(null);
            assertEquals(List.of(
                    "renderers",
                    "retromod:block_entity_renderer=[oldmod:chest]",
                    "particles",
                    "retromod:particle_provider=[oldmod:spark, oldmod:special]",
                    "retromod:entity_renderer=[oldmod:ghost]",
                    "menus",
                    "retromod:menu_screen=[oldmod:crate]",
                    "spark provider from sprites for oldmod:spark"), log,
                    "the renderer event runs once at the first renderer registry, and each registry takes only its own entries");
        }
    }

    @Test
    void modelTypeAndDebugEventsFillTheirRegistriesAndProfiles(@TempDir Path dir) throws Exception {
        try (URLClassLoader loader = load(dir)) {
            @SuppressWarnings("unchecked")
            List<String> log = (List<String>) loader.loadClass("mod.Scenario").getMethod("runModels").invoke(null);
            assertEquals(List.of(
                    "block states",
                    "neoforge:block_state_model_type=[oldmod:layered]",
                    "item models",
                    "minecraft:item_model_type=[oldmod:gem]",
                    "neoforge:block_state_model_dispatcher_type=[oldmod:multipart]",
                    "debug entries",
                    "registered true true false, included true false",
                    "minecraft:debug_screen_entry=[oldmod:stats]",
                    "profile performance includes minecraft:debug_screen_entry/oldmod:stats as always"), log,
                    "each event runs once and its entries go into their own registries, profiles after the entries, and the"
                            + " debug event answers its queries from its own entries and the game's");
        }
    }

    private static Map<String, String> sources() {
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put("net/neoforged/bus/api/Event.java", """
                package net.neoforged.bus.api;
                public abstract class Event {}""");
        sources.put("net/neoforged/bus/api/EventPriority.java", """
                package net.neoforged.bus.api;
                public enum EventPriority { HIGHEST, HIGH, NORMAL, LOW, LOWEST }""");
        sources.put("net/neoforged/bus/api/IEventBus.java", """
                package net.neoforged.bus.api;
                import java.util.function.Consumer;
                public interface IEventBus {
                    <T extends Event> void addListener(Class<T> type, Consumer<T> listener);
                    <T extends Event> T post(EventPriority phase, T event);
                }""");
        sources.put("net/neoforged/fml/event/IModBusEvent.java", """
                package net.neoforged.fml.event;
                public interface IModBusEvent {}""");
        sources.put("net/neoforged/fml/ModContainer.java", """
                package net.neoforged.fml;
                public abstract class ModContainer {
                    public abstract String getNamespace();
                    public abstract net.neoforged.bus.api.IEventBus getEventBus();
                }""");
        sources.put("net/neoforged/fml/ModList.java", """
                package net.neoforged.fml;
                import java.util.List;
                public class ModList {
                    public static List<ModContainer> mods = List.of();
                    public static ModList get() { return new ModList(); }
                    public List<ModContainer> getSortedMods() { return mods; }
                }""");
        sources.put("net/neoforged/fml/ModLoadingContext.java", """
                package net.neoforged.fml;
                public class ModLoadingContext {
                    public static ModContainer active;
                    public static ModLoadingContext get() { return new ModLoadingContext(); }
                    public ModContainer getActiveContainer() { return active; }
                }""");
        sources.put("net/minecraft/resources/Identifier.java", """
                package net.minecraft.resources;
                public record Identifier(String namespace, String path) {
                    public static Identifier fromNamespaceAndPath(String namespace, String path) { return new Identifier(namespace, path); }
                    @Override public String toString() { return namespace + ":" + path; }
                }""");
        sources.put("net/minecraft/resources/ResourceKey.java", """
                package net.minecraft.resources;
                public final class ResourceKey<T> {
                    private final Identifier id;
                    private ResourceKey(Identifier id) { this.id = id; }
                    public static <T> ResourceKey<T> of(String namespace, String path) { return new ResourceKey<>(new Identifier(namespace, path)); }
                    public static <T> ResourceKey<T> create(ResourceKey<? extends net.minecraft.core.Registry<T>> registry, Identifier id) {
                        return new ResourceKey<>(new Identifier(registry.id.namespace(), registry.id.path() + "/" + id));
                    }
                    public Identifier identifier() { return id; }
                    @Override public boolean equals(Object other) { return other instanceof ResourceKey<?> key && key.id.equals(id); }
                    @Override public int hashCode() { return id.hashCode(); }
                    @Override public String toString() { return id.toString(); }
                }""");
        sources.put("net/minecraft/core/Registry.java", """
                package net.minecraft.core;
                import java.util.Optional;
                import net.minecraft.resources.ResourceKey;
                public interface Registry<T> {
                    Optional<ResourceKey<T>> getResourceKey(T value);
                    default boolean containsKey(net.minecraft.resources.Identifier id) { return false; }
                }""");
        sources.put("net/minecraft/core/DefaultedRegistry.java", """
                package net.minecraft.core;
                public interface DefaultedRegistry<T> extends Registry<T> {}""");
        sources.put("net/minecraft/core/registries/BuiltInRegistries.java", """
                package net.minecraft.core.registries;
                import net.minecraft.core.*;
                public class BuiltInRegistries {
                    public static Registry<net.minecraft.core.particles.ParticleType<?>> PARTICLE_TYPE;
                    public static DefaultedRegistry<net.minecraft.world.entity.EntityType<?>> ENTITY_TYPE;
                    public static Registry<net.minecraft.world.level.block.entity.BlockEntityType<?>> BLOCK_ENTITY_TYPE;
                    public static Registry<net.minecraft.world.inventory.MenuType<?>> MENU;
                }""");
        sources.put("net/minecraft/client/core/registries/ClientRegistries.java", """
                package net.minecraft.client.core.registries;
                import net.minecraft.core.Registry;
                import net.minecraft.resources.ResourceKey;
                public class ClientRegistries {
                    public static final ResourceKey<Registry<net.minecraft.client.particle.ParticleProvider<?>>> PARTICLE_PROVIDER =
                            ResourceKey.of("retromod", "particle_provider");
                    public static final ResourceKey<Registry<net.minecraft.client.renderer.entity.EntityRendererProvider<?>>> ENTITY_RENDERER =
                            ResourceKey.of("retromod", "entity_renderer");
                    public static final ResourceKey<Registry<net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider<?, ?>>>
                            BLOCK_ENTITY_RENDERER = ResourceKey.of("retromod", "block_entity_renderer");
                    public static final ResourceKey<Registry<net.minecraft.client.gui.screens.MenuScreens.ScreenConstructor<?, ?>>> MENU_SCREEN =
                            ResourceKey.of("retromod", "menu_screen");
                    public static final ResourceKey<Registry<Object>> ITEM_MODEL_TYPE = ResourceKey.of("minecraft", "item_model_type");
                    public static final ResourceKey<Registry<Object>> ITEM_TINT_SOURCE_TYPE = ResourceKey.of("minecraft", "item_tint_source_type");
                    public static final ResourceKey<Registry<Object>> CONDITIONAL_ITEM_MODEL_PROPERTY_TYPE = ResourceKey.of("minecraft", "conditional");
                    public static final ResourceKey<Registry<Object>> RANGE_SELECT_ITEM_MODEL_PROPERTY_TYPE = ResourceKey.of("minecraft", "range_select");
                    public static final ResourceKey<Registry<Object>> SELECT_ITEM_MODEL_PROPERTY_TYPE = ResourceKey.of("minecraft", "select");
                    public static final ResourceKey<Registry<Object>> SPECIAL_MODEL_RENDERER_TYPE = ResourceKey.of("minecraft", "special");
                    public static final ResourceKey<Registry<Object>> SPRITE_SOURCE_TYPE = ResourceKey.of("minecraft", "sprite_source");
                    public static final ResourceKey<Registry<Object>> DEBUG_SCREEN_ENTRY = ResourceKey.of("minecraft", "debug_screen_entry");
                }""");
        sources.put("net/minecraft/client/core/registries/BuiltInClientRegistries.java", """
                package net.minecraft.client.core.registries;
                import java.util.Optional;
                import net.minecraft.client.gui.components.debug.DebugScreenEntry;
                import net.minecraft.core.Registry;
                import net.minecraft.resources.*;
                public class BuiltInClientRegistries {
                    // Holds the one vanilla entry the scenario asks about.
                    public static final Registry<DebugScreenEntry> DEBUG_SCREEN_ENTRY = new Registry<>() {
                        public Optional<ResourceKey<DebugScreenEntry>> getResourceKey(DebugScreenEntry value) { return Optional.empty(); }
                        public boolean containsKey(Identifier id) { return id.toString().equals("minecraft:fps"); }
                    };
                }""");
        sources.put("net/neoforged/neoforge/client/registries/NeoForgeClientRegistries.java", """
                package net.neoforged.neoforge.client.registries;
                import net.minecraft.core.Registry;
                import net.minecraft.resources.ResourceKey;
                public final class NeoForgeClientRegistries {
                    public static final class Keys {
                        public static final ResourceKey<Registry<Object>> BLOCK_STATE_MODEL_DISPATCHER_TYPE =
                                ResourceKey.of("neoforge", "block_state_model_dispatcher_type");
                        public static final ResourceKey<Registry<Object>> BLOCK_STATE_MODEL_TYPE = ResourceKey.of("neoforge", "block_state_model_type");
                        public static final ResourceKey<Registry<Object>> UNBAKED_MODEL_LOADER = ResourceKey.of("neoforge", "unbaked_model_loader");
                        public static final ResourceKey<Registry<Object>> CUSTOM_CLOUDS_RENDERER = ResourceKey.of("neoforge", "custom_clouds_renderer");
                        public static final ResourceKey<Registry<Object>> CUSTOM_SKYBOX_RENDERER = ResourceKey.of("neoforge", "custom_skybox_renderer");
                        public static final ResourceKey<Registry<Object>> CUSTOM_WEATHER_EFFECT_RENDERER =
                                ResourceKey.of("neoforge", "custom_weather_effect_renderer");
                    }
                }""");
        for (String renderer : List.of("CustomCloudsRenderer", "CustomSkyboxRenderer", "CustomWeatherEffectRenderer")) {
            sources.put("net/neoforged/neoforge/client/" + renderer + ".java",
                    "package net.neoforged.neoforge.client;\npublic interface " + renderer + " {}");
        }
        sources.put("com/mojang/serialization/MapCodec.java", """
                package com.mojang.serialization;
                public record MapCodec<A>(String name) {}""");
        sources.put("net/minecraft/client/renderer/item/properties/select/SelectItemModelProperty.java", """
                package net.minecraft.client.renderer.item.properties.select;
                public interface SelectItemModelProperty<T> { record Type<P extends SelectItemModelProperty<T>, T>(Object codec) {} }""");
        sources.put("net/neoforged/neoforge/client/model/UnbakedModelLoader.java", """
                package net.neoforged.neoforge.client.model;
                public interface UnbakedModelLoader<T> {}""");
        sources.put("net/minecraft/client/gui/components/debug/DebugScreenEntry.java", """
                package net.minecraft.client.gui.components.debug;
                public interface DebugScreenEntry {}""");
        sources.put("net/minecraft/client/gui/components/debug/DebugScreenProfile.java", """
                package net.minecraft.client.gui.components.debug;
                public enum DebugScreenProfile { DEFAULT, PERFORMANCE }""");
        sources.put("net/minecraft/client/gui/components/debug/DebugScreenEntryStatus.java", """
                package net.minecraft.client.gui.components.debug;
                public enum DebugScreenEntryStatus { ALWAYS_ON, IN_OVERLAY, NEVER }""");
        sources.put("net/neoforged/neoforge/client/event/AppendDebugScreenProfilesEvent.java", """
                package net.neoforged.neoforge.client.event;
                import java.util.*;
                import net.minecraft.client.gui.components.debug.*;
                import net.minecraft.resources.ResourceKey;
                public final class AppendDebugScreenProfilesEvent extends net.neoforged.bus.api.Event
                        implements net.neoforged.fml.event.IModBusEvent {
                    public final List<String> included = new ArrayList<>();
                    public void includeInProfile(ResourceKey<DebugScreenEntry> entry, DebugScreenProfile profile, DebugScreenEntryStatus status) {
                        included.add("profile " + profile.name().toLowerCase(Locale.ROOT) + " includes " + entry + " as "
                                + status.name().toLowerCase(Locale.ROOT).replace("_on", ""));
                    }
                }""");
        sources.put("net/neoforged/neoforge/registries/RegisterEvent.java", """
                package net.neoforged.neoforge.registries;
                import java.util.*;
                import java.util.function.Supplier;
                import net.minecraft.core.Registry;
                import net.minecraft.resources.*;
                public class RegisterEvent extends net.neoforged.bus.api.Event implements net.neoforged.fml.event.IModBusEvent {
                    private final ResourceKey<? extends Registry<?>> key;
                    public final Map<Identifier, Object> registered = new LinkedHashMap<>();
                    public RegisterEvent(ResourceKey<? extends Registry<?>> key) { this.key = key; }
                    public ResourceKey<? extends Registry<?>> getRegistryKey() { return key; }
                    public <T> void register(ResourceKey<? extends Registry<T>> registry, Identifier id, Supplier<T> value) {
                        if (!registry.equals(key)) return;
                        if (registered.containsKey(id)) throw new IllegalStateException("duplicate " + id);
                        registered.put(id, value.get());
                    }
                }""");
        sources.put("net/minecraft/client/Minecraft.java", """
                package net.minecraft.client;
                public class Minecraft {}""");
        sources.put("net/minecraft/core/particles/ParticleOptions.java", """
                package net.minecraft.core.particles;
                public interface ParticleOptions {}""");
        sources.put("net/minecraft/core/particles/ParticleType.java", """
                package net.minecraft.core.particles;
                public class ParticleType<T extends ParticleOptions> {}""");
        sources.put("net/minecraft/client/particle/ParticleProvider.java", """
                package net.minecraft.client.particle;
                public interface ParticleProvider<T extends net.minecraft.core.particles.ParticleOptions> { String describe(); }""");
        sources.put("net/minecraft/client/particle/ParticleResources.java", """
                package net.minecraft.client.particle;
                import net.minecraft.core.particles.*;
                public class ParticleResources {
                    public interface SpriteParticleRegistration<T extends ParticleOptions> { ParticleProvider<T> create(String sprites); }
                    // NeoForge's own addition: it keeps the sprite set it hands the registration.
                    public static <T extends ParticleOptions> ParticleProvider<T> instantiateSpriteParticleRegistration(ParticleType<T> type,
                            SpriteParticleRegistration<T> registration) {
                        return registration.create("sprites for " + net.minecraft.core.registries.BuiltInRegistries.PARTICLE_TYPE
                                .getResourceKey(type).orElseThrow());
                    }
                }""");
        sources.put("net/minecraft/world/entity/Entity.java", """
                package net.minecraft.world.entity;
                public class Entity {}""");
        sources.put("net/minecraft/world/entity/EntityType.java", """
                package net.minecraft.world.entity;
                public class EntityType<T extends Entity> {}""");
        sources.put("net/minecraft/client/renderer/entity/EntityRendererProvider.java", """
                package net.minecraft.client.renderer.entity;
                public interface EntityRendererProvider<T> { Object create(Object context); }""");
        sources.put("net/minecraft/world/level/block/entity/BlockEntity.java", """
                package net.minecraft.world.level.block.entity;
                public class BlockEntity {}""");
        sources.put("net/minecraft/world/level/block/entity/BlockEntityType.java", """
                package net.minecraft.world.level.block.entity;
                public class BlockEntityType<T extends BlockEntity> {}""");
        sources.put("net/minecraft/client/renderer/blockentity/BlockEntityRendererProvider.java", """
                package net.minecraft.client.renderer.blockentity;
                public interface BlockEntityRendererProvider<T, S> { Object create(Object context); }""");
        sources.put("net/minecraft/world/inventory/AbstractContainerMenu.java", """
                package net.minecraft.world.inventory;
                public abstract class AbstractContainerMenu {}""");
        sources.put("net/minecraft/world/inventory/MenuType.java", """
                package net.minecraft.world.inventory;
                public class MenuType<T extends AbstractContainerMenu> {}""");
        sources.put("net/minecraft/client/gui/screens/MenuScreens.java", """
                package net.minecraft.client.gui.screens;
                public class MenuScreens { public interface ScreenConstructor<M, U> { Object create(Object menu); } }""");
        sources.put("mod/Scenario.java", """
                package mod;
                import com.retromod.legacyapi.neoforge.client.registries.*;
                import java.util.*;
                import java.util.function.Consumer;
                import net.minecraft.client.core.registries.ClientRegistries;
                import net.minecraft.core.*;
                import net.minecraft.core.particles.*;
                import net.minecraft.core.registries.BuiltInRegistries;
                import net.minecraft.resources.ResourceKey;
                import net.minecraft.world.entity.EntityType;
                import net.minecraft.world.inventory.MenuType;
                import net.minecraft.world.level.block.entity.BlockEntityType;
                import net.neoforged.bus.api.*;
                import net.neoforged.fml.*;
                import net.neoforged.neoforge.registries.RegisterEvent;

                // A mod with old client setup handlers, run through NeoForge 26.4's register events in a shuffled order.
                public final class Scenario {
                    static final class Bus implements IEventBus {
                        final Map<Class<?>, List<Consumer<Object>>> listeners = new HashMap<>();
                        @SuppressWarnings("unchecked")
                        public <T extends Event> void addListener(Class<T> type, Consumer<T> listener) {
                            listeners.computeIfAbsent(type, k -> new ArrayList<>()).add((Consumer<Object>) (Consumer<?>) listener);
                        }
                        public <T extends Event> T post(EventPriority phase, T event) {
                            if (phase == EventPriority.NORMAL) {
                                for (Consumer<Object> listener : listeners.getOrDefault(event.getClass(), List.of())) listener.accept(event);
                            }
                            return event;
                        }
                    }

                    static <T> Registry<T> registry(Map<Object, String> ids) {
                        return value -> Optional.ofNullable(ids.get(value)).map(path -> ResourceKey.<T>of("oldmod", path));
                    }

                    public static List<String> run() {
                        List<String> log = new ArrayList<>();
                        Bus bus = new Bus();
                        ModContainer mod = new ModContainer() {
                            public String getNamespace() { return "oldmod"; }
                            public IEventBus getEventBus() { return bus; }
                        };
                        ModList.mods = List.of(mod);
                        ModLoadingContext.active = mod;
                        ParticleType<ParticleOptions> spark = new ParticleType<>();
                        ParticleType<ParticleOptions> special = new ParticleType<>();
                        EntityType<?> ghost = new EntityType<>();
                        BlockEntityType<?> chest = new BlockEntityType<>();
                        MenuType<?> crate = new MenuType<>();
                        BuiltInRegistries.PARTICLE_TYPE = registry(Map.of(spark, "spark", special, "special"));
                        Registry<EntityType<?>> entities = registry(Map.of(ghost, "ghost"));
                        BuiltInRegistries.ENTITY_TYPE = entities::getResourceKey;
                        BuiltInRegistries.BLOCK_ENTITY_TYPE = registry(Map.of(chest, "chest"));
                        BuiltInRegistries.MENU = registry(Map.of(crate, "crate"));

                        // Two @Mod constructors in one jar each run the install; the copy listens once.
                        LegacyClientRegistrations.install();
                        LegacyClientRegistrations.install();
                        bus.addListener(LegacyParticleProvidersEvent.class, event -> {
                            log.add("particles");
                            event.registerSpriteSet(spark, sprites -> () -> "spark provider from " + sprites);
                            event.registerSpecial(special, () -> "special provider");
                        });
                        bus.addListener(LegacyRenderersEvent.class, event -> {
                            log.add("renderers");
                            event.registerEntityRenderer((EntityType) ghost, context -> "ghost renderer");
                            event.registerBlockEntityRenderer((BlockEntityType) chest, context -> "chest renderer");
                        });
                        bus.addListener(LegacyMenuScreensEvent.class, event -> {
                            log.add("menus");
                            event.register((MenuType) crate, menu -> "crate screen");
                        });

                        Object sparkProvider = null;
                        for (ResourceKey<?> key : List.of(ClientRegistries.BLOCK_ENTITY_RENDERER, ClientRegistries.PARTICLE_PROVIDER,
                                ClientRegistries.ENTITY_RENDERER, ClientRegistries.MENU_SCREEN)) {
                            RegisterEvent event = new RegisterEvent((ResourceKey) key);
                            bus.post(EventPriority.NORMAL, event);
                            log.add(key + "=" + event.registered.keySet());
                            if (key == ClientRegistries.PARTICLE_PROVIDER) {
                                sparkProvider = event.registered.get(net.minecraft.resources.Identifier.fromNamespaceAndPath("oldmod", "spark"));
                            }
                        }
                        log.add(((net.minecraft.client.particle.ParticleProvider<?>) sparkProvider).describe());
                        return log;
                    }

                    public static List<String> runModels() {
                        List<String> log = new ArrayList<>();
                        Bus bus = new Bus();
                        ModContainer mod = new ModContainer() {
                            public String getNamespace() { return "oldmod"; }
                            public IEventBus getEventBus() { return bus; }
                        };
                        ModList.mods = List.of(mod);
                        ModLoadingContext.active = mod;
                        LegacyClientRegistrations.install();
                        net.minecraft.resources.Identifier stats = net.minecraft.resources.Identifier.fromNamespaceAndPath("oldmod", "stats");
                        bus.addListener(LegacyItemModelsEvent.class, event -> {
                            log.add("item models");
                            event.register(net.minecraft.resources.Identifier.fromNamespaceAndPath("oldmod", "gem"),
                                    new com.mojang.serialization.MapCodec<>("gem"));
                        });
                        bus.addListener(LegacyBlockStateModelsEvent.class, event -> {
                            log.add("block states");
                            event.registerModel(net.minecraft.resources.Identifier.fromNamespaceAndPath("oldmod", "layered"),
                                    new com.mojang.serialization.MapCodec<>("layered"));
                            event.registerDefinition(net.minecraft.resources.Identifier.fromNamespaceAndPath("oldmod", "multipart"),
                                    new com.mojang.serialization.MapCodec<>("multipart"));
                        });
                        bus.addListener(LegacyDebugEntriesEvent.class, event -> {
                            log.add("debug entries");
                            event.register(stats, new net.minecraft.client.gui.components.debug.DebugScreenEntry() {});
                            event.includeInProfile(stats, net.minecraft.client.gui.components.debug.DebugScreenProfile.PERFORMANCE,
                                    net.minecraft.client.gui.components.debug.DebugScreenEntryStatus.ALWAYS_ON);
                            net.minecraft.resources.Identifier fps = net.minecraft.resources.Identifier.fromNamespaceAndPath("minecraft", "fps");
                            net.minecraft.resources.Identifier none = net.minecraft.resources.Identifier.fromNamespaceAndPath("oldmod", "none");
                            log.add("registered " + event.isRegistered(stats) + " " + event.isRegistered(fps) + " " + event.isRegistered(none)
                                    + ", included " + event.isIncludedInProfile(stats, net.minecraft.client.gui.components.debug.DebugScreenProfile.PERFORMANCE)
                                    + " " + event.isIncludedInProfile(stats, net.minecraft.client.gui.components.debug.DebugScreenProfile.DEFAULT));
                        });

                        for (ResourceKey<?> key : List.of(net.neoforged.neoforge.client.registries.NeoForgeClientRegistries.Keys.BLOCK_STATE_MODEL_TYPE,
                                ClientRegistries.ITEM_MODEL_TYPE,
                                net.neoforged.neoforge.client.registries.NeoForgeClientRegistries.Keys.BLOCK_STATE_MODEL_DISPATCHER_TYPE,
                                ClientRegistries.DEBUG_SCREEN_ENTRY)) {
                            RegisterEvent event = new RegisterEvent((ResourceKey) key);
                            bus.post(EventPriority.NORMAL, event);
                            log.add(key + "=" + event.registered.keySet());
                        }
                        net.neoforged.neoforge.client.event.AppendDebugScreenProfilesEvent profiles =
                                new net.neoforged.neoforge.client.event.AppendDebugScreenProfilesEvent();
                        bus.post(EventPriority.NORMAL, profiles);
                        log.addAll(profiles.included);
                        return log;
                    }
                }""");
        return sources;
    }

    // Compiles the stand-ins against the rebuilt classes and loads both in one loader, as a mod jar would hold them.
    private static URLClassLoader load(Path dir) throws Exception {
        Path src = dir.resolve("src");
        Path out = dir.resolve("out");
        for (String rebuilt : REBUILT) {
            try (InputStream in = LegacyClientRegistrationsRuntimeTest.class.getClassLoader().getResourceAsStream(rebuilt + ".class")) {
                assertNotNull(in, rebuilt + " is on the test classpath");
                Path copy = out.resolve(rebuilt + ".class");
                Files.createDirectories(copy.getParent());
                Files.write(copy, in.readAllBytes());
            }
        }
        List<String> files = new ArrayList<>();
        for (Map.Entry<String, String> source : SOURCES.entrySet()) {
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
