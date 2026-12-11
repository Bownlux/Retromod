/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26;

import com.retromod.testsupport.fakemc.quads.FakeEmitter;
import com.retromod.testsupport.fakemc.quads.FakeMutable;
import com.retromod.testsupport.fakemc.quads.FakeQuad;
import com.retromod.testsupport.fakemc.quads.FakeUp;
import com.retromod.testsupport.fakemc.quads.FakeVec2;
import com.retromod.testsupport.fakemc.quads.FakeVec3;
import com.retromod.testsupport.fakemc.quads.FakeView;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** The rebuilt old quad calls read and write vanilla vertex data and serve old sprite calls, run against stand-ins for the host. */
class LegacyMeshCallsTest {

    private static final Path LEGACY = Path.of("target", "legacyapi-classes");
    private static final String CALLS = "com.retromod.legacyapi.fabric.client.renderer.LegacyMeshCalls";
    private static final String MESH = "net/fabricmc/fabric/api/client/renderer/v1/mesh/";
    private static final Map<Class<?>, String> HOST = Map.of(
            FakeVec3.class, "org/joml/Vector3fc",
            FakeVec2.class, "net/minecraft/world/phys/Vec2",
            FakeView.class, MESH + "QuadView",
            FakeMutable.class, MESH + "MutableQuadView",
            FakeEmitter.class, MESH + "QuadEmitter");

    private ClassLoader game;

    @BeforeEach
    void loadGame() throws IOException {
        Map<String, String> rename = new HashMap<>();
        HOST.forEach((fake, name) -> rename.put(internal(fake), name));
        SimpleRemapper remapper = new SimpleRemapper(rename);
        Map<String, byte[]> classes = new HashMap<>();
        HOST.forEach((fake, name) -> classes.put(name, remap(bytesOf(fake), remapper)));
        for (Class<?> fixture : new Class<?>[] {FakeQuad.class, FakeUp.class}) classes.put(internal(fixture), remap(bytesOf(fixture), remapper));
        game = new ClassLoader(ClassLoader.getPlatformClassLoader()) {
            @Override
            protected Class<?> findClass(String name) throws ClassNotFoundException {
                String internal = name.replace('.', '/');
                byte[] bytes = classes.get(internal);
                try {
                    if (bytes == null && Files.exists(LEGACY.resolve(internal + ".class"))) bytes = Files.readAllBytes(LEGACY.resolve(internal + ".class"));
                } catch (IOException e) {
                    throw new ClassNotFoundException(name, e);
                }
                if (bytes == null) throw new ClassNotFoundException(name);
                return defineClass(name, bytes, 0, bytes.length);
            }
        };
    }

    @Test
    @DisplayName("fromVanilla reads positions, ABGR colors, texture coordinates and light from 1.20 block vertex data")
    void fromVanillaReadsBlockVertexData() throws Exception {
        Object quad = quad();
        call("fromVanilla", types(MESH + "QuadEmitter", int[].class, int.class), quad, vanillaQuad(), 8);
        for (int vertex = 0; vertex < 4; vertex++) {
            assertArrayEquals(new float[] {vertex, vertex + 0.5f, -vertex}, ((float[][]) read(quad, "pos"))[vertex], 0f);
            assertArrayEquals(new float[] {vertex / 4f, 1 - vertex / 4f}, ((float[][]) read(quad, "uv"))[vertex], 0f);
            assertEquals(0x80112233 + vertex, ((int[]) read(quad, "color"))[vertex], "ABGR 0x80332211 reads as ARGB 0x80112233");
            assertEquals(0xF000F0 + vertex, ((int[]) read(quad, "light"))[vertex]);
        }
    }

    @Test
    @DisplayName("toVanilla writes the same layout back, with the face normal for vertices that have none")
    void toVanillaRoundTrips() throws Exception {
        Object quad = quad();
        int[] source = vanillaQuad();
        call("fromVanilla", types(MESH + "MutableQuadView", int[].class, int.class), quad, source, 8);
        ((float[][]) read(quad, "normal"))[2] = new float[] {1, 0, 0};
        int[] target = new int[40];
        call("toVanilla", types(MESH + "QuadView", int[].class, int.class), quad, target, 8);
        for (int vertex = 0; vertex < 4; vertex++) {
            for (int slot = 0; slot < 7; slot++) {
                assertEquals(source[8 + vertex * 8 + slot], target[8 + vertex * 8 + slot], "vertex " + vertex + " slot " + slot);
            }
        }
        assertEquals(127 << 8, target[8 + 7], "a vertex without a normal takes the upward face normal");
        assertEquals(127, target[8 + 2 * 8 + 7], "a vertex normal wins over the face normal");
    }

    @Test
    @DisplayName("Old sprite calls ignore the sprite index and set the quad's own colors and texture coordinates")
    void oldSpriteCallsReachTheQuad() throws Exception {
        Object quad = quad();
        call("spriteColor", types(MESH + "MutableQuadView", int.class, int.class, int.class, int.class, int.class), quad, 0, 1, 2, 3, 4);
        assertArrayEquals(new int[] {1, 2, 3, 4}, (int[]) read(quad, "color"));
        Object uv = game.loadClass("net.minecraft.world.phys.Vec2").getConstructor(float.class, float.class).newInstance(0.25f, 0.75f);
        call("sprite", types(MESH + "QuadEmitter", int.class, int.class, "net/minecraft/world/phys/Vec2"), quad, 3, 0, uv);
        assertArrayEquals(new float[] {0.25f, 0.75f}, ((float[][]) read(quad, "uv"))[3], 0f);
        Object same = call("spriteUnitSquare", types(MESH + "QuadEmitter", int.class), quad, 0);
        assertEquals(quad, same, "the old emitter form returns the emitter");
        assertArrayEquals(new float[] {1, 1}, ((float[][]) read(quad, "uv"))[2], 0f);
    }

    // ---- fixtures ----

    // One quad at offset 8: positions (v, v + 0.5, -v), ABGR color 0x80332211 + v, uv (v / 4, 1 - v / 4) and light 0xF000F0 + v.
    private static int[] vanillaQuad() {
        int[] data = new int[40];
        for (int vertex = 0; vertex < 4; vertex++) {
            int at = 8 + vertex * 8;
            data[at] = Float.floatToRawIntBits(vertex);
            data[at + 1] = Float.floatToRawIntBits(vertex + 0.5f);
            data[at + 2] = Float.floatToRawIntBits(-vertex);
            data[at + 3] = 0x80332211 + (vertex << 16);
            data[at + 4] = Float.floatToRawIntBits(vertex / 4f);
            data[at + 5] = Float.floatToRawIntBits(1 - vertex / 4f);
            data[at + 6] = 0xF000F0 + vertex;
        }
        return data;
    }

    private Object quad() throws Exception {
        return game.loadClass(FakeQuad.class.getName()).getConstructor().newInstance();
    }

    private Class<?>[] types(Object... types) throws ClassNotFoundException {
        Class<?>[] classes = new Class<?>[types.length];
        for (int i = 0; i < types.length; i++) {
            classes[i] = types[i] instanceof Class<?> type ? type : game.loadClass(((String) types[i]).replace('/', '.'));
        }
        return classes;
    }

    private Object call(String name, Class<?>[] types, Object... args) throws Exception {
        Method method = game.loadClass(CALLS).getMethod(name, types);
        return method.invoke(null, args);
    }

    private static Object read(Object quad, String field) throws Exception {
        Field declared = quad.getClass().getField(field);
        return declared.get(quad);
    }

    private static String internal(Class<?> type) {
        return type.getName().replace('.', '/');
    }

    private static byte[] bytesOf(Class<?> type) {
        try (InputStream in = type.getResourceAsStream("/" + internal(type) + ".class")) {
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
