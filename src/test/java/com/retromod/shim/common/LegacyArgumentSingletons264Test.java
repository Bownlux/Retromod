/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.core.VersionShim;
import com.retromod.shim.fabric.Fabric_26_3_to_26_4;
import com.retromod.shim.forge.Forge_26_3_to_26_4;
import com.retromod.shim.neoforge.NeoForge_26_3_to_26_4;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/** An old mod's {@code new DimensionArgument()}, as Moonlight writes it, on 26.4, which made the argument types singletons. */
class LegacyArgumentSingletons264Test {

    private static final String ARGS = "net/minecraft/commands/arguments/";
    private static final String DIMENSION = ARGS + "DimensionArgument";

    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        RetromodTransformer.getInstance().clearRedirectsForTesting();
    }

    @Test
    @DisplayName("the constructor 26.4 made private fails as written; bridged, the call gets the one instance and parses")
    void constructorBecomesTheInstance(@TempDir Path dir) throws Throwable {
        Map<String, byte[]> host = BridgeHarness.compile(dir.resolve("new"), host(true));
        Map<String, byte[]> old = BridgeHarness.only(BridgeHarness.compile(dir.resolve("old"), oldMod()), "mod/");
        assertInstanceOf(IllegalAccessError.class, assertThrows(Throwable.class,
                () -> new BridgeHarness.Run(host, old).call("mod/Commands264", "parse", "minecraft:the_nether")));

        BridgeHarness.Run run = new BridgeHarness.Run(host, BridgeHarness.transform("26.4", every264(), old, host));
        assertEquals("minecraft:the_nether", run.call("mod/Commands264", "parse", "minecraft:the_nether"));
        assertEquals(true, run.call("mod/Commands264", "isTheInstance"), "the argument has no state, so the one instance answers");
    }

    @Test
    @DisplayName("an instance handed to a command node becomes 26.4's brigadier wrapper there, as the factory's result is")
    void handedOnAsTheWrapper(@TempDir Path dir) throws Throwable {
        Map<String, byte[]> host = BridgeHarness.compile(dir.resolve("new"), host(true));
        Map<String, byte[]> old = BridgeHarness.only(BridgeHarness.compile(dir.resolve("old"), oldMod()), "mod/");
        BridgeHarness.Run run = new BridgeHarness.Run(host, BridgeHarness.transform("26.4", every264(), old, host));
        assertEquals("wrapped [overworld]", run.call("mod/Commands264", "node"));
    }

    @Test
    @DisplayName("each loader's 26.3 to 26.4 shim registers the constructors, and only for the types 26.4 made singletons")
    void everyLoaderRegistersThem(@TempDir Path dir) throws Exception {
        Map<String, byte[]> old = BridgeHarness.only(BridgeHarness.compile(dir.resolve("old"), oldMod()), "mod/");
        String factory = LegacyArgumentSingletons264.HELPER + ".dimensionArgument()L" + DIMENSION + ";";
        for (VersionShim shim : List.of(new Fabric_26_3_to_26_4(), new Forge_26_3_to_26_4(), new NeoForge_26_3_to_26_4())) {
            List<String> calls = BridgeHarness.calls(BridgeHarness.transform("26.4.1", shim::registerRedirects, old).get("mod/Commands264"),
                    "parse");
            assertTrue(calls.contains(factory), shim.getShimName() + ": " + calls);
        }
        assertEquals(22, LegacyArgumentSingletons264.SINGLETONS.length);
        assertEquals("rangeArgumentFloats", LegacyArgumentSingletons264.factoryName("RangeArgument$Floats"));
        assertEquals("blockPosArgument", LegacyArgumentSingletons264.factoryName("coordinates/BlockPosArgument"));
    }

    private static Consumer<RetromodTransformer> every264() {
        return t -> {
            LegacyMembers264.register(t);
            LegacyArgumentSingletons264.register(t);
        };
    }

    // Moonlight's shape: the argument built with new, parsed directly and handed to a command node.
    private static Map<String, String> oldMod() {
        Map<String, String> sources = host(false);
        put(sources, "mod/Commands264", """
                import com.mojang.brigadier.StringReader;
                import net.minecraft.commands.Commands;
                import net.minecraft.commands.arguments.DimensionArgument;
                public class Commands264 {
                    public static String parse(String text) throws Exception { return new DimensionArgument().parse(new StringReader(text)); }
                    public static Object node() { return Commands.argument("dimension", new DimensionArgument()); }
                    public static boolean isTheInstance() throws Exception {
                        Object made = new DimensionArgument();
                        return made == DimensionArgument.class.getField("INSTANCE").get(null);
                    }
                }
                """);
        return sources;
    }

    // 26.3, where the argument is its own brigadier type with a public constructor, or 26.4, where it is a singleton.
    private static Map<String, String> host(boolean is264) {
        Map<String, String> sources = new HashMap<>();
        put(sources, "com/mojang/brigadier/StringReader", """
                public class StringReader {
                    private final String string;
                    public StringReader(String string) { this.string = string; }
                    public String getString() { return string; }
                }
                """);
        put(sources, "com/mojang/brigadier/arguments/ArgumentType", """
                public interface ArgumentType<T> {
                    T parse(com.mojang.brigadier.StringReader reader) throws Exception;
                    default java.util.Collection<String> getExamples() { return java.util.List.of(); }
                }
                """);
        put(sources, "net/minecraft/commands/Commands", """
                public class Commands {
                    public static String argument(String name, com.mojang.brigadier.arguments.ArgumentType<?> type) {
                        boolean wrapped = type.getClass().getSimpleName().equals("Wrapper");
                        return (wrapped ? "wrapped " : "plain ") + type.getExamples();
                    }
                }
                """);
        if (is264) {
            put(sources, "net/minecraft/commands/arguments/SerializableArgument", """
                    public interface SerializableArgument<T> {
                        default java.util.Collection<String> getExamples() { return java.util.List.of(); }
                        default com.mojang.brigadier.arguments.ArgumentType<T> toBrigadier() { return new Wrapper<>(this); }
                        interface ContextFree<T> extends SerializableArgument<T> { T parse(com.mojang.brigadier.StringReader reader) throws Exception; }
                        record Wrapper<T>(SerializableArgument<T> argument) implements com.mojang.brigadier.arguments.ArgumentType<T> {
                            public T parse(com.mojang.brigadier.StringReader reader) { throw new UnsupportedOperationException(); }
                            public java.util.Collection<String> getExamples() { return argument.getExamples(); }
                        }
                    }
                    """);
            put(sources, "net/minecraft/commands/arguments/DimensionArgument", """
                    public class DimensionArgument implements SerializableArgument.ContextFree<String> {
                        public static final DimensionArgument INSTANCE = new DimensionArgument();
                        private DimensionArgument() {}
                        public String parse(com.mojang.brigadier.StringReader reader) { return reader.getString(); }
                        public java.util.Collection<String> getExamples() { return java.util.List.of("overworld"); }
                    }
                    """);
        } else {
            put(sources, "net/minecraft/commands/arguments/DimensionArgument", """
                    public class DimensionArgument implements com.mojang.brigadier.arguments.ArgumentType<String> {
                        public static final DimensionArgument INSTANCE = null;
                        public String parse(com.mojang.brigadier.StringReader reader) { return reader.getString(); }
                        public java.util.Collection<String> getExamples() { return java.util.List.of("overworld"); }
                    }
                    """);
        }
        return sources;
    }

    private static void put(Map<String, String> sources, String name, String body) {
        String pkg = name.substring(0, name.lastIndexOf('/')).replace('/', '.');
        sources.put(name + ".java", "package " + pkg + ";\n" + body);
    }
}
