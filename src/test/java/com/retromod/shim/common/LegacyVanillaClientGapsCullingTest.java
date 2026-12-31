/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.tree.ClassNode;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/** The old culling flag reads a renderer's protected culling check on hosts whose Entity lost it, from a helper that is no renderer. */
class LegacyVanillaClientGapsCullingTest {

    private static final String GAPS = LegacyVanillaGapsBridge.CLIENT;
    private static final String RENDERERS = "net.minecraft.client.renderer.entity.";
    // The members the flag uses; the rest of the helper needs host classes this test does not stand in for.
    private static final Set<String> KEPT = Set.of("<clinit>", "<init>", "noCulling", "setNoCulling", "affectedByCulling", "findCullingCheck");

    // The shapes of a host whose Entity lost the flag: affectedByCulling is protected, and a renderer that never culls overrides it.
    private static final Map<String, String> HOST = Map.of(
            "net/minecraft/world/entity/Entity.java", "package net.minecraft.world.entity; public class Entity {}",
            "net/minecraft/client/renderer/entity/EntityRenderer.java", """
                    package net.minecraft.client.renderer.entity;
                    public abstract class EntityRenderer<T extends net.minecraft.world.entity.Entity, S> {
                        protected boolean affectedByCulling(T entity) { return true; }
                    }""",
            "net/minecraft/client/renderer/entity/LeashKnotRenderer.java", """
                    package net.minecraft.client.renderer.entity;
                    public class LeashKnotRenderer extends EntityRenderer<net.minecraft.world.entity.Entity, Object> {
                        @Override protected boolean affectedByCulling(net.minecraft.world.entity.Entity entity) { return false; }
                    }""",
            "net/minecraft/client/renderer/entity/PigRenderer.java", """
                    package net.minecraft.client.renderer.entity;
                    public class PigRenderer extends EntityRenderer<net.minecraft.world.entity.Entity, Object> {}""",
            "net/minecraft/client/renderer/entity/EntityRenderDispatcher.java", """
                    package net.minecraft.client.renderer.entity;
                    public class EntityRenderDispatcher {
                        public static EntityRenderer<?, ?> renderer;
                        @SuppressWarnings("unchecked")
                        public <T extends net.minecraft.world.entity.Entity> EntityRenderer<? super T, ?> getRenderer(T entity) {
                            return (EntityRenderer<? super T, ?>) renderer;
                        }
                    }""",
            "net/minecraft/client/Minecraft.java", """
                    package net.minecraft.client;
                    import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
                    public class Minecraft {
                        private static final Minecraft INSTANCE = new Minecraft();
                        private final EntityRenderDispatcher dispatcher = new EntityRenderDispatcher();
                        public static Minecraft getInstance() { return INSTANCE; }
                        public EntityRenderDispatcher getEntityRenderDispatcher() { return dispatcher; }
                    }""");

    @Test
    @DisplayName("a renderer's own culling check answers the old flag, and a mod's write of the flag is remembered")
    void theOldFlagReadsTheRenderersProtectedCheck(@TempDir Path dir) throws Exception {
        assertCullingFlagFollowsTheRenderer(dir, helper(GAPS));
    }

    @Test
    @DisplayName("a host without the culling check culls every entity, and the failed lookup is kept so it is not repeated per entity")
    void aMissingCheckIsLookedUpOnce(@TempDir Path dir) throws Exception {
        Map<String, String> host = new HashMap<>(HOST);
        host.put("net/minecraft/client/renderer/entity/EntityRenderer.java", """
                package net.minecraft.client.renderer.entity;
                public abstract class EntityRenderer<T extends net.minecraft.world.entity.Entity, S> {}""");
        host.put("net/minecraft/client/renderer/entity/LeashKnotRenderer.java", """
                package net.minecraft.client.renderer.entity;
                public class LeashKnotRenderer extends EntityRenderer<net.minecraft.world.entity.Entity, Object> {}""");
        Loader game = load(dir, host, helper(GAPS));
        Object entity = game.loadClass("net.minecraft.world.entity.Entity").getConstructor().newInstance();
        game.loadClass(RENDERERS + "EntityRenderDispatcher").getField("renderer")
                .set(null, game.loadClass(RENDERERS + "LeashKnotRenderer").getConstructor().newInstance());
        Class<?> gaps = game.loadClass(GAPS.replace('/', '.'));
        Field cached = gaps.getDeclaredField("cullingCheck");
        cached.setAccessible(true);
        assertNull(cached.get(null), "nothing is looked up before the first read");

        assertEquals(false, gaps.getMethod("noCulling", Object.class).invoke(null, entity), "with no check the entity is culled");
        Object remembered = cached.get(null);
        assertEquals(Optional.empty(), remembered, "the failed lookup is remembered");
        assertEquals(false, gaps.getMethod("noCulling", Object.class).invoke(null, entity));
        assertSame(remembered, cached.get(null), "a later read uses the remembered result instead of looking again");
    }

    /** Runs {@code helper}'s culling members over those stand-ins and checks each answer the old flag gave. */
    static void assertCullingFlagFollowsTheRenderer(Path dir, byte[] helper) throws Exception {
        Loader game = load(dir, HOST, helper);
        Object entity = game.loadClass("net.minecraft.world.entity.Entity").getConstructor().newInstance();
        Field renderer = game.loadClass(RENDERERS + "EntityRenderDispatcher").getField("renderer");
        Class<?> gaps = game.loadClass(GAPS.replace('/', '.'));
        Method noCulling = gaps.getMethod("noCulling", Object.class);

        renderer.set(null, game.loadClass(RENDERERS + "LeashKnotRenderer").getConstructor().newInstance());
        assertEquals(true, noCulling.invoke(null, entity), "a renderer that never culls reads as the old flag set");
        renderer.set(null, game.loadClass(RENDERERS + "PigRenderer").getConstructor().newInstance());
        assertEquals(false, noCulling.invoke(null, entity), "an ordinary renderer culls the entity");
        gaps.getMethod("setNoCulling", Object.class, boolean.class).invoke(null, entity, true);
        assertEquals(true, noCulling.invoke(null, entity), "a mod's own write of the flag is remembered");
    }

    // The stand-ins compiled, beside the helper cut down to the members the flag uses.
    private static Loader load(Path dir, Map<String, String> host, byte[] helper) throws Exception {
        Map<String, byte[]> classes = new HashMap<>(BridgeHarness.compile(dir, host));
        classes.put(GAPS, cutDown(helper));
        return new Loader(classes);
    }

    // Retromod's own compiled helper, from the test classpath.
    private static byte[] helper(String name) throws IOException {
        try (InputStream in = LegacyVanillaClientGapsCullingTest.class.getClassLoader().getResourceAsStream(name + ".class")) {
            assertNotNull(in, name + " is on the test classpath");
            return in.readAllBytes();
        }
    }

    // The helper with only the members the flag uses; the rest name host classes the stand-ins leave out.
    private static byte[] cutDown(byte[] helper) {
        ClassNode node = new ClassNode();
        new ClassReader(helper).accept(node, 0);
        node.methods.removeIf(method -> !KEPT.contains(method.name));
        ClassWriter writer = new ClassWriter(0);
        node.accept(writer);
        return writer.toByteArray();
    }

    /** The stand-ins and the helper, over the JDK alone, so the test's own classes never stand in for the game's. */
    private static final class Loader extends ClassLoader {
        private final Map<String, byte[]> classes;

        Loader(Map<String, byte[]> classes) {
            super(ClassLoader.getPlatformClassLoader());
            this.classes = classes;
        }

        @Override
        protected Class<?> findClass(String name) throws ClassNotFoundException {
            byte[] bytes = classes.get(name.replace('.', '/'));
            if (bytes == null) throw new ClassNotFoundException(name);
            return defineClass(name, bytes, 0, bytes.length);
        }
    }
}
