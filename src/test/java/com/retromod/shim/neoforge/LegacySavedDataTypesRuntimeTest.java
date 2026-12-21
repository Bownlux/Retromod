/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.neoforge;

import com.retromod.testsupport.fakemc.saveddata.FakeCodec;
import com.retromod.testsupport.fakemc.saveddata.FakeDataFixTypes;
import com.retromod.testsupport.fakemc.saveddata.FakeIdentifier;
import com.retromod.testsupport.fakemc.saveddata.FakeLazyCodec;
import com.retromod.testsupport.fakemc.saveddata.FakeLevelCodec;
import com.retromod.testsupport.fakemc.saveddata.FakeLevelData;
import com.retromod.testsupport.fakemc.saveddata.FakeMinecraftServer;
import com.retromod.testsupport.fakemc.saveddata.FakeSavedData;
import com.retromod.testsupport.fakemc.saveddata.FakeSavedDataStorage;
import com.retromod.testsupport.fakemc.saveddata.FakeSavedDataType;
import com.retromod.testsupport.fakemc.saveddata.FakeServerLevel;
import com.retromod.testsupport.fakemc.saveddata.FakeServerLifecycleHooks;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;

/** The rebuilt level factories of NeoForge 26.4.0.0's saved data types, run against stand-ins for the 26.4.0.34 storage. */
class LegacySavedDataTypesRuntimeTest {

    private static final Path COMPILED = Path.of("target", "legacyapi-classes");
    private static final String TYPES = LegacyNeoForgeBeta34.SAVED_DATA_TYPES;
    private static final Map<Class<?>, String> NAMES = Map.ofEntries(
            Map.entry(FakeIdentifier.class, "net/minecraft/resources/Identifier"),
            Map.entry(FakeDataFixTypes.class, "net/minecraft/util/datafix/DataFixTypes"),
            Map.entry(FakeSavedData.class, LegacyNeoForgeBeta34.SAVED_DATA),
            Map.entry(FakeSavedDataType.class, LegacyNeoForgeBeta34.SAVED_DATA_TYPE),
            Map.entry(FakeSavedDataStorage.class, LegacyNeoForgeBeta34.SAVED_DATA_STORAGE),
            Map.entry(FakeServerLevel.class, "net/minecraft/server/level/ServerLevel"),
            Map.entry(FakeMinecraftServer.class, "net/minecraft/server/MinecraftServer"),
            Map.entry(FakeServerLifecycleHooks.class, "net/neoforged/neoforge/server/ServerLifecycleHooks"),
            Map.entry(FakeCodec.class, "com/mojang/serialization/Codec"),
            Map.entry(FakeLazyCodec.class, "com/mojang/serialization/LazyCodecForTest"),
            Map.entry(FakeLevelData.class, "probe/LevelData"),
            Map.entry(FakeLevelCodec.class, "probe/LevelCodec"));

    private ClassLoader game;

    @BeforeEach
    void loadGame() throws IOException {
        Map<String, String> rename = new HashMap<>();
        NAMES.forEach((fake, name) -> rename.put(fake.getName().replace('.', '/'), name));
        SimpleRemapper remapper = new SimpleRemapper(rename);
        Map<String, byte[]> classes = new HashMap<>();
        NAMES.forEach((fake, name) -> classes.put(name.replace('/', '.'), remap(bytesOf(fake), remapper)));
        for (String rebuilt : List.of(TYPES, TYPES + "$Factory", TYPES + "$Factories")) {
            classes.put(rebuilt.replace('/', '.'), Files.readAllBytes(COMPILED.resolve(rebuilt + ".class")));
        }
        game = new ClassLoader(ClassLoader.getPlatformClassLoader()) {
            @Override
            protected Class<?> findClass(String name) throws ClassNotFoundException {
                byte[] bytes = classes.get(name);
                if (bytes == null) throw new ClassNotFoundException(name);
                return defineClass(name, bytes, 0, bytes.length);
            }
        };
    }

    @Test
    @DisplayName("Each level's storage makes the mod's data with that level, and keeps it under one type")
    void eachLevelGetsItsOwnData() throws Exception {
        Object overworld = newInstance("net.minecraft.server.level.ServerLevel");
        Object nether = newInstance("net.minecraft.server.level.ServerLevel");
        runServer(overworld, nether);
        Object type = oldType();

        Object first = call("computeIfAbsent", storageOf(overworld), type);
        assertSame(overworld, levelOf(first), "the overworld's data was made for the overworld");
        assertSame(first, call("computeIfAbsent", storageOf(overworld), type), "a second call finds the same data");
        assertSame(first, call("get", storageOf(overworld), type));
        Object other = call("computeIfAbsent", storageOf(nether), type);
        assertSame(nether, levelOf(other), "the nether's data was made for the nether");

        // The storage holds the data under one type, whose codec the mod's factory made for that level.
        Object[] held = (Object[]) storageOf(overworld).getClass().getMethod("types").invoke(storageOf(overworld));
        assertEquals(1, held.length);
        Object codec = held[0].getClass().getMethod("codec").invoke(held[0]);
        assertSame(overworld, codec.getClass().getField("level").get(codec));
    }

    @Test
    @DisplayName("A get before the first computeIfAbsent caches the same type, so the data made later is found")
    void getThenCompute() throws Exception {
        Object level = newInstance("net.minecraft.server.level.ServerLevel");
        runServer(level);
        Object type = oldType();

        assertNull(call("get", storageOf(level), type));
        Object made = call("computeIfAbsent", storageOf(level), type);
        assertSame(made, call("get", storageOf(level), type));
        Object[] held = (Object[]) storageOf(level).getClass().getMethod("types").invoke(storageOf(level));
        assertEquals(1, held.length, "one type for the level, not one per call");
    }

    @Test
    @DisplayName("The server's own storage, and the type read directly, hand the factories no level, as 26.4.0.0 did")
    void noLevelWhereNoneExists() throws Exception {
        runServer(newInstance("net.minecraft.server.level.ServerLevel"));
        Object type = oldType();
        Object serverStorage = newInstance(LegacyNeoForgeBeta34.SAVED_DATA_STORAGE.replace('/', '.'));

        assertNull(levelOf(call("computeIfAbsent", serverStorage, type)));
        Supplier<?> constructor = (Supplier<?>) type.getClass().getMethod("constructor").invoke(type);
        assertNull(levelOf(constructor.get()));
    }

    @Test
    @DisplayName("A type the mod built the vanilla way reaches the storage unchanged")
    void vanillaTypesPassThrough() throws Exception {
        Object level = newInstance("net.minecraft.server.level.ServerLevel");
        runServer(level);
        Class<?> typeClass = game.loadClass(LegacyNeoForgeBeta34.SAVED_DATA_TYPE.replace('/', '.'));
        Class<?> dataClass = game.loadClass("probe.LevelData");
        Supplier<Object> constructor = () -> construct(dataClass, (Object) null);
        Object plain = typeClass.getConstructors()[0].newInstance(null, constructor, null, null);

        call("set", storageOf(level), plain, construct(dataClass, level));
        Object[] held = (Object[]) storageOf(level).getClass().getMethod("types").invoke(storageOf(level));
        assertSame(plain, held[0]);
    }

    // A type built as AE2 builds its own: new SavedDataType(id, level -> data, level -> codec).
    private Object oldType() throws Exception {
        Class<?> factory = game.loadClass(TYPES.replace('/', '.') + "$Factory");
        Class<?> dataClass = game.loadClass("probe.LevelData");
        Class<?> codecClass = game.loadClass("probe.LevelCodec");
        Method of = find("of", 3);
        return of.invoke(null, null, factory(factory, dataClass), factory(factory, codecClass));
    }

    // A factory lambda: create(level) builds the class with that level.
    private Object factory(Class<?> factory, Class<?> made) {
        return Proxy.newProxyInstance(game, new Class<?>[] {factory}, (proxy, method, args) -> switch (method.getName()) {
            case "create" -> construct(made, args[0]);
            case "hashCode" -> System.identityHashCode(proxy);
            case "equals" -> proxy == args[0];
            default -> "factory";
        });
    }

    private void runServer(Object... levels) throws Exception {
        Object server = game.loadClass("net.minecraft.server.MinecraftServer").getConstructor(List.class).newInstance(List.of(levels));
        game.loadClass("net.neoforged.neoforge.server.ServerLifecycleHooks").getMethod("setCurrentServer", server.getClass())
                .invoke(null, server);
    }

    private Object call(String name, Object... args) throws Exception {
        return find(name, args.length).invoke(null, args);
    }

    private Method find(String name, int arity) throws ClassNotFoundException {
        for (Method method : game.loadClass(TYPES.replace('/', '.')).getMethods()) {
            if (method.getName().equals(name) && method.getParameterCount() == arity) return method;
        }
        throw new AssertionError("no " + name + " with " + arity + " arguments");
    }

    private Object newInstance(String name) throws Exception {
        return game.loadClass(name).getConstructor().newInstance();
    }

    private static Object storageOf(Object level) throws Exception {
        return level.getClass().getMethod("getDataStorage").invoke(level);
    }

    private static Object levelOf(Object data) throws Exception {
        return data.getClass().getField("level").get(data);
    }

    private static Object construct(Class<?> type, Object level) {
        try {
            return type.getConstructor(Object.class).newInstance(level);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static byte[] remap(byte[] bytes, SimpleRemapper remapper) {
        ClassWriter writer = new ClassWriter(0);
        new ClassReader(bytes).accept(new ClassRemapper(writer, remapper), 0);
        return writer.toByteArray();
    }

    private static byte[] bytesOf(Class<?> type) {
        try (InputStream in = type.getClassLoader().getResourceAsStream(type.getName().replace('.', '/') + ".class")) {
            return in.readAllBytes();
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }
}
