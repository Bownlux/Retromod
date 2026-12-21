/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26;

import com.retromod.testsupport.fakemc.fluidquads.FakeConsumer;
import com.retromod.testsupport.fakemc.fluidquads.FakeFace;
import com.retromod.testsupport.fakemc.fluidquads.FakeFluidHook;
import com.retromod.testsupport.fakemc.fluidquads.FakeHandler;
import com.retromod.testsupport.fakemc.fluidquads.FakeLayer;
import com.retromod.testsupport.fakemc.fluidquads.FakeOldFluidHandlers;
import com.retromod.testsupport.fakemc.fluidquads.FakePos;
import com.retromod.testsupport.fakemc.fluidquads.FakeQuad;
import com.retromod.testsupport.fakemc.fluidquads.FakeRenderer263;
import com.retromod.testsupport.fakemc.fluidquads.FakeRenderer264;
import com.retromod.testsupport.fakemc.fluidquads.FakeSuperRender;
import com.retromod.testsupport.fakemc.fluidquads.FakeUv;
import com.retromod.testsupport.fakemc.fluidquads.FakeVec3;
import com.retromod.testsupport.fakemc.fluidquads.FakeVec3c;
import com.retromod.testsupport.fakemc.frapi.FakeBlockAndTintGetter;
import com.retromod.testsupport.fakemc.frapi.FakeBlockState;
import com.retromod.testsupport.fakemc.frapi.FakeFluidState;
import com.retromod.testsupport.fakemc.frapi.FakeSprite;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

/** Batch R2: old fluid draws reach 26.4's whole-quad fluid output, hosts up to 26.3 keep their builders, and no draw comes back. */
class LegacyFluidOutputsTest {

    private static final Path LEGACY = Path.of("target", "legacyapi-classes");
    private static final Path MAIN = Path.of("target", "classes");
    private static final String FLUID = "com.retromod.legacyapi.fabric.client.render.fluid.";
    private static final String RENDERER = "net/minecraft/client/renderer/block/FluidRenderer";
    private static final Map<Class<?>, String> HOST = new LinkedHashMap<>();
    // The old handlers, and the class holding the vertex helper they share.
    private static final List<String> HANDLERS = List.of(internal(FakeOldFluidHandlers.class), internal(FakeOldFluidHandlers.class) + "$TopFace",
            internal(FakeOldFluidHandlers.class) + "$FailsMidVertex", internal(FakeOldFluidHandlers.class) + "$CallsSuper");
    // Fabric API's hook in tesselate keeps its own name in the game.
    private static final String HOOK = internal(FakeFluidHook.class);

    static {
        HOST.put(FakeFace.class, "net/minecraft/core/Direction");
        HOST.put(FakeLayer.class, "net/minecraft/client/renderer/chunk/ChunkSectionLayer");
        HOST.put(FakeVec3c.class, "org/joml/Vector3fc");
        HOST.put(FakeVec3.class, "org/joml/Vector3f");
        HOST.put(FakeUv.class, "net/minecraft/client/model/geom/builders/UVPair");
        HOST.put(FakeQuad.class, "net/minecraft/client/resources/model/geometry/BakedQuad");
        HOST.put(FakeQuad.MaterialInfo.class, "net/minecraft/client/resources/model/geometry/BakedQuad$MaterialInfo");
        HOST.put(FakePos.class, "net/minecraft/core/BlockPos");
        HOST.put(FakeConsumer.class, "com/mojang/blaze3d/vertex/VertexConsumer");
        HOST.put(FakeHandler.class, "net/fabricmc/fabric/api/client/render/fluid/v1/FluidRenderHandler");
        HOST.put(FakeBlockAndTintGetter.class, "net/minecraft/client/renderer/block/BlockAndTintGetter");
        HOST.put(FakeBlockState.class, "net/minecraft/world/level/block/state/BlockState");
        HOST.put(FakeFluidState.class, "net/minecraft/world/level/material/FluidState");
        HOST.put(FakeSprite.class, "net/minecraft/client/renderer/texture/TextureAtlasSprite");
    }

    @Test
    @DisplayName("On 26.4 an old handler's own draw reaches the output as whole quads, relative to the block's corner, at full shade")
    void ownDrawBecomesWholeQuads() throws Exception {
        Game game = new Game(FakeRenderer264.class);
        List<Object[]> puts = new ArrayList<>();
        renderFluid(game, game.handler("TopFace"), game.output(puts, null));

        assertEquals(1, puts.size(), "one face, one quad");
        Object[] put = puts.get(0);
        assertEquals("TRANSLUCENT", String.valueOf(put[0]), "old fluids drew into the translucent layer");
        assertEquals(List.of(1f, 2f, 13f), List.of(put[1], put[2], put[3]), "the block's corner in its section");
        Object quad = put[4];
        assertEquals(List.of(List.of(0f, 0.5f, 0f), List.of(0f, 0.5f, 1f), List.of(1f, 0.5f, 1f), List.of(1f, 0.5f, 0f)), positions(quad));
        assertEquals(List.of(List.of(0.5f, 0.5f), List.of(0.5f, 0.6f), List.of(0.6f, 0.6f), List.of(0.6f, 0.5f)), uvs(quad));
        assertEquals("UP", String.valueOf(quad.getClass().getMethod("direction").invoke(quad)));
        assertEquals(0xFFC86432, put[5], "the old vertex color, shade included");
        assertEquals(255, put[6], "the old color carries its shade, so 26.4's own stays at full");
        assertEquals(240 | 160 << 16, put[7], "the old vertex light, packed");
    }

    @Test
    @DisplayName("On 26.4 an old handler that fails partway puts none of its quads, and the host's own geometry draws instead")
    void failedOwnDrawLeavesOnlyTheHostQuads() throws Exception {
        Game game = new Game(FakeRenderer264.class);
        Object handler = game.handler("FailsMidVertex");
        for (int frame = 0; frame < 2; frame++) {
            List<Object[]> puts = new ArrayList<>();
            renderFluid(game, handler, game.output(puts, null));
            assertEquals(1, puts.size(), "only the host's quad, in frame " + frame);
            assertEquals(List.of(FakeRenderer264.COLOR, FakeRenderer264.SHADE, FakeRenderer264.LIGHT),
                    List.of(puts.get(0)[5], puts.get(0)[6], puts.get(0)[7]), "the host's quad passes as the host made it");
            assertEquals(0.875f, positions(puts.get(0)[4]).get(0).get(1));
        }
    }

    @Test
    @DisplayName("On 26.4 an old handler's super.renderFluid gets the host's quads as old vertices, the shade multiplied into the color")
    void hostQuadsReachAnOldConsumer() throws Exception {
        Game game = new Game(FakeRenderer264.class);
        List<String> written = new ArrayList<>();
        renderDefault(game, game.consumer(written));

        assertEquals(List.of(
                "addVertex 1.0 2.875 13.0", "setColor " + 0xFF325EB6, "setUv 0.0 0.0", "setUv2 240 160", "setNormal 0.0 1.0 0.0",
                "addVertex 1.0 2.875 14.0", "setColor " + 0xFF325EB6, "setUv 0.0 0.1", "setUv2 240 160", "setNormal 0.0 1.0 0.0",
                "addVertex 2.0 2.875 14.0", "setColor " + 0xFF325EB6, "setUv 0.1 0.1", "setUv2 240 160", "setNormal 0.0 1.0 0.0",
                "addVertex 2.0 2.875 13.0", "setColor " + 0xFF325EB6, "setUv 0.1 0.0", "setUv2 240 160", "setNormal 0.0 1.0 0.0"),
                written);
    }

    @Test
    @DisplayName("On 26.4 a host quad drawn with a stand-in sprite takes the handler's own sprite, and a quad outside every stand-in is kept")
    void quadsMoveToTheOwnSprite() throws Exception {
        Game game = new Game(FakeRenderer264.class);
        Object[] standIn = game.sprites(new float[]{0, 0.1f, 0, 0.1f});
        Object[] own = game.sprites(new float[]{0.5f, 0.6f, 0.5f, 0.6f});
        Method swap = game.method("LegacyFluidOutputs", "swapSprites");

        Object moved = swap.invoke(null, game.quad(0, 0.1f), standIn, own);
        assertEquals(List.of(List.of(0.5f, 0.5f), List.of(0.5f, 0.6f), List.of(0.6f, 0.6f), List.of(0.6f, 0.5f)), uvs(moved));
        assertEquals(List.of(0f, 0.875f, 0f), positions(moved).get(0), "positions stay");

        Object outside = game.quad(0.8f, 0.9f);
        assertSame(outside, swap.invoke(null, outside, standIn, own));
    }

    @Test
    @DisplayName("Up to 26.3 an old handler's own draw still goes to the translucent layer's vertex builder, unchanged")
    void olderHostsKeepTheirBuilders() throws Exception {
        Game game = new Game(FakeRenderer263.class);
        List<Object[]> builders = new ArrayList<>();
        List<String> written = new ArrayList<>();
        renderFluid(game, game.handler("TopFace"), game.output(builders, game.consumer(written)));

        assertEquals(1, builders.size());
        assertEquals("TRANSLUCENT", String.valueOf(builders.get(0)[0]));
        assertEquals(List.of("addVertex 1.0 2.5 13.0", "addVertex 1.0 2.5 14.0", "addVertex 2.0 2.5 14.0", "addVertex 2.0 2.5 13.0"),
                written.stream().filter(line -> line.startsWith("addVertex")).toList(), "section coordinates, as before");
    }

    @Test
    @DisplayName("Up to 26.3 an old handler's super.renderFluid still draws the host's vertices into its consumer")
    void olderHostsDrawIntoTheOldConsumer() throws Exception {
        Game game = new Game(FakeRenderer263.class);
        List<String> written = new ArrayList<>();
        renderDefault(game, game.consumer(written));
        assertEquals(4, written.stream().filter(line -> line.startsWith("addVertex")).count());
    }

    @Test
    @DisplayName("On 26.4 an old handler that calls super.renderFluid gets the host's quad once, then its own, and the draw ends")
    void superCallDrawsTheHostQuadOnce() throws Exception {
        Game game = new Game(FakeRenderer264.class);
        List<Object[]> puts = new ArrayList<>();
        renderFluid(game, game.handler("CallsSuper"), game.output(puts, null));

        assertEquals(2, puts.size(), "the host's quad, then the handler's own top face");
        assertEquals(List.of(0f, 0.875f, 0f), positions(puts.get(0)[4]).get(0), "the host's quad, relative to the block's corner");
        assertEquals(0xFF325EB6, puts.get(0)[5], "the host's color with its shade, as the old consumer received it");
        assertEquals(List.of(0f, 0.5f, 0f), positions(puts.get(1)[4]).get(0), "the handler's own face");
    }

    @Test
    @DisplayName("Up to 26.3 an old handler that calls super.renderFluid gets the host's vertices once, then its own, and the draw ends")
    void olderHostsDrawTheSuperCallOnce() throws Exception {
        Game game = new Game(FakeRenderer263.class);
        List<Object[]> builders = new ArrayList<>();
        List<String> written = new ArrayList<>();
        renderFluid(game, game.handler("CallsSuper"), game.output(builders, game.consumer(written)));

        assertEquals(1, builders.size(), "only the old draw asks the section for a builder");
        assertEquals(List.of("addVertex 0.0 1.0 0.0", "addVertex 1.0 1.0 0.0", "addVertex 2.0 1.0 0.0", "addVertex 3.0 1.0 0.0",
                "addVertex 1.0 2.5 13.0", "addVertex 1.0 2.5 14.0", "addVertex 2.0 2.5 14.0", "addVertex 2.0 2.5 13.0"),
                written.stream().filter(line -> line.startsWith("addVertex")).toList(), "the host's face, then the handler's");
    }

    // ---- Calls into the rebuilt classes ----

    // A section build's tesselate, which Fabric API's hook hands to the fluid's registered handler: the rebuilt renderer.
    private static void renderFluid(Game game, Object handler, Object output) throws Exception {
        game.register(handler);
        game.tesselate(output);
    }

    // LegacyFluidRenderer.renderDefault inside a draw in progress, as an old handler's super.renderFluid reaches it. The
    // rebuilt renderer is the fluid's registered handler, so a host draw that came back to it would never end.
    private static void renderDefault(Game game, Object consumer) throws Exception {
        game.register(new Object());
        Class<?> renderer = game.type("LegacyFluidRenderer");
        Field current = renderer.getDeclaredField("CURRENT");
        current.setAccessible(true);
        ThreadLocal<Object> draw = cast(current.get(null));
        draw.set(game.renderer());
        try {
            for (Method method : renderer.getDeclaredMethods()) {
                if (method.getName().equals("renderDefault")) {
                    method.setAccessible(true);
                    method.invoke(null, new Object(), game.pos(17, 66, -3), null, consumer, null, null);
                    return;
                }
            }
            throw new AssertionError("LegacyFluidRenderer has no renderDefault");
        } finally {
            draw.remove();
        }
    }

    @SuppressWarnings("unchecked")
    private static ThreadLocal<Object> cast(Object value) {
        return (ThreadLocal<Object>) value;
    }

    private static List<List<Float>> positions(Object quad) throws Exception {
        List<List<Float>> positions = new ArrayList<>();
        for (int vertex = 0; vertex < 4; vertex++) {
            Object position = quad.getClass().getMethod("position", int.class).invoke(quad, vertex);
            Class<?> type = position.getClass();
            positions.add(List.of((Float) type.getMethod("x").invoke(position), (Float) type.getMethod("y").invoke(position),
                    (Float) type.getMethod("z").invoke(position)));
        }
        return positions;
    }

    private static List<List<Float>> uvs(Object quad) throws Exception {
        List<List<Float>> uvs = new ArrayList<>();
        for (int vertex = 0; vertex < 4; vertex++) {
            long packed = (long) quad.getClass().getMethod("packedUV", int.class).invoke(quad, vertex);
            uvs.add(List.of(round(FakeUv.unpackU(packed)), round(FakeUv.unpackV(packed))));
        }
        return uvs;
    }

    // Texture coordinates moved between sprites pick up float noise; two places are what the test means.
    private static float round(float value) {
        return Math.round(value * 100) / 100f;
    }

    /** A game class loader holding the fake host of one shape and Retromod's rebuilt classes. */
    private static final class Game {
        private final ClassLoader loader;

        Game(Class<?> rendererFake) throws IOException {
            Map<Class<?>, String> host = new LinkedHashMap<>(HOST);
            host.put(rendererFake, RENDERER);
            host.put(nested(rendererFake, "Output"), RENDERER + "$Output");
            Map<String, String> rename = new HashMap<>();
            host.forEach((fake, name) -> rename.put(internal(fake), name));
            // FakeHandler names the 26.4 renderer; whichever shape loads is the host's FluidRenderer, so both names map to it.
            for (Class<?> shape : List.of(FakeRenderer263.class, FakeRenderer264.class)) {
                rename.put(internal(shape), RENDERER);
                rename.put(internal(nested(shape, "Output")), RENDERER + "$Output");
            }
            // A translated super.renderFluid calls Retromod's helper, which loads from the rebuilt classes.
            rename.put(internal(FakeSuperRender.class), FLUID.replace('.', '/') + "LegacyFluidRenders");
            SimpleRemapper remapper = new SimpleRemapper(rename);
            Map<String, byte[]> classes = new HashMap<>();
            for (Map.Entry<Class<?>, String> fake : host.entrySet()) classes.put(fake.getValue(), remap(bytesOf(internal(fake.getKey())), remapper));
            for (String handler : HANDLERS) classes.put(handler, remap(bytesOf(handler), remapper));
            classes.put(HOOK, remap(bytesOf(HOOK), remapper));
            loader = new ClassLoader(ClassLoader.getPlatformClassLoader()) {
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

        Class<?> type(String simpleName) throws ClassNotFoundException {
            return loader.loadClass(FLUID + simpleName);
        }

        Method method(String type, String name) throws ClassNotFoundException {
            for (Method method : type(type).getDeclaredMethods()) {
                if (method.getName().equals(name)) {
                    method.setAccessible(true);
                    return method;
                }
            }
            throw new AssertionError(type + " has no " + name);
        }

        Object handler(String name) throws Exception {
            Constructor<?> constructor = loader.loadClass(FakeOldFluidHandlers.class.getName() + "$" + name).getDeclaredConstructor();
            constructor.setAccessible(true);
            return constructor.newInstance();
        }

        Object renderer() throws Exception {
            return loader.loadClass(RENDERER.replace('/', '.')).getConstructor().newInstance();
        }

        /** Registers the rebuilt renderer for {@code handler} as the fluid's handler, as LegacyFluidHandlerRegistry does. */
        void register(Object handler) throws Exception {
            Constructor<?> constructor = type("LegacyFluidRenderer").getDeclaredConstructor(Object.class);
            constructor.setAccessible(true);
            loader.loadClass(HOOK.replace('/', '.')).getMethod("register", Object.class).invoke(null, constructor.newInstance(handler));
        }

        /** The host's tesselate of the fluid at 17, 66, -3, as a section build calls it. */
        void tesselate(Object output) throws Exception {
            Object renderer = renderer();
            for (Method method : renderer.getClass().getMethods()) {
                if (!method.getName().equals("tesselate")) continue;
                try {
                    method.invoke(renderer, null, pos(17, 66, -3), output, null, null);
                } catch (InvocationTargetException thrown) {
                    if (thrown.getCause() instanceof Error error) throw error;
                    throw (Exception) thrown.getCause();
                }
                return;
            }
            throw new AssertionError("the fake renderer has no tesselate");
        }

        Object pos(int x, int y, int z) throws Exception {
            return loader.loadClass(HOST.get(FakePos.class).replace('/', '.')).getConstructor(int.class, int.class, int.class)
                    .newInstance(x, y, z);
        }

        /** The host's output: each put or getBuilder call is recorded, and getBuilder hands out {@code builder}. */
        Object output(List<Object[]> calls, Object builder) throws ClassNotFoundException {
            Class<?> output = loader.loadClass((RENDERER + "$Output").replace('/', '.'));
            return Proxy.newProxyInstance(loader, new Class<?>[]{output}, (self, method, args) -> {
                if (method.getDeclaringClass() == Object.class) return objectMethod(self, method, args);
                calls.add(args);
                return method.getName().equals("getBuilder") ? builder : null;
            });
        }

        /** An old consumer that writes each call as a line. */
        Object consumer(List<String> written) throws ClassNotFoundException {
            Class<?> consumer = loader.loadClass(HOST.get(FakeConsumer.class).replace('/', '.'));
            return Proxy.newProxyInstance(loader, new Class<?>[]{consumer}, (self, method, args) -> {
                if (method.getDeclaringClass() == Object.class) return objectMethod(self, method, args);
                StringBuilder line = new StringBuilder(method.getName());
                for (Object arg : args) line.append(' ').append(arg);
                written.add(line.toString());
                return self;
            });
        }

        Object[] sprites(float[] bounds) throws Exception {
            Class<?> sprite = loader.loadClass(HOST.get(FakeSprite.class).replace('/', '.'));
            Object[] sprites = (Object[]) Array.newInstance(sprite, 1);
            sprites[0] = sprite.getConstructor(float.class, float.class, float.class, float.class)
                    .newInstance(bounds[0], bounds[1], bounds[2], bounds[3]);
            return sprites;
        }

        /** The fake host's upward quad with texture coordinates spanning {@code low} to {@code high}. */
        Object quad(float low, float high) throws Exception {
            Class<?> vec = loader.loadClass("org.joml.Vector3f");
            Class<?> vecc = loader.loadClass("org.joml.Vector3fc");
            Class<?> uv = loader.loadClass(HOST.get(FakeUv.class).replace('/', '.'));
            Method pack = uv.getMethod("pack", float.class, float.class);
            Class<?> quad = loader.loadClass(HOST.get(FakeQuad.class).replace('/', '.'));
            Class<?> face = loader.loadClass(HOST.get(FakeFace.class).replace('/', '.'));
            Constructor<?> make = quad.getConstructor(vecc, vecc, vecc, vecc, long.class, long.class, long.class, long.class, face,
                    loader.loadClass(HOST.get(FakeQuad.MaterialInfo.class).replace('/', '.')));
            Constructor<?> vector = vec.getConstructor(float.class, float.class, float.class);
            Object up = face.getField("UP").get(null);
            return make.newInstance(vector.newInstance(0f, 0.875f, 0f), vector.newInstance(0f, 0.875f, 1f),
                    vector.newInstance(1f, 0.875f, 1f), vector.newInstance(1f, 0.875f, 0f), pack.invoke(null, low, low),
                    pack.invoke(null, low, high), pack.invoke(null, high, high), pack.invoke(null, high, low), up, null);
        }

        private static Object objectMethod(Object self, Method method, Object[] args) {
            return switch (method.getName()) {
                case "hashCode" -> System.identityHashCode(self);
                case "equals" -> self == args[0];
                default -> "fake host proxy";
            };
        }

        private static Class<?> nested(Class<?> outer, String name) {
            for (Class<?> inner : outer.getDeclaredClasses()) {
                if (inner.getSimpleName().equals(name)) return inner;
            }
            throw new AssertionError(outer + " has no " + name);
        }
    }

    private static String internal(Class<?> type) {
        return type.getName().replace('.', '/');
    }

    private static byte[] bytesOf(String internalName) throws IOException {
        try (InputStream in = LegacyFluidOutputsTest.class.getResourceAsStream("/" + internalName + ".class")) {
            if (in == null) throw new IOException("missing " + internalName);
            return in.readAllBytes();
        }
    }

    private static byte[] remap(byte[] bytes, SimpleRemapper remapper) {
        ClassWriter out = new ClassWriter(0);
        new ClassReader(bytes).accept(new ClassRemapper(out, remapper), 0);
        return out.toByteArray();
    }
}
