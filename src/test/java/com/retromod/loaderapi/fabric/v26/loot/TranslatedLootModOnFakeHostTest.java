/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26.loot;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.loaderapi.CliHarness;
import com.retromod.loaderapi.LoaderApiFixtures;
import com.retromod.loaderapi.LoaderApiTestSupport;
import com.retromod.loaderapi.fabric.v26.net.FakeHost;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.jar.JarFile;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Old loot hooks and a 1.21.1 resource condition, translated through the CLI path and run on the fake 26.x host. */
class TranslatedLootModOnFakeHostTest {

    private static final Path OLD_MODS = Path.of("src/test/resources/loaderapi/oldmods/l1");
    private static final String EVENTS = "net.fabricmc.fabric.api.loot.v3.LootTableEvents";
    private static final String LOOT = "net.minecraft.world.level.storage.loot.";
    private static final String CONDITION = "net.fabricmc.fabric.api.resource.conditions.v1.ResourceCondition";

    private AutoCloseable runtime;
    private String savedHost;

    @TempDir
    Path dir;

    @AfterEach
    void tearDown() throws Exception {
        if (runtime != null) runtime.close();
        RetromodTransformer.getInstance().clearRedirectsForTesting();
        if (savedHost != null) RetromodVersion.TARGET_MC_VERSION = savedHost;
    }

    @ParameterizedTest(name = "translated for {0}")
    @ValueSource(strings = {"26.1", "26.3"})
    @DisplayName("Old v1 and v2 loot callbacks of every shape run from the host's v3 MODIFY, and a failing one is skipped")
    void oldCallbacksRunFromTheHostEvent(String host) throws Throwable {
        Map<String, byte[]> classes = new HashMap<>(translate("l1old", "1.20.1",
                compile("stubs-1.20.1", "mods-1.20.1", "fixture/l1old/"), host));
        classes.putAll(translate("l1new", "1.21.1", compile("stubs-1.21", "mods-1.21", "fixture/l1new/"), host));
        try (FakeHost fake = FakeHost.start()) {
            ClassLoader mods = fake.defineMod(classes);
            run(mods, "fixture.l1old.OldLoot", "register");
            run(mods, "fixture.l1new.NewLoot", "register");

            Object builder = fake.type(LOOT + "LootTable").getMethod("lootTable").invoke(null);
            fireModify(fake, key(fake, "minecraft:chests/test"), builder, source(fake, "VANILLA"));
            assertEquals(List.of("1.20.1 modify minecraft:chests/test builtin true builder true no manager true",
                    "1.21.1 modify minecraft:chests/test builtin true", "v1 loading minecraft:chests/test"), events(fake),
                    "the failing callback is skipped and the ones after it still run");
            List<?> pools = (List<?>) builder.getClass().getField("pools").get(builder);
            assertEquals(1, pools.size(), "the v1 callback added its pool to the host's own builder");
            assertEquals(List.of("null"), pools.get(0).getClass().getField("entries").get(pools.get(0)),
                    "the v1 pool builder took its entry through the v3 builder");
        }
    }

    @Test
    @DisplayName("An old REPLACE callback answers the host's v3 REPLACE; null keeps the table")
    void oldReplaceAnswersTheHostEvent() throws Throwable {
        Map<String, byte[]> classes = translate("l1old", "1.20.1", compile("stubs-1.20.1", "mods-1.20.1", "fixture/l1old/"),
                "26.3");
        try (FakeHost fake = FakeHost.start()) {
            ClassLoader mods = fake.defineMod(classes);
            run(mods, "fixture.l1old.OldLoot", "register");
            Object table = fake.type(LOOT + "LootTable$Builder").getMethod("build")
                    .invoke(fake.type(LOOT + "LootTable").getMethod("lootTable").invoke(null));
            assertSame(table, fireReplace(fake, key(fake, "minecraft:chests/old"), table));
            assertNull(fireReplace(fake, key(fake, "minecraft:chests/test"), table));
        }
    }

    @Test
    @DisplayName("A 1.21.1 condition answers the 26.3 host's test, and a mod's own test call keeps its holder lookup")
    void oldConditionAnswersTheHost() throws Throwable {
        Map<String, byte[]> classes = translate("l1new", "1.21.1", compile("stubs-1.21", "mods-1.21", "fixture/l1new/"),
                "26.3");
        try (FakeHost fake = FakeHost.start()) {
            ClassLoader mods = fake.defineMod(classes);
            Object condition = Class.forName("fixture.l1new.NewLoot", true, mods).getConstructor().newInstance();
            Class<?> infoType = fake.type("net.minecraft.resources.RegistryOps$RegistryInfoLookup");
            Object info = Proxy.newProxyInstance(infoType.getClassLoader(), new Class<?>[]{infoType},
                    (proxy, method, args) -> Optional.empty());
            Method hostTest = fake.type(CONDITION).getMethod("test", infoType);

            // The host tests with its registry info lookup, which an old condition cannot read.
            assertEquals(true, hostTest.invoke(condition, info));
            assertEquals(List.of("old condition without a lookup"), events(fake));

            // The mod's own call passes its holder lookup through unchanged.
            events(fake).clear();
            Class<?> providerType = fake.type("net.minecraft.core.HolderLookup$Provider");
            Object provider = Proxy.newProxyInstance(providerType.getClassLoader(), new Class<?>[]{providerType},
                    (proxy, method, args) -> Optional.of("a registry"));
            assertEquals(true, run(mods, "fixture.l1new.NewLoot", "check", condition, provider));
            assertEquals(List.of("old condition with a lookup"), events(fake));

            // A host condition gets a registry info lookup that answers from the mod's holder lookup.
            events(fake).clear();
            Object hostCondition = Proxy.newProxyInstance(fake.type(CONDITION).getClassLoader(),
                    new Class<?>[]{fake.type(CONDITION)}, (proxy, method, args) -> {
                        if (!method.getName().equals("test")) return null;
                        Object answer = infoType.getMethod("lookup", fake.type("net.minecraft.resources.ResourceKey"))
                                .invoke(args[0], (Object) null);
                        events(fake).add("host condition sees " + answer);
                        return false;
                    });
            assertEquals(false, run(mods, "fixture.l1new.NewLoot", "check", hostCondition, provider));
            assertEquals(List.of("host condition sees Optional[a registry]"), events(fake));
        }
    }

    @ParameterizedTest(name = "translated for {0}")
    @ValueSource(strings = {"26.3", "26.4"})
    @DisplayName("A 1.21.1 condition handed no lookup still gives Fabric API's old tag check the host's lookup")
    void oldTagCheckSeesTheHostLookup(String host) throws Throwable {
        Map<String, byte[]> classes = translate("l1tag", "1.21.1",
                compile("stubs-1.21", "mods-1.21", "fixture/l1new/TagCondition"), host);
        boolean getters = host.equals("26.4");
        try (URLClassLoader hostLoader = conditionHost(getters)) {
            ClassLoader mods = defineMod(hostLoader, classes);
            Object condition = Class.forName("fixture.l1new.TagCondition", true, mods).getConstructor().newInstance();
            Class<?> lookupType = Class.forName(getters ? "net.minecraft.core.HolderGetter$Provider"
                    : "net.minecraft.resources.RegistryOps$RegistryInfoLookup", true, hostLoader);
            Method hostTest = Class.forName(CONDITION, true, hostLoader).getMethod("test", lookupType);
            List<?> seen = (List<?>) Class.forName(TAG_CHECK, true, hostLoader).getField("SEEN").get(null);

            // Fabric API calls the host's test; the old test gets null and asks the lookup-free tag check.
            Object lookup = lookup(lookupType);
            assertEquals(true, invoke(hostTest, condition, lookup));
            assertEquals(List.of(lookup), seen, "the tag check reads the lookup of the test in progress");

            if (getters) {
                // On 26.4 a lookup that is a full holder lookup reaches the old test itself.
                Object holderLookup = lookup(Class.forName("net.minecraft.core.HolderLookup$Provider", true, hostLoader));
                assertEquals(true, invoke(hostTest, condition, holderLookup));
                assertEquals(List.of("tag condition with a lookup"),
                        Class.forName("fixture.Recorder", true, hostLoader).getField("EVENTS").get(null));
                assertEquals(1, seen.size(), "a condition given its lookup needs no lookup-free check");
            }
        }
    }

    // ---- The condition host -------------------------------------------------------------------

    private static final String TAG_CHECK = "net.fabricmc.fabric.impl.resource.conditions.ResourceConditionsImpl";

    /** A host with only what a resource condition test touches, in the 26.1 to 26.3 shape or the 26.4 one. */
    private URLClassLoader conditionHost(boolean getters) throws Exception {
        String lookup = getters ? "net.minecraft.core.HolderGetter.Provider"
                : "net.minecraft.resources.RegistryOps.RegistryInfoLookup";
        String id = "net.minecraft.resources.Identifier";
        String conditions = "package net.fabricmc.fabric.api.resource.conditions.v1; ";
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put("net/minecraft/resources/Identifier", "package net.minecraft.resources; public final class Identifier {}");
        sources.put("net/minecraft/core/HolderGetter",
                "package net.minecraft.core; public interface HolderGetter<T> { interface Provider {} }");
        // 26.4 made the holder lookup a holder getter provider and removed the registry info lookup.
        sources.put("net/minecraft/core/HolderLookup", "package net.minecraft.core; public interface HolderLookup<T> {"
                + " interface Provider" + (getters ? " extends HolderGetter.Provider" : "") + " {} }");
        if (!getters) {
            sources.put("net/minecraft/resources/RegistryOps", "package net.minecraft.resources;"
                    + " public final class RegistryOps { public interface RegistryInfoLookup {} }");
        }
        sources.put("net/fabricmc/fabric/api/resource/conditions/v1/ResourceConditionType", conditions
                + "public interface ResourceConditionType<T> { " + id + " id(); }");
        sources.put("net/fabricmc/fabric/api/resource/conditions/v1/ResourceCondition", conditions
                + "public interface ResourceCondition { ResourceConditionType<?> getType(); boolean test(" + lookup + " lookup); }");
        sources.put("net/fabricmc/fabric/api/resource/conditions/v1/ResourceConditions", conditions
                + "public final class ResourceConditions {"
                + " public static ResourceConditionType<?> getConditionType(" + id + " id) { return null; }"
                + " public static void register(ResourceConditionType<?> type) {} }");
        // Fabric API's check reports a tag missing without a lookup; this one records the lookup it was given.
        sources.put("net/fabricmc/fabric/impl/resource/conditions/ResourceConditionsImpl",
                "package net.fabricmc.fabric.impl.resource.conditions; import java.util.*;"
                + " public final class ResourceConditionsImpl { public static final List<Object> SEEN = new ArrayList<>();"
                + " public static boolean tagsPopulated(" + lookup + " lookup, " + id + " registry, List<" + id + "> tags)"
                + " { SEEN.add(lookup); return lookup != null; } }");
        sources.put("fixture/Recorder", "package fixture; import java.util.*; public final class Recorder {"
                + " public static final List<String> EVENTS = new ArrayList<>();"
                + " public static void note(String what) { EVENTS.add(what); } }");

        Path source = Files.createDirectories(dir.resolve(getters ? "host-26.4-src" : "host-26.3-src"));
        Path out = Files.createDirectories(dir.resolve(getters ? "host-26.4" : "host-26.3"));
        List<String> args = new ArrayList<>(List.of("-d", out.toString(), "--release", "17", "-nowarn", "-proc:none"));
        for (Map.Entry<String, String> entry : sources.entrySet()) {
            Path file = source.resolve(entry.getKey() + ".java");
            Files.createDirectories(file.getParent());
            Files.writeString(file, entry.getValue());
            args.add(file.toString());
        }
        ByteArrayOutputStream errors = new ByteArrayOutputStream();
        if (ToolProvider.getSystemJavaCompiler().run(null, null, errors, args.toArray(new String[0])) != 0) {
            throw new IllegalStateException("The condition host did not compile:\n" + errors);
        }
        return new URLClassLoader(new URL[]{out.toUri().toURL()}, ClassLoader.getPlatformClassLoader());
    }

    /** Defines translated mod classes on top of {@code host}, the way Knot loads a mod jar. */
    private static ClassLoader defineMod(ClassLoader host, Map<String, byte[]> classes) {
        return new ClassLoader(host) {
            @Override
            protected Class<?> findClass(String name) throws ClassNotFoundException {
                byte[] bytes = classes.get(name.replace('.', '/'));
                if (bytes == null) throw new ClassNotFoundException(name);
                return defineClass(name, bytes, 0, bytes.length);
            }
        };
    }

    /** A host lookup of {@code type} that only answers identity. */
    private static Object lookup(Class<?> type) {
        return Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (self, method, args) ->
                switch (method.getName()) {
                    case "equals" -> self == args[0];
                    case "hashCode" -> System.identityHashCode(self);
                    case "toString" -> "a host " + type.getSimpleName();
                    default -> null;
                });
    }

    // ---- The fake host ----------------------------------------------------------------------

    private static Object key(FakeHost fake, String id) throws Exception {
        Class<?> keys = fake.type("net.minecraft.resources.ResourceKey");
        Class<?> ids = fake.type("net.minecraft.resources.Identifier");
        Object registry = keys.getMethod("createRegistryKey", ids).invoke(null, id(fake, "minecraft:loot_table"));
        return keys.getMethod("create", keys, ids).invoke(null, registry, id(fake, id));
    }

    private static Object id(FakeHost fake, String text) throws Exception {
        String[] parts = text.split(":", 2);
        return fake.type("net.minecraft.resources.Identifier").getMethod("fromNamespaceAndPath", String.class,
                String.class).invoke(null, parts[0], parts[1]);
    }

    private static Object source(FakeHost fake, String name) throws Exception {
        return fake.type("net.fabricmc.fabric.api.loot.v3.LootTableSource").getField(name).get(null);
    }

    private static void fireModify(FakeHost fake, Object key, Object builder, Object source) throws Throwable {
        Class<?> modify = fake.type(EVENTS + "$Modify");
        Method method = modify.getMethod("modifyLootTable", fake.type("net.minecraft.resources.ResourceKey"),
                fake.type(LOOT + "LootTable$Builder"), fake.type("net.fabricmc.fabric.api.loot.v3.LootTableSource"),
                fake.type("net.minecraft.core.HolderLookup$Provider"));
        invoke(method, invoker(fake, "MODIFY"), key, builder, source, null);
    }

    private static Object fireReplace(FakeHost fake, Object key, Object table) throws Throwable {
        Class<?> replace = fake.type(EVENTS + "$Replace");
        Method method = replace.getMethod("replaceLootTable", fake.type("net.minecraft.resources.ResourceKey"),
                fake.type(LOOT + "LootTable"), fake.type("net.fabricmc.fabric.api.loot.v3.LootTableSource"),
                fake.type("net.minecraft.core.HolderLookup$Provider"));
        return invoke(method, invoker(fake, "REPLACE"), key, table, source(fake, "VANILLA"), null);
    }

    private static Object invoker(FakeHost fake, String event) throws Exception {
        Object hostEvent = fake.type(EVENTS).getField(event).get(null);
        return hostEvent.getClass().getMethod("invoker").invoke(hostEvent);
    }

    private static Object invoke(Method method, Object target, Object... args) throws Throwable {
        try {
            return method.invoke(target, args);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }

    private static Object run(ClassLoader mods, String className, String method, Object... args) throws Throwable {
        for (Method candidate : Class.forName(className, true, mods).getMethods()) {
            if (candidate.getName().equals(method) && candidate.getParameterCount() == args.length
                    && java.lang.reflect.Modifier.isStatic(candidate.getModifiers())) {
                return invoke(candidate, null, args);
            }
        }
        throw new NoSuchMethodException(className + "." + method);
    }

    @SuppressWarnings("unchecked")
    private static List<String> events(FakeHost fake) throws Exception {
        return (List<String>) fake.type("fixture.Recorder").getField("EVENTS").get(null);
    }

    // ---- Old mods -----------------------------------------------------------------------------

    /** Compiles one stub set and the old mod sources against it and returns the classes under {@code packages}. */
    private static Map<String, byte[]> compile(String stubs, String mods, String... packages) throws Exception {
        Path out = Files.createTempDirectory("retromod-l1-oldmod");
        List<String> args = new ArrayList<>(List.of("-d", out.toString(), "--release", "17", "-nowarn",
                "-Xlint:none", "-proc:none", "-cp", System.getProperty("java.class.path")));
        for (String folder : List.of(stubs, mods)) {
            try (Stream<Path> files = Files.walk(OLD_MODS.resolve(folder))) {
                files.filter(path -> path.toString().endsWith(".java")).forEach(path -> args.add(path.toString()));
            }
        }
        JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
        ByteArrayOutputStream errors = new ByteArrayOutputStream();
        if (javac.run(null, null, errors, args.toArray(new String[0])) != 0) {
            throw new IllegalStateException("The old mod did not compile:\n" + errors);
        }
        Map<String, byte[]> classes = new LinkedHashMap<>();
        try (Stream<Path> files = Files.walk(out)) {
            for (Path file : files.filter(path -> path.toString().endsWith(".class")).toList()) {
                String name = out.relativize(file).toString().replace('\\', '/');
                for (String prefix : packages) {
                    if (name.startsWith(prefix)) classes.put(name, Files.readAllBytes(file));
                }
            }
        }
        return classes;
    }

    /** Translates one small mod built for {@code minecraft} through the CLI path. */
    private Map<String, byte[]> translate(String id, String minecraft, Map<String, byte[]> classes, String host)
            throws Exception {
        if (savedHost == null) savedHost = RetromodVersion.TARGET_MC_VERSION;
        if (runtime == null) runtime = LoaderApiTestSupport.runtimeOn(LoaderApiTestSupport.fabricProvider());
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\r\n\r\n".getBytes(StandardCharsets.UTF_8));
        entries.put("fabric.mod.json", ("{\"schemaVersion\":1,\"id\":\"" + id + "\",\"version\":\"1.0\","
                + "\"depends\":{\"minecraft\":\"" + minecraft + "\",\"fabric-api\":\"*\"}}")
                .getBytes(StandardCharsets.UTF_8));
        entries.putAll(classes);
        Path input = dir.resolve(id + ".jar");
        Files.write(input, LoaderApiFixtures.jar(entries));
        Path output = dir.resolve(id + "-" + host + ".jar");
        CliHarness.transform(input, output, host);
        Map<String, byte[]> translated = new HashMap<>();
        try (JarFile file = new JarFile(output.toFile())) {
            for (var it = file.entries(); it.hasMoreElements(); ) {
                var entry = it.nextElement();
                if (!entry.getName().endsWith(".class")) continue;
                translated.put(entry.getName().substring(0, entry.getName().length() - 6),
                        file.getInputStream(entry).readAllBytes());
            }
        }
        assertTrue(!translated.isEmpty(), "the translated jar has classes");
        return translated;
    }
}
