/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26;

import com.retromod.testsupport.fakemc.render264.FakeCollector;
import com.retromod.testsupport.fakemc.render264.FakeDisplayContext;
import com.retromod.testsupport.fakemc.render264.FakeFluid;
import com.retromod.testsupport.fakemc.render264.FakeFluidHandler;
import com.retromod.testsupport.fakemc.render264.FakeFluidModel;
import com.retromod.testsupport.fakemc.render264.FakeFluidRegistry;
import com.retromod.testsupport.fakemc.render264.FakeFoilType;
import com.retromod.testsupport.fakemc.render264.FakeItemQuads;
import com.retromod.testsupport.fakemc.render264.FakeMesh;
import com.retromod.testsupport.fakemc.render264.FakeMeshView;
import com.retromod.testsupport.fakemc.render264.FakeMeshes;
import com.retromod.testsupport.fakemc.render264.FakeMutableMesh;
import com.retromod.testsupport.fakemc.render264.FakePoseStack;
import com.retromod.testsupport.fakemc.render264.FakeQuadEmitter;
import com.retromod.testsupport.fakemc.render264.FakeQuadView;
import com.retromod.testsupport.fakemc.render264.FakeRenderer;
import com.retromod.testsupport.fakemc.render264.FakeVertexOut;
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
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Batch D7's helpers, run against stand-ins for 26.4: what each removed or retyped call becomes on the host. */
class Renderer264CallsTest {

    private static final Path LEGACY = Path.of("target", "legacyapi-classes");
    private static final String CALLS = "com.retromod.legacyapi.fabric.client.renderer.LegacyRenderer264Calls";
    private static final String REGISTRY = "com.retromod.legacyapi.fabric.client.render.fluid.LegacyFluidRenderingRegistry264";
    private static final String FIXTURES = FakeMeshes.class.getName();
    private static final String MESH = "net/fabricmc/fabric/api/client/renderer/v1/mesh/";
    private static final Map<Class<?>, String> HOST = new LinkedHashMap<>();

    static {
        HOST.put(FakePoseStack.class, "com/mojang/blaze3d/vertex/PoseStack");
        HOST.put(FakePoseStack.Pose.class, "com/mojang/blaze3d/vertex/PoseStack$Pose");
        HOST.put(FakeVertexOut.class, "com/mojang/blaze3d/vertex/VertexConsumer");
        HOST.put(FakeQuadView.class, MESH + "QuadView");
        HOST.put(FakeQuadEmitter.class, MESH + "QuadEmitter");
        HOST.put(FakeMeshView.class, MESH + "MeshView");
        HOST.put(FakeMesh.class, MESH + "Mesh");
        HOST.put(FakeMutableMesh.class, MESH + "MutableMesh");
        HOST.put(FakeRenderer.class, "net/fabricmc/fabric/api/client/renderer/v1/Renderer");
        HOST.put(FakeCollector.class, "net/fabricmc/fabric/api/client/renderer/v1/render/FabricOrderedSubmitNodeCollector");
        HOST.put(FakeDisplayContext.class, "net/minecraft/world/item/ItemDisplayContext");
        HOST.put(FakeItemQuads.class, "net/minecraft/client/resources/model/geometry/ItemQuads");
        HOST.put(FakeFoilType.class, "net/minecraft/client/renderer/item/ItemStackRenderState$FoilType");
        HOST.put(FakeFluid.class, "net/minecraft/world/level/material/Fluid");
        HOST.put(FakeFluidModel.class, "net/minecraft/client/renderer/block/FluidModel");
        HOST.put(FakeFluidModel.Unbaked.class, "net/minecraft/client/renderer/block/FluidModel$Unbaked");
        HOST.put(FakeFluidHandler.class, "net/fabricmc/fabric/api/client/render/fluid/v1/FluidRenderHandler");
        HOST.put(FakeFluidRegistry.class, "net/fabricmc/fabric/api/client/render/fluid/v1/FluidRenderingRegistry");
    }

    private ClassLoader game;

    @BeforeEach
    void loadGame() throws IOException {
        Map<String, String> rename = new HashMap<>();
        HOST.forEach((fake, name) -> rename.put(internal(fake), name));
        SimpleRemapper remapper = new SimpleRemapper(rename);
        Map<String, byte[]> classes = new HashMap<>();
        for (Map.Entry<Class<?>, String> fake : HOST.entrySet()) classes.put(fake.getValue(), remap(bytesOf(fake.getKey()), remapper));
        // The fixtures keep their own names and implement the host types.
        classes.put(internal(FakeMeshes.class), remap(bytesOf(FakeMeshes.class), remapper));
        for (Class<?> fixture : FakeMeshes.class.getDeclaredClasses()) classes.put(internal(fixture), remap(bytesOf(fixture), remapper));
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
    @DisplayName("QuadView.buffer(int, VertexConsumer) writes through the form with a pose, given a fresh identity pose")
    void bufferTakesAnIdentityPose() throws Exception {
        Object quad = fixture("Quad");
        Object out = fixture("Out");
        call(CALLS, "buffer", 3, quad, 7, out);

        assertEquals(7, read(quad, "overlay"), "the overlay passes on");
        assertSame(out, read(quad, "consumer"), "the consumer passes on");
        Object pose = read(quad, "pose");
        assertEquals(0, read(pose, "depth"), "the last pose of a new stack, which is the identity");
    }

    @Test
    @DisplayName("submitItem with a mutable mesh view hands 26.4 an immutable copy with the same quads, and the other arguments as given")
    void mutableViewIsCopiedIntoAMesh() throws Exception {
        Object collector = fixture("Collector");
        Object poseStack = game.loadClass("com.mojang.blaze3d.vertex.PoseStack").getConstructor().newInstance();
        int[] tints = {0xFF0000};
        Object view = fixture("Mutable", List.of("north", "up"));
        submitItem(collector, poseStack, 15, tints, view);

        Object mesh = read(collector, "mesh");
        assertNotSame(view, mesh, "a mutable view is not passed as the mesh");
        assertTrue(game.loadClass(MESH.replace('/', '.') + "Mesh").isInstance(mesh), "26.4 takes an immutable mesh");
        assertEquals(List.of("north", "up"), read(mesh, "quads"), "the copy holds the view's quads, in order");
        assertEquals(1, read(game.loadClass(FIXTURES).getField("RENDERER").get(null), "made"), "one mutable mesh from the renderer");
        assertSame(poseStack, read(collector, "poseStack"));
        assertEquals(15, read(collector, "light"));
        assertSame(tints, read(collector, "tintLayers"));
    }

    @Test
    @DisplayName("submitItem passes a view that is already a mesh unchanged, and no mesh as none")
    void meshPassesUnchanged() throws Exception {
        Object collector = fixture("Collector");
        Object mesh = fixture("Immutable", List.of("down"));
        submitItem(collector, null, 0, null, mesh);
        assertSame(mesh, read(collector, "mesh"));

        submitItem(collector, null, 0, null, null);
        assertNull(read(collector, "mesh"));
        assertEquals(2, read(collector, "calls"));
        assertEquals(0, read(game.loadClass(FIXTURES).getField("RENDERER").get(null), "made"), "nothing is copied");
    }

    @Test
    @DisplayName("The still and flowing register forms register each fluid with the same model, and the same handler when given")
    void pairRegisterRegistersBothFluids() throws Exception {
        Class<?> fluid = game.loadClass("net.minecraft.world.level.material.Fluid");
        Object still = fluid.getConstructor(String.class).newInstance("still");
        Object flowing = fluid.getConstructor(String.class).newInstance("flowing");
        Object model = game.loadClass("net.minecraft.client.renderer.block.FluidModel$Unbaked").getConstructor(String.class)
                .newInstance("model");

        call(REGISTRY, "register", 3, still, flowing, model);
        call(REGISTRY, "register", 4, still, flowing, model, fixture("Handler"));

        Object calls = game.loadClass("net.fabricmc.fabric.api.client.render.fluid.v1.FluidRenderingRegistry").getField("CALLS").get(null);
        assertEquals(List.of("still model", "flowing model", "still model handler", "flowing model handler"), calls);
    }

    // ---- calls into the game ----

    private void submitItem(Object collector, Object poseStack, int light, int[] tints, Object mesh) throws Exception {
        call(CALLS, "submitItem", 10, collector, poseStack, null, light, 0, -1, tints, null, mesh, null);
    }

    private Object call(String type, String name, int parameters, Object... args) throws Exception {
        for (Method method : game.loadClass(type).getMethods()) {
            if (method.getName().equals(name) && method.getParameterCount() == parameters) return method.invoke(null, args);
        }
        throw new AssertionError(type + " has no " + name + " with " + parameters + " parameters");
    }

    private Object fixture(String name, Object... args) throws Exception {
        Class<?> type = game.loadClass(FIXTURES + "$" + name);
        return args.length == 0 ? type.getConstructor().newInstance() : type.getConstructor(List.class).newInstance(args);
    }

    private static Object read(Object target, String field) throws Exception {
        return target.getClass().getField(field).get(target);
    }

    private static String internal(Class<?> type) {
        return type.getName().replace('.', '/');
    }

    private static byte[] bytesOf(Class<?> type) throws IOException {
        try (InputStream in = Renderer264CallsTest.class.getResourceAsStream("/" + internal(type) + ".class")) {
            if (in == null) throw new IOException("missing " + internal(type));
            return in.readAllBytes();
        }
    }

    private static byte[] remap(byte[] bytes, SimpleRemapper remapper) {
        ClassWriter out = new ClassWriter(0);
        new ClassReader(bytes).accept(new ClassRemapper(out, remapper), 0);
        return out.toByteArray();
    }
}
