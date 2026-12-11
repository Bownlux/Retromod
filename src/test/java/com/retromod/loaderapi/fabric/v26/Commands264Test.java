/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26;

import com.retromod.core.ModVersionDetector;
import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.loaderapi.CliHarness;
import com.retromod.loaderapi.LoaderApiFixtures;
import com.retromod.loaderapi.LoaderApiTestSupport;
import com.retromod.util.McReflect;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import javax.tools.ToolProvider;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.jar.JarFile;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A mod built for 26.3 builds commands that 26.4 accepts: wrapped arguments, custom suggestions and permission checks. */
class Commands264Test {

    private static final String MOD = "fixture/cmd264/OldCommands";
    private static final String NODES = "com/retromod/legacyapi/minecraft/commands/LegacyCommandNodes";
    private static final Path API_263 = Path.of("src/test/resources/loaderapi/fakeapi263cmd");

    // A mod written against 26.3 and Fabric API 0.164: brigadier arguments, a plain suggestion provider, requirement
    // lambdas, and two custom argument types registered through the old Fabric API.
    private static final String SOURCE = """
            package fixture.cmd264;

            import com.mojang.brigadier.StringReader;
            import com.mojang.brigadier.arguments.*;
            import com.mojang.brigadier.builder.RequiredArgumentBuilder;
            import com.mojang.brigadier.suggestion.Suggestions;
            import com.google.gson.JsonObject;
            import java.util.ArrayList;
            import java.util.List;
            import java.util.function.Predicate;
            import net.fabricmc.fabric.api.command.v2.ArgumentTypeRegistry;
            import net.minecraft.commands.CommandBuildContext;
            import net.minecraft.commands.CommandSourceStack;
            import net.minecraft.commands.Commands;
            import net.minecraft.commands.synchronization.ArgumentTypeInfo;
            import net.minecraft.commands.synchronization.ArgumentTypeInfos;
            import net.minecraft.commands.suggestions.SuggestionContext;
            import net.minecraft.commands.synchronization.SingletonArgumentInfo;
            import net.minecraft.network.FriendlyByteBuf;
            import net.minecraft.resources.Identifier;
            import net.minecraft.server.permissions.Permission;
            import net.minecraft.server.permissions.PermissionLevel;

            public final class OldCommands {
                public static final List<Object> SEEN = new ArrayList<>();

                public static Object boundedInt() { return Commands.argument("count", IntegerArgumentType.integer(1, 64)); }
                public static Object openInt() { return Commands.argument("count", IntegerArgumentType.integer()); }
                public static Object word() { return RequiredArgumentBuilder.argument("name", StringArgumentType.word()); }
                public static Object greedy() { return Commands.argument("text", StringArgumentType.greedyString()); }
                public static Object bool() { return Commands.argument("flag", BoolArgumentType.bool()); }
                public static Object scale() { return Commands.argument("scale", DoubleArgumentType.doubleArg(0.5, 2.0)); }

                public static Object suggested() {
                    return Commands.argument("player", StringArgumentType.word()).suggests((context, builder) -> {
                        CommandSourceStack source = context.getSource();
                        SEEN.add(source.isPlayer());
                        return Suggestions.empty();
                    });
                }

                public static Object gamemasters() {
                    return Commands.argument("x", StringArgumentType.word()).requires(source -> source.permissions()
                            .hasPermission(new Permission.HasCommandLevel(PermissionLevel.GAMEMASTERS)));
                }

                public static Object playersOnly() {
                    return Commands.argument("x", StringArgumentType.word()).requires(source -> source.isPlayer());
                }

                // Requirements made away from requires: a field, an enum and a helper, as Bookshelf and Balm keep them.
                public static final Predicate<CommandSourceStack> PLAYERS = source -> source.isPlayer();

                public static Predicate<CommandSourceStack> atLeast(PermissionLevel level) {
                    return source -> source.permissions().hasPermission(new Permission.HasCommandLevel(level));
                }

                public static Object fieldLambda() { return Commands.literal("players").requires(PLAYERS); }
                public static Object fieldEnum() { return Commands.literal("gm").requires(Level.GAMEMASTER); }
                public static Object helperLambda() {
                    return Commands.argument("x", StringArgumentType.word()).requires(atLeast(PermissionLevel.ADMINS));
                }

                // A client command's requirement, on a source a server command source is not.
                public static Object clientRequirement() {
                    return RequiredArgumentBuilder.<SuggestionContext, String>argument("x", StringArgumentType.word())
                            .requires(context -> context.entity() != null);
                }

                public enum Level implements Predicate<CommandSourceStack> {
                    GAMEMASTER(PermissionLevel.GAMEMASTERS);
                    private final PermissionLevel level;
                    Level(PermissionLevel level) { this.level = level; }
                    @Override public boolean test(CommandSourceStack source) {
                        return source.permissions().hasPermission(new Permission.HasCommandLevel(level));
                    }
                }

                public static void registerCustom() {
                    ArgumentTypeRegistry.registerArgumentType(Identifier.fromNamespaceAndPath("fixture", "color"),
                            ColorArgument.class, SingletonArgumentInfo.contextFree(ColorArgument::new));
                    ArgumentTypeRegistry.registerArgumentType(Identifier.fromNamespaceAndPath("fixture", "range"),
                            RangeArgument.class, new RangeArgument.Info());
                }

                public static Object registerByClass() {
                    return ArgumentTypeInfos.registerByClass(ColorArgument.class,
                            SingletonArgumentInfo.contextFree(ColorArgument::new));
                }

                public static Object color() { return Commands.argument("color", new ColorArgument()); }
                public static Object range() { return Commands.argument("range", new RangeArgument(3, 9)); }

                public static final class ColorArgument implements ArgumentType<String> {
                    @Override public String parse(StringReader reader) { return "color:" + reader.readRemaining(); }
                }

                public static final class RangeArgument implements ArgumentType<Integer> {
                    final int min;
                    final int max;
                    RangeArgument(int min, int max) { this.min = min; this.max = max; }
                    @Override public Integer parse(StringReader reader) {
                        return Math.max(min, Math.min(max, Integer.parseInt(reader.readRemaining())));
                    }
                    @Override public String toString() { return "range(" + min + ".." + max + ")"; }

                    public static final class Info implements ArgumentTypeInfo<RangeArgument, Info.Template> {
                        @Override public void serializeToNetwork(Template template, FriendlyByteBuf buffer) {
                            buffer.writeVarInt(template.min);
                            buffer.writeVarInt(template.max);
                        }
                        @Override public Template deserializeFromNetwork(FriendlyByteBuf buffer) {
                            return new Template(buffer.readVarInt(), buffer.readVarInt());
                        }
                        @Override public void serializeToJson(Template template, JsonObject json) {}
                        @Override public Template unpack(RangeArgument argument) {
                            return new Template(argument.min, argument.max);
                        }

                        public final class Template implements ArgumentTypeInfo.Template<RangeArgument> {
                            final int min;
                            final int max;
                            Template(int min, int max) { this.min = min; this.max = max; }
                            @Override public RangeArgument instantiate(CommandBuildContext context) {
                                return new RangeArgument(min, max);
                            }
                            @Override public ArgumentTypeInfo<RangeArgument, ?> type() { return Info.this; }
                        }
                    }
                }
            }
            """;

    private AutoCloseable runtime;
    private String savedHost;

    @TempDir
    Path dir;

    @AfterEach
    void tearDown() throws Exception {
        if (runtime != null) runtime.close();
        RetromodTransformer.getInstance().clearRedirectsForTesting();
        if (savedHost != null) RetromodVersion.TARGET_MC_VERSION = savedHost;
        McReflect.setForceNeoForge(false);
        ModVersionDetector.setDefaultPreferredLoader(null);
    }

    @Test
    @DisplayName("On 26.4 brigadier's own argument types become 26.4's argument wrappers with the same bounds")
    void brigadierArgumentsAreWrapped() throws Throwable {
        Map<String, byte[]> classes = translate("26.4");
        try (Host264RowsTest.Host264 host = Host264RowsTest.Host264.start()) {
            Class<?> mod = Class.forName(MOD.replace('/', '.'), true, host.defineMod(classes));
            assertEquals("integer(1..64)", typeOf(call(mod, "boundedInt")));
            assertEquals("integer(any)", typeOf(call(mod, "openInt")));
            assertEquals("word", typeOf(call(mod, "word")), "brigadier's own builder is wrapped too");
            assertEquals("greedyString", typeOf(call(mod, "greedy")));
            assertEquals("bool", typeOf(call(mod, "bool")));
            assertEquals("doubleArg(0.5..2.0)", typeOf(call(mod, "scale")));
        }
    }

    @Test
    @DisplayName("A plain suggestion provider becomes a custom suggestion that still sees the player's command source")
    void suggestionsAreCustomSuggestions() throws Throwable {
        Map<String, byte[]> classes = translate("26.4");
        try (Host264RowsTest.Host264 host = Host264RowsTest.Host264.start()) {
            Class<?> mod = Class.forName(MOD.replace('/', '.'), true, host.defineMod(classes));
            Object builder = call(mod, "suggested");
            Object provider = builder.getClass().getMethod("getSuggestionsProvider").invoke(builder);
            Class<?> wrapper = host.type("net.minecraft.commands.suggestions.CustomSuggestion$BrigadierWrapper");
            assertTrue(wrapper.isInstance(provider), "26.4 refuses any other provider in its command tree");
            Object suggestion = wrapper.getMethod("suggestion").invoke(provider);
            Object askServer = host.type("net.minecraft.commands.suggestions.AskServer").getField("INSTANCE").get(null);
            assertSame(askServer, host.type("net.minecraft.commands.suggestions.CustomSuggestion").getMethod("serializable")
                    .invoke(suggestion), "the client asks the server, which runs the old provider");

            // The server suggests on the player's suggestion context; the old provider gets the player's source.
            Object context = suggestionContextFor(host, level(host, "ALL"));
            Object commandContext = host.type("com.mojang.brigadier.context.CommandContext")
                    .getConstructor(Object.class).newInstance(context);
            Object suggestionsBuilder = host.type("com.mojang.brigadier.suggestion.SuggestionsBuilder")
                    .getConstructor().newInstance();
            provider.getClass().getMethod("getSuggestions", commandContext.getClass(), suggestionsBuilder.getClass())
                    .invoke(provider, commandContext, suggestionsBuilder);
            assertEquals(List.of(true), mod.getField("SEEN").get(null));
        }
    }

    @Test
    @DisplayName("A requirement on the source's permissions becomes the same permission check; any other fails closed")
    @SuppressWarnings("unchecked")
    void requirementsArePermissionChecks() throws Throwable {
        Map<String, byte[]> classes = translate("26.4");
        try (Host264RowsTest.Host264 host = Host264RowsTest.Host264.start()) {
            Class<?> mod = Class.forName(MOD.replace('/', '.'), true, host.defineMod(classes));
            Class<?> check = host.type("net.minecraft.server.permissions.PermissionProviderCheck");

            Predicate<Object> gamemasters = (Predicate<Object>) requirementOf(call(mod, "gamemasters"));
            assertTrue(check.isInstance(gamemasters), "26.4 keeps only permission checks in its command tree");
            assertTrue(gamemasters.test(stack(host, level(host, "GAMEMASTERS"), false)));
            assertFalse(gamemasters.test(stack(host, level(host, "ALL"), true)));

            // isPlayer() is more than a permission and names no level: the command now needs the owners' level.
            Predicate<Object> players = (Predicate<Object>) requirementOf(call(mod, "playersOnly"));
            assertTrue(check.isInstance(players));
            assertFalse(players.test(stack(host, level(host, "GAMEMASTERS"), true)));
            assertTrue(players.test(stack(host, level(host, "OWNERS"), true)));
        }
    }

    @Test
    @DisplayName("Requirements kept in a field, an enum or a helper become permission checks where they are passed")
    @SuppressWarnings("unchecked")
    void requirementsMadeElsewhereArePermissionChecks() throws Throwable {
        Map<String, byte[]> classes = translate("26.4");
        try (Host264RowsTest.Host264 host = Host264RowsTest.Host264.start()) {
            Class<?> mod = Class.forName(MOD.replace('/', '.'), true, host.defineMod(classes));
            Class<?> check = host.type("net.minecraft.server.permissions.PermissionProviderCheck");

            // The enum reads only permissions, so it keeps its exact level.
            Predicate<Object> gamemaster = (Predicate<Object>) requirementOf(call(mod, "fieldEnum"));
            assertTrue(check.isInstance(gamemaster), "a builder from Commands refuses anything else");
            assertTrue(gamemaster.test(stack(host, level(host, "GAMEMASTERS"), false)));
            assertFalse(gamemaster.test(stack(host, level(host, "MODERATORS"), true)));

            // The helper's lambda was made a permission check where the helper made it, captured level included.
            Predicate<Object> admins = (Predicate<Object>) requirementOf(call(mod, "helperLambda"));
            assertTrue(check.isInstance(admins));
            assertTrue(admins.test(stack(host, level(host, "ADMINS"), false)));
            assertFalse(admins.test(stack(host, level(host, "GAMEMASTERS"), true)));

            // isPlayer() in a field cannot be read where it is passed: the command needs the owners' level.
            Predicate<Object> players = (Predicate<Object>) requirementOf(call(mod, "fieldLambda"));
            assertTrue(check.isInstance(players));
            assertFalse(players.test(stack(host, level(host, "ADMINS"), true)));
            assertTrue(players.test(stack(host, level(host, "OWNERS"), false)));
        }
    }

    @Test
    @DisplayName("A client command's requirement keeps its exact check")
    @SuppressWarnings("unchecked")
    void clientRequirementsKeepTheirCheck() throws Throwable {
        Map<String, byte[]> classes = translate("26.4");
        try (Host264RowsTest.Host264 host = Host264RowsTest.Host264.start()) {
            Class<?> mod = Class.forName(MOD.replace('/', '.'), true, host.defineMod(classes));
            Predicate<Object> requirement = (Predicate<Object>) requirementOf(call(mod, "clientRequirement"));
            assertFalse(host.type("net.minecraft.server.permissions.PermissionProviderCheck").isInstance(requirement));
            assertTrue(requirement.test(suggestionContextFor(host, level(host, "ALL"))),
                    "the client source passes its own check, which a permission level would refuse");
        }
    }

    @Test
    @DisplayName("Old Fabric API custom argument types register on 26.4, wrap in commands and survive a network round trip")
    void customArgumentTypesRoundTrip() throws Throwable {
        Map<String, byte[]> classes = translate("26.4");
        try (Host264RowsTest.Host264 host = Host264RowsTest.Host264.start()) {
            Class<?> mod = Class.forName(MOD.replace('/', '.'), true, host.defineMod(classes));
            call(mod, "registerCustom");
            Object registry = host.type("net.minecraft.core.registries.BuiltInRegistries")
                    .getField("COMMAND_ARGUMENT_TYPE").get(null);
            Object colorType = registered(host, registry, "fixture:color");
            Object rangeType = registered(host, registry, "fixture:range");
            assertNotNull(colorType, "the old registration reaches 26.4's argument registry");
            assertNotNull(rangeType);

            Object color = typeObjectOf(call(mod, "color"));
            Class<?> wrapper = host.type("net.minecraft.commands.arguments.SerializableArgument$BrigadierWrapper");
            assertTrue(wrapper.isInstance(color), "Commands.argument on 26.4 refuses anything else");
            Object colorArgument = wrapper.getMethod("argument").invoke(color);
            assertSame(colorType, colorArgument.getClass().getMethod("type").invoke(colorArgument));
            assertEquals("color:red", parse(host, color, "red"), "the old argument still parses");

            // The server writes the range's settings with the old info; the client reads them back into the old argument.
            Object range = typeObjectOf(call(mod, "range"));
            Object rangeArgument = wrapper.getMethod("argument").invoke(range);
            Object codec = rangeType.getClass().getMethod("streamCodec").invoke(rangeType);
            Object buffer = host.type("net.minecraft.network.RegistryFriendlyByteBuf").getConstructor().newInstance();
            Method encode = codec.getClass().getMethod("encode", Object.class, Object.class);
            encode.invoke(codec, buffer, rangeArgument);
            Object decoded = codec.getClass().getMethod("decode", Object.class).invoke(codec, buffer);
            Object clientSide = decoded.getClass().getMethod("toBrigadier").invoke(decoded);
            assertEquals("LegacyArgument[range(3..9)]", clientSide.toString());
            assertEquals(9, parse(host, clientSide, "12"), "the rebuilt argument keeps its bounds");
        }
    }

    @Test
    @DisplayName("NeoForge's registerByClass returns the info and gives the argument a 26.4 type of its own")
    void registerByClassGivesAType() throws Throwable {
        Map<String, byte[]> classes = translate("26.4");
        try (Host264RowsTest.Host264 host = Host264RowsTest.Host264.start()) {
            Class<?> mod = Class.forName(MOD.replace('/', '.'), true, host.defineMod(classes));
            assertNotNull(call(mod, "registerByClass"), "the mod registers the returned info itself");
            Object registry = host.type("net.minecraft.core.registries.BuiltInRegistries")
                    .getField("COMMAND_ARGUMENT_TYPE").get(null);
            assertNotNull(registered(host, registry, "retromod:legacy_argument/fixture.cmd264.oldcommands/colorargument"));
            Object color = typeObjectOf(call(mod, "color"));
            Class<?> wrapper = host.type("net.minecraft.commands.arguments.SerializableArgument$BrigadierWrapper");
            assertTrue(wrapper.isInstance(color), "the class lookup finds the type");
        }
    }

    @Test
    @DisplayName("On 26.3 the mod keeps its own command calls and the Fabric API registry")
    void olderHostsKeepTheCalls() throws Exception {
        Map<String, byte[]> classes = translate("26.3");
        List<String> calls = staticCalls(classes.get(MOD));
        assertTrue(calls.stream().noneMatch(call -> call.startsWith(NODES)), calls.toString());
        assertTrue(calls.contains("net/minecraft/commands/Commands.argument"), calls.toString());
        assertTrue(calls.contains("net/fabricmc/fabric/api/command/v2/ArgumentTypeRegistry.registerArgumentType"),
                calls.toString());
    }

    @Test
    @DisplayName("A NeoForge mod built for 26.3 gets the same argument, suggestion and requirement forms on 26.4")
    void neoForgeModsGetTheSameForms() throws Exception {
        savedHost = RetromodVersion.TARGET_MC_VERSION;
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("META-INF/neoforge.mods.toml", ("modLoader=\"javafml\"\nloaderVersion=\"[1,)\"\nlicense=\"MIT\"\n"
                + "[[mods]]\nmodId=\"cmd264neo\"\nversion=\"1.0\"\n[[dependencies.cmd264neo]]\nmodId=\"minecraft\"\n"
                + "type=\"required\"\nversionRange=\"[26.3,26.4)\"\n").getBytes(StandardCharsets.UTF_8));
        entries.putAll(compileFixture());
        Path input = dir.resolve("cmd264neo.jar");
        Files.write(input, LoaderApiFixtures.jar(entries));
        Path output = dir.resolve("cmd264neo-26.4.jar");
        // What --target-loader sets before the command runs.
        ModVersionDetector.setDefaultPreferredLoader("neoforge");
        McReflect.setForceNeoForge(true);
        CliHarness.transform(input, output, "26.4");

        byte[] mod;
        try (JarFile file = new JarFile(output.toFile())) {
            mod = file.getInputStream(file.getEntry(MOD + ".class")).readAllBytes();
        }
        List<String> calls = staticCalls(mod);
        for (String helper : List.of("argument", "brigadierArgument", "suggests", "requires", "permissionRequirement",
                "serverRequirement")) {
            assertTrue(calls.stream().anyMatch(call -> call.endsWith(NODES + "." + helper)), helper + " in " + calls);
        }
        assertFalse(calls.contains("net/minecraft/commands/Commands.argument"), calls.toString());
    }

    // ---- fixtures ----

    /** The fixture mod, built for 26.3 and translated through the CLI path for {@code host}. */
    private Map<String, byte[]> translate(String host) throws Exception {
        savedHost = RetromodVersion.TARGET_MC_VERSION;
        if (runtime == null) runtime = LoaderApiTestSupport.runtimeOn(LoaderApiTestSupport.fabricProvider());
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\r\n\r\n".getBytes(StandardCharsets.UTF_8));
        entries.put("fabric.mod.json", ("{\"schemaVersion\":1,\"id\":\"cmd264\",\"version\":\"1.0\","
                + "\"depends\":{\"minecraft\":\"26.3\",\"fabric-api\":\"*\"}}").getBytes(StandardCharsets.UTF_8));
        entries.putAll(compileFixture());
        Path input = dir.resolve("cmd264-" + host + "-in.jar");
        Files.write(input, LoaderApiFixtures.jar(entries));
        Path output = dir.resolve("cmd264-" + host + ".jar");
        CliHarness.transform(input, output, host);
        Map<String, byte[]> translated = new HashMap<>();
        // A mod already built for the host is left as it is, so there may be no output to read.
        try (JarFile file = new JarFile((Files.exists(output) ? output : input).toFile())) {
            for (var it = file.entries(); it.hasMoreElements(); ) {
                var entry = it.nextElement();
                if (!entry.getName().endsWith(".class")) continue;
                translated.put(entry.getName().substring(0, entry.getName().length() - 6),
                        file.getInputStream(entry).readAllBytes());
            }
        }
        return translated;
    }

    /** The fixture's class files, compiled against the fake host and the 26.3 API it was written for. */
    private Map<String, byte[]> compileFixture() throws Exception {
        Path host = Host264RowsTest.Host264.compiledHost();
        Path api = compile(dir.resolve("api263"), sources(API_263), host.toString());
        Path src = dir.resolve("src/fixture/cmd264/OldCommands.java");
        Files.createDirectories(src.getParent());
        Files.writeString(src, SOURCE);
        Path out = compile(dir.resolve("fixture"), List.of(src.toString()), host + File.pathSeparator + api);
        Map<String, byte[]> classes = new LinkedHashMap<>();
        try (Stream<Path> files = Files.walk(out)) {
            for (Path file : files.filter(path -> path.toString().endsWith(".class")).toList()) {
                classes.put(out.relativize(file).toString().replace(File.separatorChar, '/'), Files.readAllBytes(file));
            }
        }
        return classes;
    }

    private static Path compile(Path out, List<String> sources, String classPath) throws Exception {
        Files.createDirectories(out);
        List<String> args = new ArrayList<>(List.of("-d", out.toString(), "--release", "17", "-nowarn",
                "-cp", classPath + File.pathSeparator + gsonJar()));
        args.addAll(sources);
        ByteArrayOutputStream errors = new ByteArrayOutputStream();
        int status = ToolProvider.getSystemJavaCompiler().run(null, null, errors, args.toArray(new String[0]));
        if (status != 0) throw new IllegalStateException("The command fixture did not compile:\n" + errors);
        return out;
    }

    private static List<String> sources(Path root) throws Exception {
        try (Stream<Path> files = Files.walk(root)) {
            return files.filter(path -> path.toString().endsWith(".java")).map(Path::toString).toList();
        }
    }

    private static String gsonJar() {
        for (String entry : System.getProperty("java.class.path").split(File.pathSeparator)) {
            if (entry.contains("/com/google/code/gson/")) return entry;
        }
        throw new IllegalStateException("Gson is not on the test class path");
    }

    private static Object call(Class<?> mod, String name) throws Throwable {
        try {
            return mod.getMethod(name).invoke(null);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }

    private static Object typeObjectOf(Object builder) throws Exception {
        return builder.getClass().getMethod("getType").invoke(builder);
    }

    private static String typeOf(Object builder) throws Exception {
        return String.valueOf(typeObjectOf(builder));
    }

    private static Object requirementOf(Object builder) throws Exception {
        return builder.getClass().getMethod("getRequirement").invoke(builder);
    }

    private static Object parse(Host264RowsTest.Host264 host, Object argumentType, String text) throws Exception {
        Class<?> reader = host.type("com.mojang.brigadier.StringReader");
        Object input = reader.getConstructor(String.class).newInstance(text);
        return host.type("com.mojang.brigadier.arguments.ArgumentType").getMethod("parse", reader)
                .invoke(argumentType, input);
    }

    private static Object level(Host264RowsTest.Host264 host, String level) throws Exception {
        Class<?> levels = host.type("net.minecraft.server.permissions.PermissionLevel");
        Object value = levels.getField(level).get(null);
        return host.type("net.minecraft.server.permissions.LevelBasedPermissionSet").getConstructor(levels)
                .newInstance(value);
    }

    private static Object stack(Host264RowsTest.Host264 host, Object permissions, boolean player) throws Exception {
        Class<?> set = host.type("net.minecraft.server.permissions.PermissionSet");
        Class<?> entity = host.type("net.minecraft.world.entity.Entity");
        Object source = player ? host.type("net.minecraft.server.level.ServerPlayer").getConstructor(set).newInstance(permissions)
                : null;
        return host.type("net.minecraft.commands.CommandSourceStack").getConstructor(set, entity)
                .newInstance(permissions, source);
    }

    @Test
    @DisplayName("The rebuilt suggestion implements 26.4's open server-only form, since CustomSuggestion is sealed")
    void rebuiltSuggestionAvoidsTheSealedInterface() throws Exception {
        byte[] bytes;
        try (var in = Commands264Test.class.getClassLoader()
                .getResourceAsStream("com/retromod/legacyapi/minecraft/commands/LegacySuggestion.class")) {
            assertNotNull(in, "the rebuilt suggestion was not built");
            bytes = in.readAllBytes();
        }
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        // A 26.4 server refused the old form at startup with IncompatibleClassChangeError (failed same package check).
        assertEquals(List.of("net/minecraft/commands/suggestions/ServerOnlyCustomSuggestion"), node.interfaces,
                "a class outside Minecraft's package cannot implement the sealed CustomSuggestion");
    }

    private static Object suggestionContextFor(Host264RowsTest.Host264 host, Object permissions) throws Exception {
        Class<?> set = host.type("net.minecraft.server.permissions.PermissionSet");
        Class<?> player = host.type("net.minecraft.server.level.ServerPlayer");
        return host.type("net.minecraft.commands.ServerPlayerSuggestionContext").getConstructor(player, set)
                .newInstance(player.getConstructor(set).newInstance(permissions), permissions);
    }

    private static Object registered(Host264RowsTest.Host264 host, Object registry, String id) throws Exception {
        Class<?> identifier = host.type("net.minecraft.resources.Identifier");
        String[] parts = id.split(":", 2);
        Object key = identifier.getMethod("fromNamespaceAndPath", String.class, String.class).invoke(null, parts[0], parts[1]);
        return registry.getClass().getMethod("getValue", identifier).invoke(registry, key);
    }

    private static List<String> staticCalls(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        List<String> calls = new ArrayList<>();
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof MethodInsnNode call) calls.add(call.owner + "." + call.name);
            }
        }
        return calls;
    }
}
