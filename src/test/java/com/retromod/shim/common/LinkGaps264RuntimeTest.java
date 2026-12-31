/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletionException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The rebuilt GL texture, texture reload and particle helpers behave on 26.4-shaped stand-ins as 26.3's classes did for the mods that use them. */
class LinkGaps264RuntimeTest {

    private static final String REBUILT_TEXTURE = "com/retromod/legacyapi/minecraft/client/renderer/texture/";
    private static final String TEXTURES = "com.retromod.legacyapi.minecraft.client.renderer.texture.LegacyGlTextures";
    private static final String PENDING = "com.retromod.legacyapi.minecraft.client.renderer.texture.LegacyPendingReload";
    private static final String PARTICLES = "com.retromod.legacyapi.minecraft.client.particle.LegacyParticleResources";
    private static final String[] REBUILT = {
        "com/retromod/legacyapi/minecraft/client/renderer/texture/LegacyGlTexture",
        "com/retromod/legacyapi/minecraft/client/renderer/texture/LegacyGlTexture$HostView",
        "com/retromod/legacyapi/minecraft/client/renderer/texture/LegacyGlTextures",
        "com/retromod/legacyapi/minecraft/client/renderer/texture/LegacyPendingReload",
        "com/retromod/legacyapi/minecraft/client/particle/LegacyParticleResources",
        "com/retromod/legacyapi/minecraft/client/particle/LegacyParticleResources$SpriteSetsById",
        "com/retromod/legacyapi/minecraft/client/particle/LegacyParticleResources$ProvidersById",
    };

    // 26.4-shaped stand-ins: a GL backend whose texture and device are package-private, and particle resources whose
    // providers and sprite sets sit in private fields and whose sprite registration interface is package-private.
    private static final Map<String, String> SOURCES = Map.ofEntries(
            Map.entry("com/mojang/renderpearl/util/UncheckedAutoCloseable.java", """
                    package com.mojang.renderpearl.util;
                    public interface UncheckedAutoCloseable extends AutoCloseable { @Override void close(); }"""),
            Map.entry("com/mojang/renderpearl/api/GpuFormat.java", """
                    package com.mojang.renderpearl.api;
                    public enum GpuFormat { RGBA8_UNORM }"""),
            Map.entry("com/mojang/renderpearl/api/textures/GpuTexture.java", """
                    package com.mojang.renderpearl.api.textures;
                    public interface GpuTexture extends com.mojang.renderpearl.util.UncheckedAutoCloseable {
                        com.mojang.renderpearl.api.GpuFormat getFormat(); int getWidth(int mip); int getHeight(int mip);
                        int getDepthOrLayers(); int getMipLevels(); int usage(); String getLabel(); boolean isClosed();
                    }"""),
            Map.entry("com/mojang/renderpearl/api/textures/GpuTextureView.java", """
                    package com.mojang.renderpearl.api.textures;
                    public interface GpuTextureView extends com.mojang.renderpearl.util.UncheckedAutoCloseable { GpuTexture texture(); }"""),
            Map.entry("com/mojang/renderpearl/api/device/GpuDevice.java", """
                    package com.mojang.renderpearl.api.device;
                    import com.mojang.renderpearl.api.textures.*;
                    public interface GpuDevice {
                        GpuTextureView createTextureView(GpuTexture texture);
                        GpuTextureView createTextureView(GpuTexture texture, int base, int mips);
                    }"""),
            Map.entry("com/mojang/renderpearl/backend/common/BaseGpuTexture.java", """
                    package com.mojang.renderpearl.backend.common;
                    import com.mojang.renderpearl.api.GpuFormat;
                    public abstract class BaseGpuTexture implements com.mojang.renderpearl.api.textures.GpuTexture {
                        private final int usage, width, height, depth, mips; private final String label; private final GpuFormat format;
                        public BaseGpuTexture(int usage, String label, GpuFormat format, int width, int height, int depth, int mips) {
                            this.usage = usage; this.label = label; this.format = format; this.width = width; this.height = height;
                            this.depth = depth; this.mips = mips;
                        }
                        public int getWidth(int mip) { return width >> mip; }
                        public int getHeight(int mip) { return height >> mip; }
                        public int getDepthOrLayers() { return depth; }
                        public int getMipLevels() { return mips; }
                        public GpuFormat getFormat() { return format; }
                        public int usage() { return usage; }
                        public String getLabel() { return label; }
                    }"""),
            Map.entry("com/mojang/renderpearl/backend/opengl/FrameBufferAttachment.java", """
                    package com.mojang.renderpearl.backend.opengl;
                    public interface FrameBufferAttachment { int glId(); }"""),
            Map.entry("com/mojang/renderpearl/backend/opengl/FrameBufferCache.java", """
                    package com.mojang.renderpearl.backend.opengl;
                    public class FrameBufferCache { public FrameBufferCache(Object stateManager) {} }"""),
            Map.entry("com/mojang/renderpearl/backend/opengl/GlDevice.java", """
                    package com.mojang.renderpearl.backend.opengl;
                    class GlDevice {
                        final FrameBufferCache cache = new FrameBufferCache(null);
                        public FrameBufferCache frameBufferCache() { return cache; }
                    }"""),
            Map.entry("com/mojang/renderpearl/backend/opengl/GlTexture.java", """
                    package com.mojang.renderpearl.backend.opengl;
                    import com.mojang.renderpearl.api.GpuFormat;
                    class GlTexture extends com.mojang.renderpearl.backend.common.BaseGpuTexture implements FrameBufferAttachment {
                        final GlDevice device; final int id; final FrameBufferCache cache; boolean closed;
                        protected GlTexture(GlDevice device, int usage, String label, GpuFormat format, int width, int height, int depth,
                                int mips, int id, FrameBufferCache cache) {
                            super(usage, label, format, width, height, depth, mips);
                            this.device = device; this.id = id; this.cache = cache;
                        }
                        public int glId() { return id; }
                        public boolean isClosed() { return closed; }
                        public void close() { closed = true; }
                    }"""),
            // The test's only way in to the package-private backend, as the game's own code has.
            Map.entry("com/mojang/renderpearl/backend/opengl/TestBackend.java", """
                    package com.mojang.renderpearl.backend.opengl;
                    public final class TestBackend {
                        public static Object device() { return new GlDevice(); }
                        public static Object texture(Object device, int id) {
                            return new GlTexture((GlDevice) device, 4, "game", com.mojang.renderpearl.api.GpuFormat.RGBA8_UNORM, 16, 16, 1, 1,
                                    id, null);
                        }
                        public static Object deviceOf(Object texture) { return ((GlTexture) texture).device; }
                        public static Object cacheOf(Object texture) { return ((GlTexture) texture).cache; }
                        public static Object cacheOfDevice(Object device) { return ((GlDevice) device).cache; }
                    }"""),
            // 26.4's front-end device keeps the backend in a private field.
            Map.entry("com/mojang/renderpearl/frontend/FrontendGpuDevice.java", """
                    package com.mojang.renderpearl.frontend;
                    import com.mojang.renderpearl.api.textures.*;
                    public class FrontendGpuDevice implements com.mojang.renderpearl.api.device.GpuDevice {
                        private final Object backend;
                        public FrontendGpuDevice(Object backend) { this.backend = backend; }
                        public GpuTextureView createTextureView(GpuTexture texture) { return new View(texture); }
                        public GpuTextureView createTextureView(GpuTexture texture, int base, int mips) { return new View(texture); }
                        public record View(GpuTexture texture) implements GpuTextureView { public void close() {} }
                    }"""),
            Map.entry("com/mojang/blaze3d/systems/RenderSystem.java", """
                    package com.mojang.blaze3d.systems;
                    public final class RenderSystem {
                        public static com.mojang.renderpearl.api.device.GpuDevice device;
                        public static com.mojang.renderpearl.api.device.GpuDevice tryGetDevice() { return device; }
                    }"""),
            Map.entry("org/lwjgl/opengl/GL11.java", """
                    package org.lwjgl.opengl;
                    public final class GL11 {
                        public static final java.util.List<Integer> DELETED = new java.util.ArrayList<>();
                        public static void glDeleteTextures(int id) { DELETED.add(id); }
                    }"""),
            // A mod's wrapper over a GL id it made itself, as FancyMenu's video frames are.
            Map.entry("mod/Frame.java", """
                    package mod;
                    public class Frame extends com.retromod.legacyapi.minecraft.client.renderer.texture.LegacyGlTexture {
                        public Frame(int id, int width, int height) {
                            super(7, "frame", com.mojang.renderpearl.api.GpuFormat.RGBA8_UNORM, width, height, 1, 1, id, null);
                        }
                    }"""),
            // 26.3's texture loading as the rebuilt pending reload calls it: a reloadable texture stand-in reading a resource.
            Map.entry("net/minecraft/client/renderer/texture/TextureContents.java", """
                    package net.minecraft.client.renderer.texture;
                    public record TextureContents(String name) {
                        public static TextureContents createMissing() { return new TextureContents("missing"); }
                    }"""),
            Map.entry("net/minecraft/server/packs/resources/ResourceManager.java", """
                    package net.minecraft.server.packs.resources;
                    public interface ResourceManager {}"""),
            Map.entry("com/retromod/legacyapi/minecraft/client/renderer/texture/LegacyReloadableTexture.java", """
                    package com.retromod.legacyapi.minecraft.client.renderer.texture;
                    public abstract class LegacyReloadableTexture {
                        public abstract net.minecraft.client.renderer.texture.TextureContents loadContents(
                                net.minecraft.server.packs.resources.ResourceManager manager) throws java.io.IOException;
                    }"""),
            Map.entry("mod/Skin.java", """
                    package mod;
                    public class Skin extends com.retromod.legacyapi.minecraft.client.renderer.texture.LegacyReloadableTexture {
                        private final java.io.IOException failure;
                        public Skin(java.io.IOException failure) { this.failure = failure; }
                        public net.minecraft.client.renderer.texture.TextureContents loadContents(
                                net.minecraft.server.packs.resources.ResourceManager manager) throws java.io.IOException {
                            if (failure != null) throw failure;
                            return new net.minecraft.client.renderer.texture.TextureContents("skin");
                        }
                    }"""),
            Map.entry("net/minecraft/resources/Identifier.java", """
                    package net.minecraft.resources;
                    public record Identifier(String path) {}"""),
            Map.entry("net/minecraft/resources/ResourceKey.java", """
                    package net.minecraft.resources;
                    public record ResourceKey<T>(Object registry, Identifier identifier) {
                        public static <T> ResourceKey<T> create(ResourceKey<? extends net.minecraft.core.Registry<T>> registry, Identifier id) {
                            return new ResourceKey<>(registry, id);
                        }
                    }"""),
            Map.entry("net/minecraft/core/Registry.java", """
                    package net.minecraft.core;
                    public interface Registry<T> {
                        net.minecraft.resources.Identifier getKey(T value); int getId(T value); T byId(int id);
                    }"""),
            Map.entry("net/minecraft/core/particles/ParticleOptions.java", """
                    package net.minecraft.core.particles;
                    public interface ParticleOptions {}"""),
            Map.entry("net/minecraft/core/particles/ParticleType.java", """
                    package net.minecraft.core.particles;
                    public record ParticleType<T extends ParticleOptions>(String name) {}"""),
            Map.entry("net/minecraft/core/registries/BuiltInRegistries.java", """
                    package net.minecraft.core.registries;
                    import net.minecraft.core.particles.ParticleType;
                    import net.minecraft.resources.Identifier;
                    public class BuiltInRegistries {
                        public static final java.util.List<ParticleType<?>> TYPES = new java.util.ArrayList<>();
                        public static final net.minecraft.core.Registry<ParticleType<?>> PARTICLE_TYPE = new net.minecraft.core.Registry<>() {
                            public Identifier getKey(ParticleType<?> type) { return new Identifier(type.name()); }
                            public int getId(ParticleType<?> type) { return TYPES.indexOf(type); }
                            public ParticleType<?> byId(int id) { return id >= 0 && id < TYPES.size() ? TYPES.get(id) : null; }
                        };
                    }"""),
            Map.entry("net/minecraft/client/core/registries/ClientRegistries.java", """
                    package net.minecraft.client.core.registries;
                    public class ClientRegistries {
                        public static final net.minecraft.resources.ResourceKey<Object> PARTICLE_PROVIDER =
                                new net.minecraft.resources.ResourceKey<>("root", new net.minecraft.resources.Identifier("particle_provider"));
                    }"""),
            Map.entry("net/minecraft/client/particle/ParticleProvider.java", """
                    package net.minecraft.client.particle;
                    public interface ParticleProvider<T extends net.minecraft.core.particles.ParticleOptions> {}"""),
            Map.entry("net/minecraft/client/particle/SpriteSet.java", """
                    package net.minecraft.client.particle;
                    public interface SpriteSet {}"""),
            Map.entry("net/minecraft/client/particle/ParticleResources.java", """
                    package net.minecraft.client.particle;
                    import java.util.*;
                    public class ParticleResources {
                        private static final Map<Object, MutableSpriteSet> SPRITE_SETS = new HashMap<>();
                        private final Map<Object, ParticleProvider<?>> providers = new HashMap<>();
                        public ParticleProvider<?> getProvider(Object type) { return providers.get(type); }
                        public static Map<Object, ?> spriteSetsForTest() { return SPRITE_SETS; }
                        interface SpriteParticleRegistration<T extends net.minecraft.core.particles.ParticleOptions> {
                            ParticleProvider<T> create(SpriteSet sprites);
                        }
                        private static final class MutableSpriteSet implements SpriteSet { private MutableSpriteSet() {} }
                    }"""),
            Map.entry("it/unimi/dsi/fastutil/ints/Int2ObjectMap.java", """
                    package it.unimi.dsi.fastutil.ints;
                    public interface Int2ObjectMap<V> { V get(int key); V put(int key, V value); V remove(int key); }"""),
            Map.entry("it/unimi/dsi/fastutil/ints/Int2ObjectOpenHashMap.java", """
                    package it.unimi.dsi.fastutil.ints;
                    public class Int2ObjectOpenHashMap<V> implements Int2ObjectMap<V> {
                        public V get(int key) { return null; } public V put(int key, V value) { return null; }
                        public V remove(int key) { return null; } public boolean containsKey(int key) { return false; }
                    }"""),
            // A provider made from a sprite set, as a mod's SpriteParticleRegistration does.
            Map.entry("mod/Sparkle.java", """
                    package mod;
                    import net.minecraft.client.particle.*;
                    public record Sparkle(SpriteSet sprites) implements ParticleProvider<net.minecraft.core.particles.ParticleOptions> {}"""));

    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        RetromodTransformer.getInstance().clearRedirectsForTesting();
    }

    @Test
    void anOldGlTextureReachesTheDeviceAsTheBackendsOwnTextureOverTheSameId(@TempDir Path dir) throws Exception {
        try (Host host = new Host(dir)) {
            Object backend = host.call("com.mojang.renderpearl.backend.opengl.TestBackend", "device");
            Object device = host.newInstance("com.mojang.renderpearl.frontend.FrontendGpuDevice", backend);
            host.type("com.mojang.blaze3d.systems.RenderSystem").getField("device").set(null, device);
            Object frame = host.newInstance("mod.Frame", 42, 64, 32);

            Object view = host.textures("createTextureView", device, frame);
            Object texture = view.getClass().getMethod("texture").invoke(view);
            assertNotSame(frame, texture, "26.4's backend accepts only its own GlTexture");
            assertEquals("com.mojang.renderpearl.backend.opengl.GlTexture", texture.getClass().getName());
            assertEquals(42, host.glId(texture), "the backend's texture wraps the mod's own GL id");
            Class<?> gpuTexture = host.type("com.mojang.renderpearl.api.textures.GpuTexture");
            assertEquals(64, gpuTexture.getMethod("getWidth", int.class).invoke(texture, 0), "with the mod texture's size");
            assertSame(backend, host.call("com.mojang.renderpearl.backend.opengl.TestBackend", "deviceOf", texture),
                    "and the device behind the game's front-end device");
            assertSame(host.call("com.mojang.renderpearl.backend.opengl.TestBackend", "cacheOfDevice", backend),
                    host.call("com.mojang.renderpearl.backend.opengl.TestBackend", "cacheOf", texture), "and the device's frame buffer cache");
            Object again = host.textures("createTextureView", device, frame);
            assertSame(texture, again.getClass().getMethod("texture").invoke(again), "one backend texture per old texture");

            frame.getClass().getMethod("close").invoke(frame);
            assertTrue((Boolean) gpuTexture.getMethod("isClosed").invoke(texture), "closing the old texture closes the backend's");
        }
    }

    @Test
    void theGamesGlTexturesPassAnOldInstanceofAndCastAndATextureNeverShownIsDeletedOnClose(@TempDir Path dir) throws Exception {
        try (Host host = new Host(dir)) {
            Object backend = host.call("com.mojang.renderpearl.backend.opengl.TestBackend", "device");
            Object game = host.call("com.mojang.renderpearl.backend.opengl.TestBackend", "texture", backend, 7);

            assertTrue((Boolean) host.textures("isGlTexture", game), "the game's texture is a GlTexture");
            assertFalse((Boolean) host.textures("isGlTexture", "text"), "anything else is not");
            Object seen = host.textures("asGlTexture", game);
            assertEquals(7, seen.getClass().getMethod("glId").invoke(seen), "the cast keeps the game texture's id");
            Method hostTexture = host.type(REBUILT_TEXTURE.replace('/', '.') + "LegacyGlTexture").getMethod("hostTexture");
            assertSame(game, hostTexture.invoke(seen), "and hands the game its own texture back");

            Object frame = host.newInstance("mod.Frame", 9, 8, 8);
            assertTrue((Boolean) host.textures("isGlTexture", frame), "a mod's old texture is one too");
            frame.getClass().getMethod("close").invoke(frame);
            assertEquals(List.of(9), host.type("org.lwjgl.opengl.GL11").getField("DELETED").get(null),
                    "26.3's GlTexture deleted its id on close");
        }
    }

    @Test
    void aPatternBindingCheckAndCastAcceptTheGamesThisModsAndAnotherModsTextures(@TempDir Path dir) throws Exception {
        // The mod's method as the 26.4 shim leaves it, and another mod's copy of the rebuilt classes under its own package.
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        RetromodTransformer t = RetromodTransformer.getInstance();
        t.clearRedirectsForTesting();
        Mc26_3To26_4CoreMoves.register(t);
        Path out = dir.resolve("out");
        write(out, "mod/Reader", t.transformClass(LinkGaps264Test.patternBinding("mod/Reader"), "mod/Reader"));
        writeOtherModsCopy(out);

        try (Host host = new Host(dir)) {
            Object backend = host.call("com.mojang.renderpearl.backend.opengl.TestBackend", "device");
            Object device = host.newInstance("com.mojang.renderpearl.frontend.FrontendGpuDevice", backend);
            host.type("com.mojang.blaze3d.systems.RenderSystem").getField("device").set(null, device);
            Object game = host.call("com.mojang.renderpearl.backend.opengl.TestBackend", "texture", backend, 7);
            Object frame = host.newInstance("mod.Frame", 9, 8, 8);
            Object other = host.otherModsTexture(11);

            assertEquals(7, host.call("mod.Reader", "id", game), "26.3's check and cast took the game's own textures");
            assertEquals(9, host.call("mod.Reader", "id", frame), "and this mod's old texture");
            assertEquals(11, host.call("mod.Reader", "id", other), "and another mod's old texture");
            assertEquals(-1, host.call("mod.Reader", "id", "text"), "and nothing else");

            Object view = host.textures("createTextureView", device, host.textures("asGlTexture", other));
            Object texture = view.getClass().getMethod("texture").invoke(view);
            assertEquals("com.mojang.renderpearl.backend.opengl.GlTexture", texture.getClass().getName(),
                    "another mod's texture seen through this mod's class still reaches the backend as its own");
            assertEquals(11, host.glId(texture));
            Object seen = host.textures("viewTexture", view);
            assertEquals(11, seen.getClass().getMethod("glId").invoke(seen), "a GL view's texture keeps its id through the old class");
        }
    }

    @Test
    void anOldPendingReloadShowsTheMissingTextureForAMissingFileAndFailsOnOtherReadErrors(@TempDir Path dir) throws Exception {
        try (Host host = new Host(dir)) {
            Object manager = java.lang.reflect.Proxy.newProxyInstance(host.loader,
                    new Class<?>[] {host.type("net.minecraft.server.packs.resources.ResourceManager")}, (proxy, method, args) -> null);
            java.util.concurrent.Executor now = Runnable::run;

            assertEquals("skin", host.reloaded(manager, host.newInstance("mod.Skin", (Object) null), now), "a file that is there loads");
            assertEquals("missing", host.reloaded(manager, host.newInstance("mod.Skin", new FileNotFoundException("gone.png")), now),
                    "26.3 showed the missing texture for a texture file no pack has");
            Object broken = host.newInstance("mod.Skin", new IOException("bad header"));
            CompletionException failed = assertThrows(CompletionException.class, () -> host.reloaded(manager, broken, now));
            assertTrue(failed.getCause() instanceof UncheckedIOException, "any other read error fails the reload, as before");

            // 26.1's form also took the texture's id, which only named it in a warning; it loads the same.
            Object id = host.newInstance("net.minecraft.resources.Identifier", "mod:skin");
            assertEquals("skin", host.reloadedWithId(manager, id, host.newInstance("mod.Skin", (Object) null), now));
            assertEquals("missing", host.reloadedWithId(manager, id, host.newInstance("mod.Skin", new FileNotFoundException("gone.png")), now));
            assertThrows(CompletionException.class, () -> host.reloadedWithId(manager, id, broken, now));
        }
    }

    @Test
    void oldParticleRegistrationsReachTheLiveLookupAndTheSpriteSetsByKey(@TempDir Path dir) throws Exception {
        try (Host host = new Host(dir)) {
            Object resources = host.newInstance("net.minecraft.client.particle.ParticleResources");
            Object type = host.newInstance("net.minecraft.core.particles.ParticleType", "mod:sparkle");
            Object other = host.newInstance("net.minecraft.core.particles.ParticleType", "mod:dust");
            @SuppressWarnings("unchecked")
            List<Object> types = (List<Object>) host.type("net.minecraft.core.registries.BuiltInRegistries").getField("TYPES").get(null);
            types.add(type);
            types.add(other);
            Class<?> registration = host.type("net.minecraft.client.particle.ParticleResources$SpriteParticleRegistration");
            Object factory = java.lang.reflect.Proxy.newProxyInstance(host.loader, new Class<?>[] {registration},
                    (proxy, method, args) -> host.newInstance("mod.Sparkle", args[0]));

            // The helper takes the registration as an Object, since it may not name 26.4's package-private interface.
            host.particles("register", new Class<?>[] {resources.getClass(), type.getClass(), Object.class}, resources, type, factory);
            Object provider = resources.getClass().getMethod("getProvider", Object.class).invoke(resources, type);
            assertNotNull(provider, "the provider is in the lookup the particle engine reads");
            Map<?, ?> byKey = (Map<?, ?>) host.call("net.minecraft.client.particle.ParticleResources", "spriteSetsForTest");
            Object sprites = provider.getClass().getMethod("sprites").invoke(provider);
            assertTrue(byKey.containsValue(sprites), "its sprite set waits under the provider key for the next reload");

            Object id = host.newInstance("net.minecraft.resources.Identifier", "mod:sparkle");
            @SuppressWarnings("unchecked")
            Map<Object, Object> byId = (Map<Object, Object>) host.particles("spriteSets", new Class<?>[] {resources.getClass()}, resources);
            assertSame(sprites, byId.get(id), "the old map reads a set by particle id");
            assertSame(sprites, byId.remove(id), "and removes it");
            assertTrue(byKey.isEmpty(), "from 26.4's own map");

            Object providers = host.particles("getProviders", new Class<?>[] {resources.getClass()}, resources);
            Class<?> byIdMap = host.type("it.unimi.dsi.fastutil.ints.Int2ObjectMap");
            Method get = byIdMap.getMethod("get", int.class);
            assertSame(provider, get.invoke(providers, 0), "the old lookup by registry id reads 26.4's by type");
            Object replacement = host.newInstance("mod.Sparkle", (Object) null);
            byIdMap.getMethod("put", int.class, Object.class).invoke(providers, 1, replacement);
            assertSame(replacement, resources.getClass().getMethod("getProvider", Object.class).invoke(resources, other),
                    "a put by id reaches the live lookup");
        }
    }

    private static final String OTHER_MOD = "other/legacyapi/minecraft/client/renderer/texture/";

    // Another mod's embedded copy: the same rebuilt classes under that mod's own package.
    private static void writeOtherModsCopy(Path out) throws Exception {
        Map<String, String> names = new HashMap<>();
        for (String name : new String[] {"LegacyGlTexture", "LegacyGlTexture$HostView", "LegacyGlTextures"}) {
            names.put(REBUILT_TEXTURE + name, OTHER_MOD + name);
        }
        for (Map.Entry<String, String> name : names.entrySet()) {
            try (InputStream in = LinkGaps264RuntimeTest.class.getClassLoader().getResourceAsStream(name.getKey() + ".class")) {
                assertNotNull(in, name.getKey() + " is on the test classpath");
                ClassWriter writer = new ClassWriter(0);
                new ClassReader(in).accept(new ClassRemapper(writer, new SimpleRemapper(names)), 0);
                write(out, name.getValue(), writer.toByteArray());
            }
        }
    }

    private static void write(Path out, String name, byte[] bytes) throws IOException {
        assertNotNull(bytes, name + " must be transformed");
        Path file = out.resolve(name + ".class");
        Files.createDirectories(file.getParent());
        Files.write(file, bytes);
    }

    private static final class Host implements AutoCloseable {

        private final URLClassLoader loader;

        Host(Path dir) throws Exception {
            Path src = dir.resolve("src");
            Path out = dir.resolve("out");
            Files.createDirectories(out);
            for (String rebuilt : REBUILT) copyFromClasspath(rebuilt, out);
            List<String> files = new ArrayList<>();
            for (Map.Entry<String, String> source : SOURCES.entrySet()) {
                Path file = src.resolve(source.getKey());
                Files.createDirectories(file.getParent());
                Files.writeString(file, source.getValue());
                files.add(file.toString());
            }
            JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
            assertNotNull(compiler, "a JDK compiler");
            List<String> args = new ArrayList<>(List.of("-d", out.toString(), "-cp", out.toString()));
            args.addAll(files);
            assertEquals(0, compiler.run(null, null, null, args.toArray(new String[0])), "stand-ins compile");
            loader = new URLClassLoader(new URL[] {out.toUri().toURL()}, ClassLoader.getPlatformClassLoader());
        }

        Class<?> type(String name) throws ClassNotFoundException {
            return loader.loadClass(name);
        }

        Object newInstance(String name, Object... arguments) throws Exception {
            for (java.lang.reflect.Constructor<?> constructor : type(name).getConstructors()) {
                if (constructor.getParameterCount() == arguments.length) return constructor.newInstance(arguments);
            }
            throw new AssertionError("no constructor of " + name + " takes " + arguments.length + " arguments");
        }

        /** A public static method found by name and argument count. */
        Object call(String owner, String name, Object... arguments) throws Exception {
            for (Method method : type(owner).getMethods()) {
                if (method.getName().equals(name) && method.getParameterCount() == arguments.length) return method.invoke(null, arguments);
            }
            throw new AssertionError("no " + owner + "." + name);
        }

        /** A LegacyGlTextures call, matched by name and argument count. */
        Object textures(String name, Object... arguments) throws Exception {
            return call(TEXTURES, name, arguments);
        }

        Object particles(String name, Class<?>[] types, Object... arguments) throws Exception {
            return type(PARTICLES).getMethod(name, types).invoke(null, arguments);
        }

        /** Another mod's old GL texture: its own copy of the rebuilt class, made directly. */
        Object otherModsTexture(int id) throws Exception {
            Class<?> format = type("com.mojang.renderpearl.api.GpuFormat");
            java.lang.reflect.Constructor<?> constructor = type(OTHER_MOD.replace('/', '.') + "LegacyGlTexture").getDeclaredConstructor(
                    int.class, String.class, format, int.class, int.class, int.class, int.class, int.class,
                    type("com.mojang.renderpearl.backend.opengl.FrameBufferCache"));
            constructor.setAccessible(true);
            return constructor.newInstance(7, "other", format.getEnumConstants()[0], 4, 4, 1, 1, id, null);
        }

        /** The contents an old pending reload of {@code texture} loads, or the exception its future ends with. */
        Object reloaded(Object manager, Object texture, java.util.concurrent.Executor executor) throws Exception {
            Class<?> reloadable = type(REBUILT_TEXTURE.replace('/', '.') + "LegacyReloadableTexture");
            Object pending = type(PENDING).getMethod("scheduleLoad", type("net.minecraft.server.packs.resources.ResourceManager"),
                    reloadable, java.util.concurrent.Executor.class).invoke(null, manager, texture, executor);
            Object contents = ((java.util.concurrent.CompletableFuture<?>) pending.getClass().getMethod("newContents").invoke(pending)).join();
            return contents.getClass().getMethod("name").invoke(contents);
        }

        /** The same through 26.1's {@code scheduleLoad(manager, id, texture, executor)}. */
        Object reloadedWithId(Object manager, Object id, Object texture, java.util.concurrent.Executor executor) throws Exception {
            Class<?> reloadable = type(REBUILT_TEXTURE.replace('/', '.') + "LegacyReloadableTexture");
            Object pending = type(PENDING).getMethod("scheduleLoad", type("net.minecraft.server.packs.resources.ResourceManager"),
                    type("net.minecraft.resources.Identifier"), reloadable, java.util.concurrent.Executor.class)
                    .invoke(null, manager, id, texture, executor);
            Object contents = ((java.util.concurrent.CompletableFuture<?>) pending.getClass().getMethod("newContents").invoke(pending)).join();
            return contents.getClass().getMethod("name").invoke(contents);
        }

        int glId(Object texture) throws Exception {
            return (Integer) type("com.mojang.renderpearl.backend.opengl.FrameBufferAttachment").getMethod("glId").invoke(texture);
        }

        @Override
        public void close() throws Exception {
            loader.close();
        }

        private static void copyFromClasspath(String name, Path out) throws Exception {
            try (InputStream in = LinkGaps264RuntimeTest.class.getClassLoader().getResourceAsStream(name + ".class")) {
                assertNotNull(in, name + " is on the test classpath");
                Path copy = out.resolve(name + ".class");
                Files.createDirectories(copy.getParent());
                Files.copy(in, copy);
            }
        }
    }
}
