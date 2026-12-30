/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.InvocationTargetException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/** The rebuilt acquireBootstrapRegistrationLookup on a stand-in registry while it takes registrations and after it froze. */
class LegacyBuiltInRegistriesRuntimeTest {

    private static final Path COMPILED = Path.of("target", "legacyapi-classes");
    private static final String CALLS = LegacyItems264.REGISTRY_CALLS;

    /** Stand-ins for the 26.4 registry types, with the freeze behavior MappedRegistry has. */
    private static final Map<String, String> HOST = Map.of(
            "net/minecraft/tags/TagKey.java", "package net.minecraft.tags; public record TagKey<T>(String id) {}",
            "net/minecraft/resources/ResourceKey.java", "package net.minecraft.resources; public record ResourceKey<T>(String id) {}",
            "net/minecraft/core/HolderOwner.java", "package net.minecraft.core; public interface HolderOwner<T> {}",
            "net/minecraft/core/Holder.java", "package net.minecraft.core; public interface Holder<T> {"
                    + " record Reference<T>(net.minecraft.resources.ResourceKey<T> key) implements Holder<T> {} }",
            "net/minecraft/core/HolderSet.java", "package net.minecraft.core; public interface HolderSet<T> {"
                    + " static <T> Named<T> emptyNamed(HolderOwner<T> owner, net.minecraft.tags.TagKey<T> key) { return new Named<>(owner, key, \"empty\"); }"
                    + " record Named<T>(HolderOwner<T> owner, net.minecraft.tags.TagKey<T> key, String origin) implements HolderSet<T> {} }",
            "net/minecraft/core/HolderGetter.java", "package net.minecraft.core; import java.util.Optional;"
                    + " public interface HolderGetter<T> extends HolderOwner<T> {"
                    + " Optional<Holder.Reference<T>> get(net.minecraft.resources.ResourceKey<T> key);"
                    + " Optional<HolderSet.Named<T>> get(net.minecraft.tags.TagKey<T> tag);"
                    + " default HolderSet.Named<T> getOrThrow(net.minecraft.tags.TagKey<T> tag) { return get(tag).orElseThrow(); } }",
            "net/minecraft/core/Registry.java", "package net.minecraft.core; public interface Registry<T> extends HolderGetter<T> {}",
            "net/minecraft/core/WritableRegistry.java", "package net.minecraft.core; public interface WritableRegistry<T> extends Registry<T> {"
                    + " HolderGetter<T> createRegistrationLookup(); }",
            // Like MappedRegistry, the frozen check comes before anything is made, and a frozen registry's tags are bound.
            "net/minecraft/core/StandInRegistry.java", "package net.minecraft.core; import java.util.*;"
                    + " import net.minecraft.resources.ResourceKey; import net.minecraft.tags.TagKey;"
                    + " public class StandInRegistry<T> implements WritableRegistry<T> {"
                    + " public boolean frozen; public HolderGetter<T> lastLookup; public int lookupsMade;"
                    + " public final Map<TagKey<T>, HolderSet.Named<T>> tags = new HashMap<>();"
                    + " public final Map<ResourceKey<T>, Holder.Reference<T>> holders = new HashMap<>();"
                    + " public Optional<Holder.Reference<T>> get(ResourceKey<T> key) { return Optional.ofNullable(holders.get(key)); }"
                    + " public Optional<HolderSet.Named<T>> get(TagKey<T> tag) {"
                    + "  if (!frozen) throw new IllegalStateException(\"Tags not bound\"); return Optional.ofNullable(tags.get(tag)); }"
                    + " public HolderGetter<T> createRegistrationLookup() {"
                    + "  if (frozen) throw new IllegalStateException(\"Registry is already frozen\");"
                    + "  lookupsMade++; StandInRegistry<T> self = this;"
                    + "  return lastLookup = new HolderGetter<T>() {"
                    + "   public Optional<Holder.Reference<T>> get(ResourceKey<T> key) { return Optional.of(self.holders.computeIfAbsent(key, Holder.Reference::new)); }"
                    + "   public Optional<HolderSet.Named<T>> get(TagKey<T> tag) {"
                    + "    return Optional.of(self.tags.computeIfAbsent(tag, key -> new HolderSet.Named<>(self, key, \"registration\"))); } }; } }",
            "net/minecraft/core/ReadOnlyRegistry.java", "package net.minecraft.core; import java.util.Optional;"
                    + " public class ReadOnlyRegistry<T> implements Registry<T> {"
                    + " public Optional<Holder.Reference<T>> get(net.minecraft.resources.ResourceKey<T> key) { return Optional.empty(); }"
                    + " public Optional<HolderSet.Named<T>> get(net.minecraft.tags.TagKey<T> tag) { return Optional.empty(); } }");

    @Test
    @DisplayName("while the registry takes registrations, the call returns the registry's own registration lookup")
    void bootstrapCallGetsTheRegistrationLookup(@TempDir Path dir) throws Throwable {
        Game game = new Game(dir);
        Object registry = game.registry(false);

        Object lookup = game.acquire(registry);

        assertSame(game.field(registry, "lastLookup"), lookup, "calls during bootstrap behave as the removed call did");
        assertEquals("registration", game.origin(game.getOrThrow(lookup, "c:shearable")), "the tag load binds a tag asked for here");
    }

    @Test
    @DisplayName("after the freeze, the call answers from the frozen registry and makes no registration lookup")
    void lateCallReadsTheFrozenRegistry(@TempDir Path dir) throws Throwable {
        Game game = new Game(dir);
        Object registry = game.registry(true);
        Object leaves = game.named(registry, "minecraft:leaves", "bound");
        game.tags(registry).put(game.tagKey("minecraft:leaves"), leaves);
        Object cobweb = game.holder("minecraft:cobweb");
        game.holders(registry).put(game.resourceKey("minecraft:cobweb"), cobweb);

        Object lookup = assertDoesNotThrow(() -> game.acquire(registry), "a frozen registry must not fail a late caller");

        assertEquals(0, game.field(registry, "lookupsMade"), "no registration lookup on a frozen registry");
        assertSame(leaves, game.getOrThrow(lookup, "minecraft:leaves"), "a tag the registry bound is its own set");
        Object shearable = game.getOrThrow(lookup, "moonlight:shearable");
        assertEquals("empty", game.origin(shearable), "a tag the registry has no set for is an empty named set");
        assertSame(registry, game.component(shearable, "owner"), "the registry owns it, so it serializes as the tag");
        assertEquals(game.tagKey("moonlight:shearable"), game.component(shearable, "key"));
        assertEquals(1, game.tags(registry).size(), "the frozen registry gains no tag");
        assertEquals(Optional.of(cobweb), game.get(lookup, "minecraft:cobweb"), "a registered entry is the registry's own holder");
        assertEquals(Optional.empty(), game.get(lookup, "mod:unregistered"), "a frozen registry makes no new holder");
    }

    @Test
    @DisplayName("a registry that takes no registrations still fails the cast, as the removed call did")
    void readOnlyRegistryFailsTheCast(@TempDir Path dir) throws Throwable {
        Game game = new Game(dir);
        Object registry = game.type("net/minecraft/core/ReadOnlyRegistry").getConstructor().newInstance();

        assertThrows(ClassCastException.class, () -> game.acquire(registry));
    }

    /** The stand-in registry types and the rebuilt class, in a class loader of their own. */
    private static final class Game {
        private final ClassLoader loader;

        Game(Path dir) throws Exception {
            Map<String, byte[]> classes = new HashMap<>(BridgeHarness.compile(dir, HOST));
            for (String name : new String[] {CALLS, CALLS + "$FrozenLookup"}) {
                classes.put(name, Files.readAllBytes(COMPILED.resolve(name + ".class")));
            }
            loader = new ClassLoader(ClassLoader.getPlatformClassLoader()) {
                @Override
                protected Class<?> findClass(String name) throws ClassNotFoundException {
                    byte[] bytes = classes.get(name.replace('.', '/'));
                    if (bytes == null) throw new ClassNotFoundException(name);
                    return defineClass(name, bytes, 0, bytes.length);
                }
            };
        }

        Class<?> type(String name) throws ClassNotFoundException {
            return Class.forName(name.replace('/', '.'), true, loader);
        }

        Object registry(boolean frozen) throws Exception {
            Object registry = type("net/minecraft/core/StandInRegistry").getConstructor().newInstance();
            registry.getClass().getField("frozen").setBoolean(registry, frozen);
            return registry;
        }

        Object tagKey(String id) throws Exception {
            return type("net/minecraft/tags/TagKey").getConstructor(String.class).newInstance(id);
        }

        Object resourceKey(String id) throws Exception {
            return type("net/minecraft/resources/ResourceKey").getConstructor(String.class).newInstance(id);
        }

        Object holder(String id) throws Exception {
            return type("net/minecraft/core/Holder$Reference").getConstructor(type("net/minecraft/resources/ResourceKey"))
                    .newInstance(resourceKey(id));
        }

        @SuppressWarnings("unchecked")
        Map<Object, Object> holders(Object registry) throws Exception {
            return (Map<Object, Object>) registry.getClass().getField("holders").get(registry);
        }

        Object named(Object owner, String id, String origin) throws Exception {
            return type("net/minecraft/core/HolderSet$Named")
                    .getConstructor(type("net/minecraft/core/HolderOwner"), type("net/minecraft/tags/TagKey"), String.class)
                    .newInstance(owner, tagKey(id), origin);
        }

        @SuppressWarnings("unchecked")
        Map<Object, Object> tags(Object registry) throws Exception {
            return (Map<Object, Object>) registry.getClass().getField("tags").get(registry);
        }

        Object field(Object registry, String name) throws Exception {
            return registry.getClass().getField(name).get(registry);
        }

        Object component(Object named, String name) throws Exception {
            return named.getClass().getMethod(name).invoke(named);
        }

        String origin(Object named) throws Exception {
            return (String) component(named, "origin");
        }

        Object acquire(Object registry) throws Throwable {
            try {
                return type(CALLS).getMethod("acquireBootstrapRegistrationLookup", type("net/minecraft/core/Registry"))
                        .invoke(null, registry);
            } catch (InvocationTargetException failure) {
                throw failure.getCause();
            }
        }

        Object getOrThrow(Object lookup, String tag) throws Exception {
            return type("net/minecraft/core/HolderGetter").getMethod("getOrThrow", type("net/minecraft/tags/TagKey"))
                    .invoke(lookup, tagKey(tag));
        }

        Object get(Object lookup, String key) throws Exception {
            return type("net/minecraft/core/HolderGetter").getMethod("get", type("net/minecraft/resources/ResourceKey"))
                    .invoke(lookup, resourceKey(key));
        }
    }
}
