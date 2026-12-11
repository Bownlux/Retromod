/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26;

import com.retromod.testsupport.fakemc.fluids.FakeComponent;
import com.retromod.testsupport.fakemc.fluids.FakeFluid;
import com.retromod.testsupport.fakemc.fluids.FakeOldVariantHandlers;
import com.retromod.testsupport.fakemc.fluids.FakeSprite;
import com.retromod.testsupport.fakemc.fluids.FakeVariant;
import com.retromod.testsupport.fakemc.fluids.FakeVariantAttributes;
import com.retromod.testsupport.fakemc.fluids.FakeVariantHandler;
import com.retromod.testsupport.fakemc.fluids.FakeVariantRendering;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Array;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The old fluid variant sprite and fill calls reach an old handler's own methods, run against stand-ins for the host. */
class LegacyFluidVariantRenderingTest {

    private static final Path LEGACY = Path.of("target", "legacyapi-classes");
    private static final Path MAIN = Path.of("target", "classes");
    private static final String HELPER = "com.retromod.legacyapi.fabric.client.render.fluid.LegacyFluidVariantRendering";
    private static final String TRANSFER = "net/fabricmc/fabric/api/transfer/v1/";
    private static final Map<Class<?>, String> HOST = Map.of(
            FakeFluid.class, "net/minecraft/world/level/material/Fluid",
            FakeSprite.class, "net/minecraft/client/renderer/texture/TextureAtlasSprite",
            FakeComponent.class, "net/minecraft/network/chat/Component",
            FakeVariant.class, TRANSFER + "fluid/FluidVariant",
            FakeVariantAttributes.class, TRANSFER + "fluid/FluidVariantAttributes",
            FakeVariantHandler.class, TRANSFER + "client/fluid/FluidVariantRenderHandler",
            FakeVariantRendering.class, TRANSFER + "client/fluid/FluidVariantRendering");
    private static final List<String> FIXTURES = List.of(internal(FakeOldVariantHandlers.class),
            internal(FakeOldVariantHandlers.class) + "$OwnSprites", internal(FakeOldVariantHandlers.class) + "$Plain");

    private ClassLoader game;

    @BeforeEach
    void loadGame() throws IOException {
        Map<String, String> rename = new HashMap<>();
        HOST.forEach((fake, name) -> rename.put(internal(fake), name));
        SimpleRemapper remapper = new SimpleRemapper(rename);
        Map<String, byte[]> classes = new HashMap<>();
        HOST.forEach((fake, name) -> classes.put(name, remap(bytesOf(internal(fake)), remapper)));
        for (String fixture : FIXTURES) classes.put(fixture, remap(bytesOf(fixture), remapper));
        game = new ClassLoader(ClassLoader.getPlatformClassLoader()) {
            @Override
            protected Class<?> findClass(String name) throws ClassNotFoundException {
                String internal = name.replace('.', '/');
                byte[] bytes = classes.get(internal);
                try {
                    if (bytes == null && Files.exists(LEGACY.resolve(internal + ".class"))) bytes = Files.readAllBytes(LEGACY.resolve(internal + ".class"));
                    if (bytes == null && Files.exists(MAIN.resolve(internal + ".class"))) bytes = Files.readAllBytes(MAIN.resolve(internal + ".class"));
                } catch (IOException e) {
                    throw new ClassNotFoundException(name, e);
                }
                if (bytes == null) throw new ClassNotFoundException(name);
                return defineClass(name, bytes, 0, bytes.length);
            }
        };
    }

    @Test
    @DisplayName("FluidVariantRendering.getSprites and getSprite ask a package-private old handler for its own sprites")
    void spritesComeFromTheOldHandler() throws Exception {
        useHandler("ownSprites");
        Object variant = variant(false);
        Object sprites = call("getSprites", new String[] {TRANSFER + "fluid/FluidVariant"}, variant);
        assertEquals(2, Array.getLength(sprites));
        assertEquals("still", name(Array.get(sprites, 0)));
        assertEquals("still", name(call("getSprite", new String[] {TRANSFER + "fluid/FluidVariant"}, variant)));
    }

    @Test
    @DisplayName("fillsFromTop takes the handler's own answer, else whether the fluid is lighter than air")
    void fillsFromTopFallsBackToTheVariant() throws Exception {
        useHandler("ownSprites");
        assertEquals(true, call("fillsFromTop", new String[] {TRANSFER + "fluid/FluidVariant"}, variant(false)));

        Object plain = game.loadClass(FakeOldVariantHandlers.class.getName() + "$Plain").getConstructor().newInstance();
        String[] handlerCall = {TRANSFER + "client/fluid/FluidVariantRenderHandler", TRANSFER + "fluid/FluidVariant"};
        assertEquals(true, call("fillsFromTop", handlerCall, plain, variant(true)));
        assertEquals(false, call("fillsFromTop", handlerCall, plain, variant(false)));
    }

    // ---- fixtures ----

    private void useHandler(String factory) throws Exception {
        Object handler = game.loadClass(FakeOldVariantHandlers.class.getName()).getMethod(factory).invoke(null);
        game.loadClass((TRANSFER + "client/fluid/FluidVariantRendering").replace('/', '.')).getField("handler").set(null, handler);
    }

    private Object variant(boolean lighterThanAir) throws Exception {
        return game.loadClass(FakeOldVariantHandlers.class.getName()).getMethod("variant", boolean.class).invoke(null, lighterThanAir);
    }

    private Object call(String name, String[] types, Object... args) throws Exception {
        Class<?>[] classes = new Class<?>[types.length];
        for (int i = 0; i < types.length; i++) classes[i] = game.loadClass(types[i].replace('/', '.'));
        Method method = game.loadClass(HELPER).getMethod(name, classes);
        return method.invoke(null, args);
    }

    private static String name(Object sprite) throws Exception {
        return (String) sprite.getClass().getField("name").get(sprite);
    }

    private static String internal(Class<?> type) {
        return type.getName().replace('.', '/');
    }

    private static byte[] bytesOf(String internal) {
        try (InputStream in = LegacyFluidVariantRenderingTest.class.getResourceAsStream("/" + internal + ".class")) {
            return in.readAllBytes();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] remap(byte[] bytes, SimpleRemapper remapper) {
        ClassWriter writer = new ClassWriter(0);
        new ClassReader(bytes).accept(new ClassRemapper(writer, remapper), 0);
        return writer.toByteArray();
    }
}
