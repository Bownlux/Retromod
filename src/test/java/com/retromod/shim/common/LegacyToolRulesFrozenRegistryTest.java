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

import static org.junit.jupiter.api.Assertions.*;

/** The embedded 1.21.1 tool rule builder on a stand-in 26.4 block registry, while it takes registrations and after it froze. */
class LegacyToolRulesFrozenRegistryTest {

    private static final Path COMPILED = Path.of("target", "classes");
    private static final String RULES = "com/retromod/shim/common/embedded/LegacyToolRules";

    /** Stand-ins for the 26.4 registry and tool types; the block registry freezes like MappedRegistry. */
    private static final Map<String, String> HOST = Map.of(
            "net/minecraft/tags/TagKey.java", "package net.minecraft.tags; public record TagKey<T>(String id) {}",
            "net/minecraft/core/HolderOwner.java", "package net.minecraft.core; public interface HolderOwner<T> {}",
            "net/minecraft/core/Holder.java", "package net.minecraft.core; public interface Holder<T> {"
                    + " record Reference<T>(String key) implements Holder<T> {} }",
            "net/minecraft/core/HolderSet.java", "package net.minecraft.core; public interface HolderSet<T> {"
                    + " static <T> Named<T> emptyNamed(HolderOwner<T> owner, net.minecraft.tags.TagKey<T> key) { return new Named<>(owner, key, \"empty\"); }"
                    + " static <T> HolderSet<T> direct(java.util.List<? extends Holder<T>> holders) { return new Direct<>(java.util.List.copyOf(holders)); }"
                    + " record Direct<T>(java.util.List<Holder<T>> holders) implements HolderSet<T> {}"
                    + " record Named<T>(HolderOwner<T> owner, net.minecraft.tags.TagKey<T> key, String origin) implements HolderSet<T> {} }",
            "net/minecraft/core/HolderGetter.java", "package net.minecraft.core; import java.util.Optional;"
                    + " public interface HolderGetter<T> extends HolderOwner<T> {"
                    + " Optional<HolderSet.Named<T>> get(net.minecraft.tags.TagKey<T> tag);"
                    + " default HolderSet.Named<T> getOrThrow(net.minecraft.tags.TagKey<T> tag) { return get(tag).orElseThrow(); } }",
            "net/minecraft/core/Registry.java", "package net.minecraft.core; public interface Registry<T> extends HolderGetter<T> {"
                    + " Holder<T> wrapAsHolder(T value); }",
            "net/minecraft/core/WritableRegistry.java", "package net.minecraft.core; public interface WritableRegistry<T> extends Registry<T> {"
                    + " HolderGetter<T> createRegistrationLookup(); }",
            // Like 26.4's MappedRegistry: the frozen check comes first, and a frozen registry's tags are bound.
            "net/minecraft/core/StandInRegistry.java", "package net.minecraft.core; import java.util.*; import net.minecraft.tags.TagKey;"
                    + " public class StandInRegistry<T> implements WritableRegistry<T> {"
                    + " public boolean frozen; public int lookupsMade;"
                    + " public final Map<TagKey<T>, HolderSet.Named<T>> tags = new HashMap<>();"
                    + " public Holder<T> wrapAsHolder(T value) { return new Holder.Reference<>(String.valueOf(value)); }"
                    + " public Optional<HolderSet.Named<T>> get(TagKey<T> tag) {"
                    + "  if (!frozen) throw new IllegalStateException(\"Tags not bound\"); return Optional.ofNullable(tags.get(tag)); }"
                    + " public HolderGetter<T> createRegistrationLookup() {"
                    + "  if (frozen) throw new IllegalStateException(\"Registry is already frozen\");"
                    + "  lookupsMade++; StandInRegistry<T> self = this;"
                    + "  return tag -> Optional.of(self.tags.computeIfAbsent(tag, key -> new HolderSet.Named<>(self, key, \"registration\"))); } }",
            // 26.4 has no acquireBootstrapRegistrationLookup, so the rules ask the writable registry.
            "net/minecraft/core/registries/BuiltInRegistries.java", "package net.minecraft.core.registries;"
                    + " public class BuiltInRegistries { public static net.minecraft.core.Registry<Object> BLOCK; }",
            "net/minecraft/world/item/component/Tool.java", "package net.minecraft.world.item.component; import net.minecraft.core.HolderSet;"
                    + " public record Tool(java.util.List<Rule> rules, float speed, int damagePerBlock, boolean canDestroyBlocksInCreative) {"
                    + " public record Rule(HolderSet<Object> blocks, String kind, Float speed) {"
                    + "  public static Rule minesAndDrops(HolderSet<Object> blocks, float speed) { return new Rule(blocks, \"minesAndDrops\", speed); }"
                    + "  public static Rule deniesDrops(HolderSet<Object> blocks) { return new Rule(blocks, \"deniesDrops\", null); } } }");

    @Test
    @DisplayName("while the block registry takes registrations, a tag rule names the tag through its registration lookup")
    void bootstrapRuleUsesTheRegistrationLookup(@TempDir Path dir) throws Throwable {
        Game game = new Game(dir);
        Object registry = game.blockRegistry(false);

        Object rule = game.minesAndDrops(game.tagKey("c:shearable"), 1.5f);

        Object blocks = game.component(rule, "blocks");
        assertEquals("registration", game.component(blocks, "origin"), "the tag load binds a set asked for during bootstrap");
        assertEquals(1, game.field(registry, "lookupsMade"));
        assertEquals(1.5f, game.component(rule, "speed"));
    }

    @Test
    @DisplayName("after the freeze, a tag rule reads the frozen registry instead of failing the data load")
    void lateRuleReadsTheFrozenRegistry(@TempDir Path dir) throws Throwable {
        Game game = new Game(dir);
        Object registry = game.blockRegistry(true);
        Object leaves = game.named(registry, "minecraft:leaves", "bound");
        game.tags(registry).put(game.tagKey("minecraft:leaves"), leaves);

        Object bound = assertDoesNotThrow(() -> game.minesAndDrops(game.tagKey("minecraft:leaves"), 15f),
                "26.4 builds the shears' rules at data load, after the freeze");
        Object unbound = game.deniesDrops(game.tagKey("moonlight:shearable"));

        assertEquals(0, game.field(registry, "lookupsMade"), "no registration lookup on a frozen registry");
        assertSame(leaves, game.component(bound, "blocks"), "a tag the registry bound is its own set");
        Object empty = game.component(unbound, "blocks");
        assertEquals("empty", game.component(empty, "origin"), "a tag the registry has no set for is an empty named set");
        assertSame(registry, game.component(empty, "owner"), "the registry owns it, so it tests membership and serializes as the tag");
        assertEquals(game.tagKey("moonlight:shearable"), game.component(empty, "key"));
        assertEquals(1, game.tags(registry).size(), "the frozen registry gains no tag");
    }

    /** The stand-in host types and the embedded rule builder, in a class loader of their own. */
    private static final class Game {
        private final ClassLoader loader;

        Game(Path dir) throws Exception {
            Map<String, byte[]> classes = new HashMap<>(BridgeHarness.compile(dir, HOST));
            classes.put(RULES, Files.readAllBytes(COMPILED.resolve(RULES + ".class")));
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

        Object blockRegistry(boolean frozen) throws Exception {
            Object registry = type("net/minecraft/core/StandInRegistry").getConstructor().newInstance();
            registry.getClass().getField("frozen").setBoolean(registry, frozen);
            type("net/minecraft/core/registries/BuiltInRegistries").getField("BLOCK").set(null, registry);
            return registry;
        }

        Object tagKey(String id) throws Exception {
            return type("net/minecraft/tags/TagKey").getConstructor(String.class).newInstance(id);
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

        Object field(Object owner, String name) throws Exception {
            return owner.getClass().getField(name).get(owner);
        }

        Object component(Object record, String name) throws Exception {
            return record.getClass().getMethod(name).invoke(record);
        }

        Object minesAndDrops(Object blocks, float speed) throws Throwable {
            return call("minesAndDrops", new Class<?>[] {Object.class, float.class}, blocks, speed);
        }

        Object deniesDrops(Object blocks) throws Throwable {
            return call("deniesDrops", new Class<?>[] {Object.class}, blocks);
        }

        private Object call(String name, Class<?>[] parameters, Object... arguments) throws Throwable {
            try {
                return type(RULES).getMethod(name, parameters).invoke(null, arguments);
            } catch (InvocationTargetException failure) {
                throw failure.getCause();
            }
        }
    }
}
