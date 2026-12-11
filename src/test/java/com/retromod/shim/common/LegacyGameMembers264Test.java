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
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** A 26.3 mod's text, debug, parsing, pathing, spawn, menu, drop and shears calls answer on 26.4 as they did on 26.3. */
class LegacyGameMembers264Test {

    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        RetromodTransformer.getInstance().clearRedirectsForTesting();
    }

    @Test
    @DisplayName("toFlatList splits a component into one styled component per run of text, skipping empty runs")
    void flatList(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir);
        assertEquals("[ab@plain, cd@bold]", run.call("mod/Calls", "flat").toString());
        assertEquals("[ab@red, cd@bold]", run.call("mod/Calls", "flatFrom").toString(), "the start style fills unstyled runs");
    }

    @Test
    @DisplayName("The in-IDE flag reads false, a pause hands its error back, and a log-and-pause call only logs")
    void developmentHooks(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir);
        assertEquals(Boolean.FALSE, run.call("mod/Calls", "inIde"));
        assertEquals("boom", run.call("mod/Calls", "paused"));
        assertEquals("logged", run.call("mod/Calls", "logged"));
    }

    @Test
    @DisplayName("A collector without problems is empty, tag parsing reads the same reader, and the old path types keep their roles")
    void smallReshapes(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir);
        assertEquals("true false", run.call("mod/Calls", "emptiness"));
        assertEquals("parsed {a:1}", run.call("mod/Calls", "parse", "{a:1}"));
        assertEquals("AVOID_IN_AIR STICKY", run.call("mod/Calls", "pathTypes"));
    }

    @Test
    @DisplayName("Spawn info drops the seed and debug flag, which read as 26.4 has them: no seed, not debug")
    void spawnInfo(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir);
        assertEquals("flat=true sea=63 seed=0 debug=false", run.call("mod/Calls", "spawnInfo"));
        assertEquals("CommonListenerCookie[gameProfile=null, latency=5, clientInformation=null, transferred=true, debugInfo=fresh debug info]",
                run.call("mod/Calls", "cookie").toString());
    }

    @Test
    @DisplayName("The stonecutter counts its visible recipes, drops come from no entity and no tool, and shears get a tool")
    void itemsAndBlocks(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir);
        assertEquals(3, run.call("mod/Calls", "recipes"));
        assertEquals(List.of("drop by null with empty"), run.call("mod/Calls", "drops"));
        assertEquals("tool from built-in registries", run.call("mod/Calls", "shears").toString());
    }

    @Test
    @DisplayName("Registry ops made from a lookup provider hand the old reader that provider through the adapter it expects")
    void registryOps(@TempDir Path dir) throws Throwable {
        assertEquals("adapter of provider", run(dir).call("mod/Calls", "registryOps"));
    }

    @Test
    @DisplayName("A structure generates without the reference count, which the new start then takes")
    void structureGenerate(@TempDir Path dir) throws Throwable {
        assertEquals("start with 3 references", run(dir).call("mod/Calls", "generate"));
    }

    @Test
    @DisplayName("Typed data round trips go to the rebuilt reader, which 26.4's Util no longer has")
    void typedData(@TempDir Path dir) throws Throwable {
        Map<String, byte[]> host = BridgeHarness.compile(dir.resolve("new"), host(true));
        Map<String, byte[]> old = BridgeHarness.compile(dir.resolve("old"), oldMod());
        Map<String, byte[]> mod = BridgeHarness.transform("26.4", LegacyGameMembers264::register, BridgeHarness.only(old, "mod/"), host);
        String rebuilt = LegacyGameMembers264.TYPED_DATA;
        assertEquals(List.of(rebuilt + ".writeAndReadTypedOrThrow(Lcom/mojang/datafixers/Typed;Lcom/mojang/datafixers/types/Type;"
                + "Ljava/util/function/UnaryOperator;)Lcom/mojang/datafixers/Typed;", rebuilt + ".readTypedOrThrow(Lcom/mojang/datafixers/types/Type;"
                + "Lcom/mojang/serialization/Dynamic;Z)Lcom/mojang/datafixers/Typed;"), BridgeHarness.calls(mod.get("mod/Calls"), "typedData"));
    }

    @Test
    @DisplayName("An id codec made from a map reads and writes the map's ids, and refuses an id the map lacks")
    void idMapper(@TempDir Path dir) throws Throwable {
        assertEquals("b 2 refused", run(dir).call("mod/Calls", "idMapper"));
    }

    private static BridgeHarness.Run run(Path dir) throws Exception {
        Map<String, byte[]> host = BridgeHarness.compile(dir.resolve("new"), host(true));
        Map<String, byte[]> old = BridgeHarness.compile(dir.resolve("old"), oldMod());
        Map<String, byte[]> mod = BridgeHarness.transform("26.4", LegacyGameMembers264::register, BridgeHarness.only(old, "mod/"), host);
        return new BridgeHarness.Run(host, mod);
    }

    private static Map<String, String> oldMod() {
        Map<String, String> sources = host(false);
        sources.put("mod/Calls.java", """
                package mod;
                import java.util.Optional;
                import net.minecraft.network.chat.*;
                import net.minecraft.network.protocol.game.CommonPlayerSpawnInfo;
                public class Calls {
                    public static void typedData() {
                        net.minecraft.util.Util.writeAndReadTypedOrThrow(null, null, null);
                        net.minecraft.util.Util.readTypedOrThrow(null, null, true);
                    }
                    public static Object cookie() { return new net.minecraft.server.network.CommonListenerCookie(null, 5, null, true); }
                    public static String idMapper() {
                        net.minecraft.network.codec.StreamCodec<String> codec = net.minecraft.network.codec.ByteBufCodecs.idMapper(new net.minecraft.core.Ids());
                        String missing;
                        try { codec.byId().apply(9); missing = "found"; } catch (IllegalArgumentException e) { missing = "refused"; }
                        return codec.byId().apply(1) + " " + codec.toId().applyAsInt("c") + " " + missing;
                    }
                    static Component text() { return new Runs(); }
                    public static Object flat() { return text().toFlatList(); }
                    public static Object flatFrom() { return text().toFlatList(Style.RED); }
                    public static boolean inIde() { return net.minecraft.SharedConstants.IS_RUNNING_IN_IDE; }
                    public static String paused() { return net.minecraft.util.Util.pauseInIde(new IllegalStateException("boom")).getMessage(); }
                    public static String logged() {
                        net.minecraft.util.Util.logAndPauseIfInIde("a mod's warning");
                        net.minecraft.util.Util.logAndPauseIfInIde("a mod's error", new IllegalStateException());
                        return "logged";
                    }
                    public static String emptiness() {
                        return new net.minecraft.util.ProblemReporter.Collector(false).isEmpty() + " " + new net.minecraft.util.ProblemReporter.Collector(true).isEmpty();
                    }
                    public static String parse(String text) throws Exception {
                        return "parsed " + new net.minecraft.nbt.TagParser().parseFully(new com.mojang.brigadier.StringReader(text));
                    }
                    public static String pathTypes() {
                        return net.minecraft.world.level.pathfinder.PathType.COCOA + " " + net.minecraft.world.level.pathfinder.PathType.STICKY_HONEY;
                    }
                    public static String spawnInfo() {
                        CommonPlayerSpawnInfo info = new CommonPlayerSpawnInfo(null, null, 42L, null, Optional.empty(), true, true, Optional.empty(), 0, 63);
                        return "flat=" + info.isFlat() + " sea=" + info.seaLevel() + " seed=" + info.seed() + " debug=" + info.isDebug();
                    }
                    public static int recipes() { return new net.minecraft.world.inventory.StonecutterMenu().getNumberOfVisibleRecipes(); }
                    public static Object drops() { return net.minecraft.world.level.block.Block.getDrops(null, null, null, null); }
                    public static String generate() {
                        net.minecraft.world.level.levelgen.structure.StructureStart start = new net.minecraft.world.level.levelgen.structure.Structure()
                                .generate(null, null, null, null, null, null, null, null, 7L, null, 3, null, null);
                        return "start with " + start.references + " references";
                    }
                    public static Object shears() { return net.minecraft.world.item.ShearsItem.createToolProperties(); }
                    public static String registryOps() {
                        net.minecraft.core.HolderLookup.Provider provider = new net.minecraft.core.HolderLookup.Provider() {
                            public String toString() { return "provider"; }
                        };
                        net.minecraft.resources.RegistryOps<Object> ops =
                                net.minecraft.resources.RegistryOps.create(null, new net.minecraft.resources.RegistryOps.HolderLookupAdapter(provider));
                        return ops.lookupProvider instanceof net.minecraft.resources.RegistryOps.HolderLookupAdapter adapter
                                ? "adapter of " + adapter.lookupProvider : "none";
                    }
                }
                """);
        return sources;
    }

    // 26.3 (the old members) or 26.4 (their replacements), each with only what the calls above reach.
    private static Map<String, String> host(boolean is264) {
        Map<String, String> sources = new HashMap<>();
        // DataFixerUpper's typed values, which 26.3's Util read and wrote.
        sources.put("com/mojang/datafixers/Typed.java", "package com.mojang.datafixers; public final class Typed<A> {}");
        sources.put("com/mojang/datafixers/types/Type.java", "package com.mojang.datafixers.types; public abstract class Type<A> {}");
        sources.put("com/mojang/serialization/Dynamic.java", "package com.mojang.serialization; public class Dynamic<T> {}");
        // A listener cookie: 26.4 adds the client's debug info last.
        sources.put("com/mojang/authlib/GameProfile.java", "package com.mojang.authlib; public class GameProfile {}");
        sources.put("net/minecraft/server/level/ClientInformation.java", "package net.minecraft.server.level; public class ClientInformation {}");
        sources.put("net/minecraft/server/network/ClientDebugInfo.java", """
                package net.minecraft.server.network;
                public class ClientDebugInfo { public String toString() { return "fresh debug info"; } }
                """);
        sources.put("net/minecraft/server/network/CommonListenerCookie.java", "package net.minecraft.server.network; public record CommonListenerCookie("
                + "com.mojang.authlib.GameProfile gameProfile, int latency, net.minecraft.server.level.ClientInformation clientInformation, boolean transferred"
                + (is264 ? ", ClientDebugInfo debugInfo" : "") + ") {}");
        // Ids and id codecs: 26.4 keeps only the codec built from the two lookups.
        sources.put("net/minecraft/core/IdMap.java", """
                package net.minecraft.core;
                public interface IdMap<T> {
                    T byId(int id);
                    int getId(T value);
                    default int getIdOrThrow(T value) { int id = getId(value); if (id < 0) throw new IllegalArgumentException(); return id; }
                }
                """);
        sources.put("net/minecraft/core/Ids.java", """
                package net.minecraft.core;
                public class Ids implements IdMap<String> {
                    private final java.util.List<String> values = java.util.List.of("a", "b", "c");
                    public String byId(int id) { return id >= 0 && id < values.size() ? values.get(id) : null; }
                    public int getId(String value) { return values.indexOf(value); }
                }
                """);
        sources.put("net/minecraft/network/codec/StreamCodec.java", """
                package net.minecraft.network.codec;
                public record StreamCodec<V>(java.util.function.IntFunction<V> byId, java.util.function.ToIntFunction<V> toId) {}
                """);
        sources.put("net/minecraft/network/codec/ByteBufCodecs.java", is264 ? """
                package net.minecraft.network.codec;
                public interface ByteBufCodecs {
                    static <T> StreamCodec<T> idMapper(java.util.function.IntFunction<T> byId, java.util.function.ToIntFunction<T> toId) {
                        return new StreamCodec<>(byId, toId);
                    }
                }
                """ : """
                package net.minecraft.network.codec;
                public interface ByteBufCodecs {
                    static <T> StreamCodec<T> idMapper(net.minecraft.core.IdMap<T> map) { return null; }
                }
                """);
        String visit = is264 ? "visitUnbounded" : "visit";
        sources.put("net/minecraft/network/chat/Style.java", """
                package net.minecraft.network.chat;
                public record Style(String name) {
                    public static final Style EMPTY = new Style("plain"), RED = new Style("red"), BOLD = new Style("bold");
                }
                """);
        sources.put("net/minecraft/network/chat/FormattedText.java", """
                package net.minecraft.network.chat;
                public interface FormattedText {
                    interface StyledContentConsumer<T> { java.util.Optional<T> accept(Style style, String text); }
                    default <T> java.util.Optional<T> %s(StyledContentConsumer<T> consumer, Style style) { return java.util.Optional.empty(); }
                }
                """.formatted(visit));
        sources.put("net/minecraft/network/chat/Component.java", """
                package net.minecraft.network.chat;
                public interface Component extends FormattedText {
                    static MutableComponent literal(String text) { return new MutableComponent(text, Style.EMPTY); }
                    %s
                }
                """.formatted(is264 ? "" : "default java.util.List<Component> toFlatList() { return null; } "
                + "default java.util.List<Component> toFlatList(Style style) { return null; }"));
        // A component of two runs, "ab" in the start style and "cd" in bold, with an empty bold run between.
        sources.put("net/minecraft/network/chat/Runs.java", """
                package net.minecraft.network.chat;
                import java.util.Optional;
                public class Runs implements Component {
                    public <T> Optional<T> %s(FormattedText.StyledContentConsumer<T> consumer, Style style) {
                        consumer.accept(style, "ab");
                        consumer.accept(Style.BOLD, "");
                        return consumer.accept(Style.BOLD, "cd");
                    }
                }
                """.formatted(visit));
        sources.put("net/minecraft/network/chat/MutableComponent.java", """
                package net.minecraft.network.chat;
                public class MutableComponent implements Component {
                    private final String text; private final Style style;
                    MutableComponent(String text, Style style) { this.text = text; this.style = style; }
                    public MutableComponent withStyle(Style style) { return new MutableComponent(text, style); }
                    public String toString() { return text + "@" + style.name(); }
                }
                """);
        sources.put("net/minecraft/SharedConstants.java",
                "package net.minecraft; public class SharedConstants { %s }".formatted(is264 ? "" : "public static boolean IS_RUNNING_IN_IDE;"));
        sources.put("net/minecraft/util/Util.java", "package net.minecraft.util; public class Util { %s }".formatted(is264 ? ""
                : "public static <T extends Throwable> T pauseInIde(T t) { return t; } public static void logAndPauseIfInIde(String s) {}"
                        + " public static void logAndPauseIfInIde(String s, Throwable t) {}"
                        + " public static <A, B> com.mojang.datafixers.Typed<B> writeAndReadTypedOrThrow(com.mojang.datafixers.Typed<A> typed,"
                        + " com.mojang.datafixers.types.Type<B> type, java.util.function.UnaryOperator<com.mojang.serialization.Dynamic<?>> fix) { return null; }"
                        + " public static <T> com.mojang.datafixers.Typed<T> readTypedOrThrow(com.mojang.datafixers.types.Type<T> type,"
                        + " com.mojang.serialization.Dynamic<?> data, boolean partial) { return null; }"));
        sources.put("net/minecraft/util/ProblemReporter.java", """
                package net.minecraft.util;
                public interface ProblemReporter {
                    class Collector implements ProblemReporter {
                        private final boolean problems;
                        public Collector(boolean problems) { this.problems = problems; }
                        %s
                    }
                }
                """.formatted(is264 ? "public boolean hasAnyProblems() { return problems; }" : "public boolean isEmpty() { return !problems; }"));
        sources.put("com/mojang/brigadier/StringReader.java", """
                package com.mojang.brigadier;
                public class StringReader { public final String text; public StringReader(String text) { this.text = text; } }
                """);
        sources.put("net/minecraft/util/parsing/packrat/commands/CommandParserState.java", """
                package net.minecraft.util.parsing.packrat.commands;
                public interface CommandParserState {
                    com.mojang.brigadier.StringReader reader();
                    static CommandParserState simple(com.mojang.brigadier.StringReader reader) { return () -> reader; }
                }
                """);
        sources.put("net/minecraft/nbt/TagParser.java", """
                package net.minecraft.nbt;
                public class TagParser<T> {
                    %s
                }
                """.formatted(is264 ? "public Object parseFully(net.minecraft.util.parsing.packrat.commands.CommandParserState state) { return state.reader().text; }"
                : "public Object parseFully(com.mojang.brigadier.StringReader reader) { return null; }"));
        sources.put("net/minecraft/world/level/pathfinder/PathType.java", "package net.minecraft.world.level.pathfinder; public enum PathType { %s }"
                .formatted(is264 ? "BLOCKED, AVOID_IN_AIR, STICKY" : "BLOCKED, COCOA, STICKY_HONEY"));
        sources.put("net/minecraft/core/Holder.java", "package net.minecraft.core; public interface Holder<T> {}");
        sources.put("net/minecraft/core/GlobalPos.java", "package net.minecraft.core; public class GlobalPos {}");
        sources.put("net/minecraft/resources/ResourceKey.java", "package net.minecraft.resources; public class ResourceKey<T> {}");
        sources.put("net/minecraft/world/level/GameType.java", "package net.minecraft.world.level; public enum GameType { SURVIVAL }");
        sources.put("net/minecraft/network/protocol/game/CommonPlayerSpawnInfo.java", """
                package net.minecraft.network.protocol.game;
                import java.util.Optional;
                import net.minecraft.world.level.GameType;
                public record CommonPlayerSpawnInfo(net.minecraft.core.Holder<?> dimensionType, net.minecraft.resources.ResourceKey<?> dimension,
                        %s GameType gameType, Optional<GameType> previous, %s boolean isFlat, Optional<net.minecraft.core.GlobalPos> death,
                        int portalCooldown, int seaLevel) {}
                """.formatted(is264 ? "" : "long seed,", is264 ? "" : "boolean isDebug,"));
        sources.put("net/minecraft/world/item/crafting/SelectableRecipe.java", """
                package net.minecraft.world.item.crafting;
                public interface SelectableRecipe { record SingleInputSet<T>(int size) {} }
                """);
        sources.put("net/minecraft/world/inventory/StonecutterMenu.java", """
                package net.minecraft.world.inventory;
                public class StonecutterMenu {
                    %s
                }
                """.formatted(is264 ? "public net.minecraft.world.item.crafting.SelectableRecipe.SingleInputSet<Object> getVisibleRecipes() { "
                + "return new net.minecraft.world.item.crafting.SelectableRecipe.SingleInputSet<>(3); }" : "public int getNumberOfVisibleRecipes() { return 0; }"));
        for (String type : new String[] {"world/level/block/state/BlockState", "server/level/ServerLevel", "core/BlockPos",
                "world/level/block/entity/BlockEntity", "world/entity/Entity"}) {
            String pkg = type.substring(0, type.lastIndexOf('/')).replace('/', '.');
            sources.put("net/minecraft/" + type + ".java", "package net.minecraft.%s; public class %s {}".formatted(pkg, type.substring(type.lastIndexOf('/') + 1)));
        }
        sources.put("net/minecraft/world/item/ItemInstance.java", "package net.minecraft.world.item; public interface ItemInstance {}");
        sources.put("net/minecraft/world/item/ItemStack.java", """
                package net.minecraft.world.item;
                public class ItemStack implements ItemInstance { public static final ItemStack EMPTY = new ItemStack(); public String toString() { return "empty"; } }
                """);
        sources.put("net/minecraft/world/level/block/Block.java", """
                package net.minecraft.world.level.block;
                import net.minecraft.world.level.block.state.BlockState;
                import net.minecraft.server.level.ServerLevel;
                import net.minecraft.core.BlockPos;
                import net.minecraft.world.level.block.entity.BlockEntity;
                public class Block {
                    %s
                }
                """.formatted(is264 ? "public static java.util.List<String> getDrops(BlockState s, ServerLevel l, BlockPos p, BlockEntity e, "
                + "net.minecraft.world.entity.Entity by, net.minecraft.world.item.ItemInstance tool) { return java.util.List.of(\"drop by \" + by + \" with \" + tool); }"
                : "public static java.util.List<String> getDrops(BlockState s, ServerLevel l, BlockPos p, BlockEntity e) { return null; }"));
        sources.put("net/minecraft/core/HolderGetter.java", "package net.minecraft.core; public interface HolderGetter { interface Provider {} }");
        sources.put("net/minecraft/core/HolderLookup.java",
                "package net.minecraft.core; public interface HolderLookup { interface Provider extends HolderGetter.Provider {} }");
        sources.put("net/minecraft/core/Registry.java", "package net.minecraft.core; public interface Registry<T> {}");
        sources.put("net/minecraft/core/RegistryAccess.java", """
                package net.minecraft.core;
                public interface RegistryAccess extends HolderLookup.Provider {
                    interface Frozen extends RegistryAccess {}
                    static Frozen fromRegistryOfRegistries(Registry<?> registries) { return new Frozen() { public String toString() { return "built-in registries"; } }; }
                }
                """);
        sources.put("net/minecraft/core/registries/BuiltInRegistries.java",
                "package net.minecraft.core.registries; public class BuiltInRegistries { public static final net.minecraft.core.Registry<?> REGISTRY = new net.minecraft.core.Registry<>() {}; }");
        sources.put("com/mojang/serialization/DynamicOps.java", "package com.mojang.serialization; public interface DynamicOps<T> {}");
        sources.put("net/minecraft/resources/RegistryOps.java", is264 ? """
                package net.minecraft.resources;
                public class RegistryOps<T> {
                    private final net.minecraft.core.HolderGetter.Provider getterProvider;
                    private RegistryOps(net.minecraft.core.HolderGetter.Provider provider) { this.getterProvider = provider; }
                    public static <T> RegistryOps<T> create(com.mojang.serialization.DynamicOps<T> ops, net.minecraft.core.HolderGetter.Provider provider) {
                        return new RegistryOps<>(provider);
                    }
                }
                """ : """
                package net.minecraft.resources;
                public class RegistryOps<T> {
                    // Private on the host; a mod's access widener opens it.
                    public final RegistryInfoLookup lookupProvider;
                    private RegistryOps(RegistryInfoLookup lookup) { this.lookupProvider = lookup; }
                    public static <T> RegistryOps<T> create(com.mojang.serialization.DynamicOps<T> ops, RegistryInfoLookup lookup) { return new RegistryOps<>(lookup); }
                    public interface RegistryInfoLookup {}
                    public static final class HolderLookupAdapter implements RegistryInfoLookup {
                        public final net.minecraft.core.HolderLookup.Provider lookupProvider;
                        public HolderLookupAdapter(net.minecraft.core.HolderLookup.Provider provider) { this.lookupProvider = provider; }
                    }
                }
                """);
        for (String type : new String[] {"resources/ResourceKey", "world/level/chunk/ChunkGenerator", "world/level/biome/BiomeSource",
                "world/level/levelgen/RandomState", "world/level/levelgen/structure/templatesystem/StructureTemplateManager", "world/level/ChunkPos",
                "world/level/LevelHeightAccessor"}) {
            String pkg = type.substring(0, type.lastIndexOf('/')).replace('/', '.');
            sources.putIfAbsent("net/minecraft/" + type + ".java", "package net.minecraft.%s; public class %s {}".formatted(pkg, type.substring(type.lastIndexOf('/') + 1)));
        }
        sources.put("net/minecraft/world/level/biome/Climate.java", "package net.minecraft.world.level.biome; public class Climate { public static class Sampler {} }");
        sources.put("net/minecraft/world/level/levelgen/structure/StructureStart.java", """
                package net.minecraft.world.level.levelgen.structure;
                public final class StructureStart { public int references; %s }
                """.formatted(is264 ? "public void setReferences(int references) { this.references = references; }" : ""));
        sources.put("net/minecraft/world/level/levelgen/structure/Structure.java", """
                package net.minecraft.world.level.levelgen.structure;
                import net.minecraft.world.level.*;
                import net.minecraft.world.level.biome.*;
                import net.minecraft.world.level.chunk.ChunkGenerator;
                import net.minecraft.world.level.levelgen.RandomState;
                import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
                public class Structure {
                    public StructureStart generate(net.minecraft.core.Holder<?> structure, net.minecraft.resources.ResourceKey<?> level, %s registries,
                            ChunkGenerator generator, BiomeSource biomes, Climate.Sampler sampler, RandomState random, StructureTemplateManager templates,
                            long seed, ChunkPos chunk, %s LevelHeightAccessor height, java.util.function.Predicate<?> biomeTest) { return new StructureStart(); }
                }
                """.formatted(is264 ? "net.minecraft.core.HolderGetter.Provider" : "net.minecraft.core.RegistryAccess", is264 ? "" : "int references,"));
        sources.put("net/minecraft/world/item/component/Tool.java",
                "package net.minecraft.world.item.component; public record Tool(Object from) { public String toString() { return \"tool from \" + from; } }");
        sources.put("net/minecraft/world/item/ShearsItem.java", """
                package net.minecraft.world.item;
                public class ShearsItem {
                    %s
                }
                """.formatted(is264 ? "public static net.minecraft.world.item.component.Tool createToolProperties(net.minecraft.core.HolderGetter.Provider registries) { "
                + "return new net.minecraft.world.item.component.Tool(registries); }" : "public static net.minecraft.world.item.component.Tool createToolProperties() { return null; }"));
        return sources;
    }
}
