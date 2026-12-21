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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A 26.3 mod that uses a value 26.4 retyped, such as an argument factory's result, as its old type still verifies and runs on 26.4. */
class LegacyRetypedValues264Test {

    private static final String ARGS = "net/minecraft/commands/arguments/";
    private static final String NBT_PATH = ARGS + "NbtPathArgument";
    private static final String WRAPPER = "Lcom/mojang/brigadier/arguments/ArgumentType;";

    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        RetromodTransformer.getInstance().clearRedirectsForTesting();
    }

    @Test
    @DisplayName("Carpet's nbtPath().parse(reader) gets the argument back from 26.4's wrapper and parses")
    void parseOnTheFactoryResult(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir, LegacyMembers264::register);
        assertEquals("a.b", run.call("mod/Paths", "parsePath", "a.b"));
        List<String> calls = BridgeHarness.calls(transformed(dir, LegacyMembers264::register).get("mod/Paths"), "parsePath");
        assertTrue(calls.contains(ARGS + "SerializableArgument.unwrapOrThrow(" + WRAPPER + ")L" + ARGS + "SerializableArgument;"), calls.toString());
    }

    @Test
    @DisplayName("Without the keeper the uncast factory leaves a method the JVM rejects, which is what stopped Carpet's world load")
    void uncastAloneFailsVerification(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir, t -> t.registerUncastReturnRedirect(NBT_PATH, "nbtPath", "()L" + NBT_PATH + ";", "()" + WRAPPER));
        assertThrows(VerifyError.class, () -> run.call("mod/Paths", "parsePath", "a.b"));
    }

    @Test
    @DisplayName("Carpet's argument constructors read the examples off the factory's result")
    void examplesOnTheFactoryResult(@TempDir Path dir) throws Throwable {
        assertEquals(List.of("a.b", "x[0]"), run(dir, LegacyMembers264::register).call("mod/Paths", "examples"));
    }

    @Test
    @DisplayName("A result handed straight to a command node stays 26.4's wrapper and is never unwrapped")
    void commandNodeKeepsTheWrapper(@TempDir Path dir) throws Throwable {
        assertEquals("wrapped [a.b, x[0]]", run(dir, LegacyMembers264::register).call("mod/Paths", "node"));
        List<String> calls = BridgeHarness.calls(transformed(dir, LegacyMembers264::register).get("mod/Paths"), "node");
        assertTrue(calls.stream().noneMatch(call -> call.contains("unwrapOrThrow")), calls.toString());
    }

    @Test
    @DisplayName("A local used as the argument and then handed to a command node is wrapped again where it is handed on")
    void bothUsesInOneLocal(@TempDir Path dir) throws Throwable {
        assertEquals("wrapped [a.b, x[0]] after 2 examples", run(dir, LegacyMembers264::register).call("mod/Paths", "both"));
    }

    @Test
    @DisplayName("An argument the mod keeps in a field of the argument class is wrapped where it reaches a command node")
    void fieldIsWrappedWhereHandedOn(@TempDir Path dir) throws Throwable {
        assertEquals("wrapped [a.b, x[0]]", run(dir, LegacyMembers264::register).call("mod/Paths", "fieldNode"));
    }

    @Test
    @DisplayName("An argument returned by the mod's own helper as the argument class is wrapped where it reaches a command node")
    void helperResultIsWrappedWhereHandedOn(@TempDir Path dir) throws Throwable {
        assertEquals("wrapped [a.b, x[0]]", run(dir, LegacyMembers264::register).call("mod/Paths", "helperNode"));
    }

    @Test
    @DisplayName("An argument handed on below another argument waits for it in a local while it is wrapped")
    void wrappedBelowTheTop(@TempDir Path dir) throws Throwable {
        assertEquals("wrapped [a.b, x[0]]", run(dir, LegacyMembers264::register).call("mod/Paths", "belowTop"));
    }

    @Test
    @DisplayName("Tectonic's anchor.resolveY(placementContext) hands 26.4's anchor the placement's anchor context")
    void placementContextResolvesAnchors(@TempDir Path dir) throws Throwable {
        Map<String, byte[]> host = BridgeHarness.compile(dir.resolve("new"), anchors(true));
        Map<String, byte[]> old = BridgeHarness.compile(dir.resolve("old"), anchors(false));
        Map<String, byte[]> mod = BridgeHarness.transform("26.4", LegacyWorldContent264::register, BridgeHarness.only(old, "mod/"), host);
        BridgeHarness.Run run = new BridgeHarness.Run(host, mod);
        Object context = run.call("fixture/Make", "placement", -64, 384);
        Object anchor = run.call("net/minecraft/world/level/levelgen/VerticalAnchor", "aboveBottom", 5);
        assertEquals(-59, run.call("mod/Heights", "resolve", anchor, context));
    }

    @Test
    @DisplayName("A factory that lost its build context goes through Retromod's helper, whose result is unwrapped the same way")
    void contextFactoryResultIsUnwrapped(@TempDir Path dir) throws Exception {
        Map<String, byte[]> mod = transformed(dir, LegacyCommandCalls264::register);
        List<String> calls = BridgeHarness.calls(mod.get("mod/Items"), "examples");
        String helper = LegacyCommandCalls264.HELPER + ".item(Lnet/minecraft/commands/CommandBuildContext;)" + WRAPPER;
        assertEquals(List.of(helper, ARGS + "SerializableArgument.unwrapOrThrow(" + WRAPPER + ")L" + ARGS + "SerializableArgument;",
                ARGS + "item/ItemArgument.getExamples()Ljava/util/Collection;"), calls);
    }

    @Test
    @DisplayName("Every 26.4 factory with a class to hand back is known, and the removed key arguments are not")
    void tableCoversTheFactories() {
        assertEquals(NBT_PATH, LegacyRetypedValues264.OLD_CLASSES.get(NBT_PATH + " nbtPath ()" + WRAPPER));
        assertEquals(ARGS + "item/ItemArgument", LegacyRetypedValues264.OLD_CLASSES.get(
                LegacyCommandCalls264.HELPER + " item (Lnet/minecraft/commands/CommandBuildContext;)" + WRAPPER));
        assertTrue(LegacyRetypedValues264.OLD_CLASSES.values().stream().noneMatch(name -> name.contains("KeyArgument")));
        assertEquals(LegacyMembers264.ARGUMENT_FACTORIES.length + LegacyCommandCalls264.CONTEXT_FACTORIES.length + 1,
                LegacyRetypedValues264.OLD_CLASSES.size());
        assertEquals("net/minecraft/world/level/levelgen/VerticalAnchor$Context",
                LegacyRetypedValues264.HAND_ONS.get("net/minecraft/world/level/levelgen/placement/PlacementContext").to());
    }

    private static Map<String, byte[]> transformed(Path dir, java.util.function.Consumer<RetromodTransformer> register) throws Exception {
        Map<String, byte[]> old = BridgeHarness.compile(dir.resolve("old"), oldMod());
        return BridgeHarness.transform("26.4", register, BridgeHarness.only(old, "mod/"), old);
    }

    private static BridgeHarness.Run run(Path dir, java.util.function.Consumer<RetromodTransformer> register) throws Exception {
        Map<String, byte[]> host = BridgeHarness.compile(dir.resolve("new"), host(true));
        Map<String, byte[]> old = BridgeHarness.compile(dir.resolve("old"), oldMod());
        Map<String, byte[]> mod = BridgeHarness.transform("26.4", register, BridgeHarness.only(old, "mod/"), host);
        return new BridgeHarness.Run(host, mod);
    }

    // The shapes Carpet has: a parse and an examples read on the factory's result, and the usual command node.
    private static Map<String, String> oldMod() {
        Map<String, String> sources = host(false);
        put(sources, "mod/Paths", """
                import com.mojang.brigadier.StringReader;
                import net.minecraft.commands.Commands;
                import net.minecraft.commands.arguments.NbtPathArgument;
                public class Paths {
                    public static String parsePath(String text) throws Exception {
                        return NbtPathArgument.nbtPath().parse(new StringReader(text)).path();
                    }
                    public static Object examples() { return NbtPathArgument.nbtPath().getExamples(); }
                    public static Object node() { return Commands.argument("path", NbtPathArgument.nbtPath()); }
                    // Kept as the argument class in a field and returned by the mod's own helper, as some mods keep theirs.
                    static final NbtPathArgument PATH = NbtPathArgument.nbtPath();
                    static NbtPathArgument helper() { return NbtPathArgument.nbtPath(); }
                    public static Object fieldNode() { return Commands.argument("path", PATH); }
                    // Handed on below another argument, as a mod's own node helper takes it.
                    static Object named(com.mojang.brigadier.arguments.ArgumentType<?> type, String name) { return Commands.argument(name, type); }
                    public static Object belowTop() { return named(PATH, "path"); }
                    public static Object helperNode() { return Commands.argument("path", helper()); }
                    public static Object both() {
                        NbtPathArgument argument = NbtPathArgument.nbtPath();
                        int count = argument.getExamples().size();
                        return Commands.argument("path", argument) + " after " + count + " examples";
                    }
                }
                """);
        put(sources, "mod/Items", """
                public class Items {
                    public static Object examples(net.minecraft.commands.CommandBuildContext context) {
                        return net.minecraft.commands.arguments.item.ItemArgument.item(context).getExamples();
                    }
                }
                """);
        return sources;
    }

    // 26.3, where each argument is its own brigadier type, or 26.4, where a factory wraps a serializable argument.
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
        put(sources, "net/minecraft/commands/CommandBuildContext", "public interface CommandBuildContext {}");
        put(sources, "net/minecraft/commands/arguments/item/ItemArgument", is264 ? """
                public class ItemArgument implements net.minecraft.commands.arguments.SerializableArgument<String> {
                    public static com.mojang.brigadier.arguments.ArgumentType<String> item() { return new ItemArgument().toBrigadier(); }
                }
                """ : """
                public class ItemArgument implements com.mojang.brigadier.arguments.ArgumentType<String> {
                    public static ItemArgument item(net.minecraft.commands.CommandBuildContext context) { return new ItemArgument(); }
                    public String parse(com.mojang.brigadier.StringReader reader) { return reader.getString(); }
                }
                """);
        if (is264) {
            put(sources, "net/minecraft/commands/arguments/SerializableArgument", """
                    public interface SerializableArgument<T> {
                        default java.util.Collection<String> getExamples() { return java.util.List.of(); }
                        default com.mojang.brigadier.arguments.ArgumentType<T> toBrigadier() { return new Wrapper<>(this); }
                        static <T> SerializableArgument<T> unwrapOrThrow(com.mojang.brigadier.arguments.ArgumentType<T> type) {
                            return ((BrigadierWrapper<T>) type).argument();
                        }
                        interface BrigadierWrapper<T> extends com.mojang.brigadier.arguments.ArgumentType<T> { SerializableArgument<T> argument(); }
                        interface ContextFree<T> extends SerializableArgument<T> { T parse(com.mojang.brigadier.StringReader reader) throws Exception; }
                        record Wrapper<T>(SerializableArgument<T> argument) implements BrigadierWrapper<T> {
                            public T parse(com.mojang.brigadier.StringReader reader) { throw new UnsupportedOperationException(); }
                            public java.util.Collection<String> getExamples() { return argument.getExamples(); }
                        }
                    }
                    """);
            put(sources, "net/minecraft/commands/arguments/NbtPathArgument", """
                    public class NbtPathArgument implements SerializableArgument.ContextFree<NbtPathArgument.NbtPath> {
                        public static final NbtPathArgument INSTANCE = new NbtPathArgument();
                        private NbtPathArgument() {}
                        public static com.mojang.brigadier.arguments.ArgumentType<NbtPath> nbtPath() { return INSTANCE.toBrigadier(); }
                        public NbtPath parse(com.mojang.brigadier.StringReader reader) { return new NbtPath(reader.getString()); }
                        public java.util.Collection<String> getExamples() { return java.util.List.of("a.b", "x[0]"); }
                        public record NbtPath(String path) {}
                    }
                    """);
        } else {
            put(sources, "net/minecraft/commands/arguments/NbtPathArgument", """
                    public class NbtPathArgument implements com.mojang.brigadier.arguments.ArgumentType<NbtPathArgument.NbtPath> {
                        public static NbtPathArgument nbtPath() { return new NbtPathArgument(); }
                        public NbtPath parse(com.mojang.brigadier.StringReader reader) { return new NbtPath(reader.getString()); }
                        public java.util.Collection<String> getExamples() { return java.util.List.of("a.b", "x[0]"); }
                        public record NbtPath(String path) {}
                    }
                    """);
        }
        return sources;
    }

    // 26.3, where a placement context is a generation context, or 26.4, where it holds the anchors' context.
    private static Map<String, String> anchors(boolean is264) {
        Map<String, String> sources = new HashMap<>();
        String levelgen = "net/minecraft/world/level/levelgen/";
        if (is264) {
            put(sources, levelgen + "VerticalAnchor", """
                    public record VerticalAnchor(int offset) {
                        public static VerticalAnchor aboveBottom(int offset) { return new VerticalAnchor(offset); }
                        public int resolveY(Context context) { return context.minY() + offset; }
                        public record Context(int minY, int height) {}
                    }
                    """);
            put(sources, levelgen + "placement/PlacementContext", """
                    public record PlacementContext(net.minecraft.world.level.levelgen.VerticalAnchor.Context verticalAnchorContext) {}
                    """);
            put(sources, "fixture/Make", """
                    public class Make {
                        public static Object placement(int minY, int height) {
                            return new net.minecraft.world.level.levelgen.placement.PlacementContext(
                                    new net.minecraft.world.level.levelgen.VerticalAnchor.Context(minY, height));
                        }
                    }
                    """);
        } else {
            put(sources, levelgen + "WorldGenerationContext", """
                    public class WorldGenerationContext {
                        public int getMinGenY() { return 0; }
                    }
                    """);
            put(sources, levelgen + "VerticalAnchor", "public interface VerticalAnchor { int resolveY(WorldGenerationContext context); }");
            put(sources, levelgen + "placement/PlacementContext",
                    "public class PlacementContext extends net.minecraft.world.level.levelgen.WorldGenerationContext {}");
            put(sources, "mod/Heights", """
                    public class Heights {
                        public static int resolve(net.minecraft.world.level.levelgen.VerticalAnchor anchor,
                                net.minecraft.world.level.levelgen.placement.PlacementContext context) {
                            return anchor.resolveY(context);
                        }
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
