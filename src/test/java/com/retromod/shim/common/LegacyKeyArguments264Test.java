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

/** A 26.3 mod's resource-or-tag-key and resource-key arguments, and its LocateCommand calls, on 26.4's holder arguments. */
class LegacyKeyArguments264Test {

    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        RetromodTransformer.getInstance().clearRedirectsForTesting();
    }

    @Test
    @DisplayName("The arguments build as 26.4's holder arguments, and the old readers get keys back")
    void readersGetKeys(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir);
        assertEquals("resourceOrTag of minecraft:biome", run.call("mod/Calls", "orTagArgument").toString());
        assertEquals("resource of minecraft:loot_table", run.call("mod/Calls", "keyArgument").toString());
        Object context = run.loadClass("com.mojang.brigadier.context.CommandContext").getConstructor().newInstance();
        assertEquals("key minecraft:plains", run.call("mod/Calls", "orTagKey", context), "a parsed element reads as its key");
        assertEquals("key minecraft:chest", run.call("mod/Calls", "registryKey", context));
        assertEquals("pool", run.call("mod/Calls", "pool", context).toString(), "a pool reads through ResourceArgument");
    }

    @Test
    @DisplayName("LocateCommand prints a mod's own key result with its own text, and finds a tag's holders")
    void locateWithAnOldResult(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir);
        assertEquals("found #my:tag", run.call("mod/Calls", "showOwn"));
        assertEquals("Optional[named minecraft:tag/my:tag]", run.call("mod/Calls", "holdersOfTag").toString());
    }

    private static BridgeHarness.Run run(Path dir) throws Exception {
        Map<String, byte[]> host = BridgeHarness.compile(dir.resolve("new"), host264());
        Map<String, byte[]> old = BridgeHarness.compile(dir.resolve("old"), oldMod());
        Map<String, byte[]> mod = BridgeHarness.transform("26.4", LegacyCommandCalls264::register, BridgeHarness.only(old, "mod/"), host);
        return new BridgeHarness.Run(host, mod);
    }

    // The types both hosts share.
    private static Map<String, String> common() {
        Map<String, String> sources = new HashMap<>();
        sources.put("com/mojang/brigadier/arguments/ArgumentType.java", "package com.mojang.brigadier.arguments; public interface ArgumentType<T> {}");
        sources.put("com/mojang/brigadier/context/CommandContext.java", "package com.mojang.brigadier.context; public class CommandContext<S> {}");
        sources.put("com/mojang/brigadier/exceptions/DynamicCommandExceptionType.java",
                "package com.mojang.brigadier.exceptions; public class DynamicCommandExceptionType {}");
        sources.put("com/mojang/datafixers/util/Either.java", """
                package com.mojang.datafixers.util;
                import java.util.Optional;
                public final class Either<L, R> {
                    private final L l; private final R r;
                    private Either(L l, R r) { this.l = l; this.r = r; }
                    public static <L, R> Either<L, R> left(L value) { return new Either<>(value, null); }
                    public static <L, R> Either<L, R> right(R value) { return new Either<>(null, value); }
                    public Optional<L> left() { return Optional.ofNullable(l); }
                    public Optional<R> right() { return Optional.ofNullable(r); }
                }
                """);
        sources.put("com/mojang/datafixers/util/Pair.java", """
                package com.mojang.datafixers.util;
                public class Pair<F, S> { public Pair(F f, S s) {} }
                """);
        sources.put("net/minecraft/resources/ResourceKey.java", """
                package net.minecraft.resources;
                public class ResourceKey<T> {
                    private final String id;
                    public ResourceKey(String id) { this.id = id; }
                    public String toString() { return id; }
                }
                """);
        sources.put("net/minecraft/tags/TagKey.java", """
                package net.minecraft.tags;
                public class TagKey<T> { private final String id; public TagKey(String id) { this.id = id; } public String toString() { return id; } }
                """);
        sources.put("net/minecraft/core/HolderOwner.java", "package net.minecraft.core; public interface HolderOwner<T> {}");
        sources.put("net/minecraft/core/Holder.java", """
                package net.minecraft.core;
                public interface Holder<T> {
                    class Reference<T> implements Holder<T> {
                        private final net.minecraft.resources.ResourceKey<T> key;
                        public Reference(net.minecraft.resources.ResourceKey<T> key) { this.key = key; }
                        public static <T> Reference<T> createStandAlone(HolderOwner<T> owner, net.minecraft.resources.ResourceKey<T> key) { return new Reference<>(key); }
                        public net.minecraft.resources.ResourceKey<T> key() { return key; }
                        public String toString() { return "pool"; }
                    }
                }
                """);
        sources.put("net/minecraft/core/HolderSet.java", """
                package net.minecraft.core;
                public interface HolderSet<T> {
                    java.util.Optional<net.minecraft.tags.TagKey<T>> unwrapKey();
                    static <T> Direct<T> direct(java.util.List<? extends Holder<T>> holders) { return new Direct<>(); }
                    static <T> Named<T> emptyNamed(HolderOwner<T> owner, net.minecraft.tags.TagKey<T> key) { return new Named<>(key); }
                    class Direct<T> implements HolderSet<T> { public java.util.Optional<net.minecraft.tags.TagKey<T>> unwrapKey() { return java.util.Optional.empty(); } }
                    class Named<T> implements HolderSet<T> {
                        private final net.minecraft.tags.TagKey<T> key;
                        public Named(net.minecraft.tags.TagKey<T> key) { this.key = key; }
                        public java.util.Optional<net.minecraft.tags.TagKey<T>> unwrapKey() { return java.util.Optional.of(key); }
                        public String toString() { return "named minecraft:tag/" + key; }
                    }
                }
                """);
        sources.put("net/minecraft/core/Registry.java", """
                package net.minecraft.core;
                public interface Registry<T> {
                    java.util.Optional<Holder.Reference<T>> get(net.minecraft.resources.ResourceKey<T> key);
                    java.util.Optional<HolderSet.Named<T>> get(net.minecraft.tags.TagKey<T> tag);
                }
                """);
        sources.put("net/minecraft/core/BlockPos.java", "package net.minecraft.core; public class BlockPos {}");
        sources.put("net/minecraft/commands/CommandSourceStack.java", "package net.minecraft.commands; public class CommandSourceStack {}");
        return sources;
    }

    // 26.3: key arguments and a key result.
    private static Map<String, String> oldMod() {
        Map<String, String> sources = common();
        sources.put("net/minecraft/commands/arguments/ResourceOrTagKeyArgument.java", """
                package net.minecraft.commands.arguments;
                import com.mojang.datafixers.util.Either;
                import net.minecraft.resources.ResourceKey;
                import net.minecraft.tags.TagKey;
                public class ResourceOrTagKeyArgument<T> implements com.mojang.brigadier.arguments.ArgumentType<Object> {
                    public static <T> ResourceOrTagKeyArgument<T> resourceOrTagKey(ResourceKey registry) { return null; }
                    public static <T> Result<T> getResourceOrTagKey(com.mojang.brigadier.context.CommandContext<?> context, String name,
                            ResourceKey registry, com.mojang.brigadier.exceptions.DynamicCommandExceptionType error) { return null; }
                    public interface Result<T> extends java.util.function.Predicate<net.minecraft.core.Holder<T>> {
                        Either<ResourceKey<T>, TagKey<T>> unwrap();
                        <E> java.util.Optional<Result<E>> cast(ResourceKey registry);
                        String asPrintable();
                    }
                }
                """);
        sources.put("net/minecraft/commands/arguments/ResourceKeyArgument.java", """
                package net.minecraft.commands.arguments;
                import net.minecraft.resources.ResourceKey;
                public class ResourceKeyArgument<T> implements com.mojang.brigadier.arguments.ArgumentType<Object> {
                    public static <T> ResourceKeyArgument<T> key(ResourceKey registry) { return null; }
                    public static <T> ResourceKey<T> getRegistryKey(com.mojang.brigadier.context.CommandContext<?> context, String name,
                            ResourceKey registry, com.mojang.brigadier.exceptions.DynamicCommandExceptionType error) { return null; }
                    public static net.minecraft.core.Holder.Reference<Object> getStructureTemplatePool(com.mojang.brigadier.context.CommandContext<?> context, String name) { return null; }
                }
                """);
        sources.put("net/minecraft/server/commands/LocateCommand.java", """
                package net.minecraft.server.commands;
                import net.minecraft.commands.arguments.ResourceOrTagKeyArgument;
                public class LocateCommand {
                    public static int showLocateResult(net.minecraft.commands.CommandSourceStack source, ResourceOrTagKeyArgument.Result<?> result,
                            net.minecraft.core.BlockPos from, com.mojang.datafixers.util.Pair<net.minecraft.core.BlockPos, ?> found, String key,
                            boolean absoluteY, java.time.Duration took) { return 0; }
                    public static java.util.Optional<?> getHolders(ResourceOrTagKeyArgument.Result<?> result, net.minecraft.core.Registry<?> registry) { return null; }
                }
                """);
        sources.put("mod/Calls.java", """
                package mod;
                import com.mojang.brigadier.context.CommandContext;
                import com.mojang.datafixers.util.Either;
                import java.util.Optional;
                import net.minecraft.commands.arguments.ResourceKeyArgument;
                import net.minecraft.commands.arguments.ResourceOrTagKeyArgument;
                import net.minecraft.core.Holder;
                import net.minecraft.resources.ResourceKey;
                import net.minecraft.server.commands.LocateCommand;
                import net.minecraft.tags.TagKey;
                public class Calls {
                    public static Object use(com.mojang.brigadier.arguments.ArgumentType<?> type) { return type; }
                    public static Object orTagArgument() { return use(ResourceOrTagKeyArgument.resourceOrTagKey(new ResourceKey<>("minecraft:biome"))); }
                    public static Object keyArgument() { return use(ResourceKeyArgument.key(new ResourceKey<>("minecraft:loot_table"))); }
                    public static Object orTagKey(CommandContext<?> context) {
                        ResourceOrTagKeyArgument.Result<Object> result = ResourceOrTagKeyArgument.getResourceOrTagKey(context, "biome", new ResourceKey<>("minecraft:biome"), null);
                        return "key " + result.unwrap().left().orElseThrow();
                    }
                    public static Object registryKey(CommandContext<?> context) {
                        return "key " + ResourceKeyArgument.getRegistryKey(context, "table", new ResourceKey<>("minecraft:loot_table"), null);
                    }
                    public static Object pool(CommandContext<?> context) { return ResourceKeyArgument.getStructureTemplatePool(context, "pool"); }
                    public static Object showOwn() {
                        return LocateCommand.showLocateResult(null, own(), null, new com.mojang.datafixers.util.Pair<>(null, null), "found", false, null) == 1
                                ? "found #my:tag" : "missing";
                    }
                    public static Object holdersOfTag() {
                        net.minecraft.core.Registry<Object> registry = new net.minecraft.core.Registry<>() {
                            public Optional<Holder.Reference<Object>> get(ResourceKey<Object> key) { return Optional.empty(); }
                            public Optional<net.minecraft.core.HolderSet.Named<Object>> get(TagKey<Object> tag) { return Optional.of(new net.minecraft.core.HolderSet.Named<>(tag)); }
                        };
                        return LocateCommand.getHolders(own(), registry);
                    }
                    static ResourceOrTagKeyArgument.Result<Object> own() {
                        return new ResourceOrTagKeyArgument.Result<>() {
                            public Either<ResourceKey<Object>, TagKey<Object>> unwrap() { return Either.right(new TagKey<>("my:tag")); }
                            public <E> Optional<ResourceOrTagKeyArgument.Result<E>> cast(ResourceKey registry) { return Optional.empty(); }
                            public String asPrintable() { return "#my:tag"; }
                            public boolean test(Holder<Object> holder) { return false; }
                        };
                    }
                }
                """);
        return sources;
    }

    // 26.4: holder arguments only; LocateCommand reads the printable text and the tag through unwrap().
    private static Map<String, String> host264() {
        Map<String, String> sources = common();
        // The generated helper's game rule method names these, so its class verifies only where they exist.
        sources.put("net/minecraft/commands/arguments/SerializableArgument.java", """
                package net.minecraft.commands.arguments;
                public interface SerializableArgument<T> {
                    interface ContextFree<T> extends SerializableArgument<T> {}
                    interface BrigadierWrapper<T> extends com.mojang.brigadier.arguments.ArgumentType<T> { SerializableArgument<T> argument(); }
                }
                """);
        sources.put("net/minecraft/commands/arguments/BooleanArgument.java",
                "package net.minecraft.commands.arguments; public class BooleanArgument implements SerializableArgument.ContextFree<Boolean> {}");
        sources.put("net/minecraft/commands/arguments/IntegerArgument.java",
                "package net.minecraft.commands.arguments; public class IntegerArgument implements SerializableArgument.ContextFree<Integer> {}");
        sources.put("net/minecraft/commands/Wrapped.java", """
                package net.minecraft.commands;
                public record Wrapped(String what) implements com.mojang.brigadier.arguments.ArgumentType<Object> {
                    public String toString() { return what; }
                }
                """);
        sources.put("net/minecraft/commands/arguments/ResourceOrTagArgument.java", """
                package net.minecraft.commands.arguments;
                import com.mojang.datafixers.util.Either;
                import net.minecraft.core.Holder;
                import net.minecraft.core.HolderSet;
                import net.minecraft.resources.ResourceKey;
                public class ResourceOrTagArgument {
                    public static com.mojang.brigadier.arguments.ArgumentType<Object> resourceOrTag(ResourceKey registry) { return new net.minecraft.commands.Wrapped("resourceOrTag of " + registry); }
                    public static <T> Result<T> getResourceOrTag(com.mojang.brigadier.context.CommandContext<?> context, String name, ResourceKey registry) {
                        return new Result<>() {
                            public Either<Holder.Reference<T>, HolderSet.Named<T>> unwrap() { return Either.left(new Holder.Reference<>(new ResourceKey<>("minecraft:plains"))); }
                            public <E> java.util.Optional<Result<E>> cast(ResourceKey registry) { return java.util.Optional.empty(); }
                            public String asPrintable() { return "minecraft:plains"; }
                            public boolean test(Holder<T> holder) { return true; }
                        };
                    }
                    public interface Result<T> extends java.util.function.Predicate<Holder<T>> {
                        Either<Holder.Reference<T>, HolderSet.Named<T>> unwrap();
                        <E> java.util.Optional<Result<E>> cast(ResourceKey registry);
                        String asPrintable();
                    }
                }
                """);
        sources.put("net/minecraft/commands/arguments/ResourceArgument.java", """
                package net.minecraft.commands.arguments;
                import net.minecraft.core.Holder;
                import net.minecraft.resources.ResourceKey;
                public class ResourceArgument {
                    public static com.mojang.brigadier.arguments.ArgumentType<Object> resource(ResourceKey registry) { return new net.minecraft.commands.Wrapped("resource of " + registry); }
                    public static Holder.Reference<Object> getResource(com.mojang.brigadier.context.CommandContext<?> context, String name, ResourceKey registry) {
                        return new Holder.Reference<>(new ResourceKey<>("minecraft:chest"));
                    }
                    public static Holder.Reference<Object> getStructureTemplatePool(com.mojang.brigadier.context.CommandContext<?> context, String name) {
                        return new Holder.Reference<>(new ResourceKey<>("pool"));
                    }
                }
                """);
        sources.put("net/minecraft/server/commands/LocateCommand.java", """
                package net.minecraft.server.commands;
                import net.minecraft.commands.arguments.ResourceOrTagArgument;
                import net.minecraft.core.HolderSet;
                public class LocateCommand {
                    public static int showLocateResult(net.minecraft.commands.CommandSourceStack source, ResourceOrTagArgument.Result<?> result,
                            net.minecraft.core.BlockPos from, com.mojang.datafixers.util.Pair<net.minecraft.core.BlockPos, ?> found, String key,
                            boolean absoluteY, java.time.Duration took) {
                        // 26.4 reads the printable text, and the tag through unwrap(), as its own message does.
                        HolderSet.Named<?> tag = result.unwrap().right().orElseThrow();
                        return result.asPrintable().equals("#my:tag") && tag.unwrapKey().isPresent() ? 1 : 0;
                    }
                }
                """);
        return sources;
    }
}
