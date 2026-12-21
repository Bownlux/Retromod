/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The rebuilt texture manager calls behave on 26.4-shaped stand-ins as 26.3's did for the mods that make them. */
class LegacyTextures264RuntimeTest {

    private static final String PACKAGE = "com/retromod/legacyapi/minecraft/client/renderer/texture/";
    private static final String[] REBUILT = {
        PACKAGE + "LegacyTextures", PACKAGE + "LegacyAbstractTexture", PACKAGE + "LegacyHandleTexture",
        PACKAGE + "LegacyAtlasTexture", PACKAGE + "LegacyAtlases", PACKAGE + "LegacyTexturePaths",
        PACKAGE + "LegacyTexturePaths$LazyEntry", PACKAGE + "LegacyTextureProvider", PACKAGE + "LegacyTickableTexture",
        PACKAGE + "LegacyReloadableTexture", "com/retromod/shim/common/embedded/LegacyLog",
    };

    // 26.4-shaped stand-ins: an atlas that is no texture, a manager of entries, and an atlas manager the game ticks.
    private static final Map<String, String> SOURCES = Map.ofEntries(
            Map.entry("net/minecraft/resources/Identifier.java", """
                    package net.minecraft.resources;
                    public record Identifier(String path) {}"""),
            Map.entry("com/mojang/renderpearl/util/UncheckedAutoCloseable.java", """
                    package com.mojang.renderpearl.util;
                    public interface UncheckedAutoCloseable extends AutoCloseable { @Override void close(); }"""),
            Map.entry("com/mojang/renderpearl/api/textures/GpuTexture.java", """
                    package com.mojang.renderpearl.api.textures;
                    public interface GpuTexture extends com.mojang.renderpearl.util.UncheckedAutoCloseable {}"""),
            Map.entry("com/mojang/renderpearl/api/textures/GpuTextureView.java", """
                    package com.mojang.renderpearl.api.textures;
                    public interface GpuTextureView extends com.mojang.renderpearl.util.UncheckedAutoCloseable {}"""),
            Map.entry("com/mojang/renderpearl/api/textures/GpuSampler.java", """
                    package com.mojang.renderpearl.api.textures;
                    public interface GpuSampler extends com.mojang.renderpearl.util.UncheckedAutoCloseable {}"""),
            // Named by writeToTexture, so reflection over the helper needs them.
            Map.entry("com/mojang/renderpearl/api/commands/CommandEncoder.java", """
                    package com.mojang.renderpearl.api.commands;
                    public interface CommandEncoder {}"""),
            Map.entry("com/mojang/blaze3d/platform/NativeImage.java", """
                    package com.mojang.blaze3d.platform;
                    public final class NativeImage {}"""),
            Map.entry("net/minecraft/client/renderer/texture/TextureHandle.java", """
                    package net.minecraft.client.renderer.texture;
                    import com.mojang.renderpearl.api.textures.*;
                    public interface TextureHandle { GpuTextureView textureView(); GpuSampler sampler(); }"""),
            Map.entry("net/minecraft/client/renderer/texture/TextureResources.java", """
                    package net.minecraft.client.renderer.texture;
                    import com.mojang.renderpearl.api.textures.*;
                    public final class TextureResources implements TextureHandle {
                        private final GpuTextureView view = () -> {};
                        public int closed;
                        public GpuTexture texture() { return null; }
                        public GpuTextureView textureView() { return view; }
                        public GpuSampler sampler() { return null; }
                        public void close() { closed++; }
                    }"""),
            Map.entry("net/minecraft/client/renderer/texture/TextureProvider.java", """
                    package net.minecraft.client.renderer.texture;
                    public interface TextureProvider<R extends TextureProvider.IntermediaryResources, H extends TextureHandle> {
                        interface IntermediaryResources extends com.mojang.renderpearl.util.UncheckedAutoCloseable {}
                    }"""),
            Map.entry("net/minecraft/client/renderer/texture/TextureAtlas.java", """
                    package net.minecraft.client.renderer.texture;
                    import net.minecraft.resources.Identifier;
                    public class TextureAtlas implements AutoCloseable {
                        private final Identifier location;
                        private TextureResources texture;
                        public int cycles;
                        public TextureAtlas(Identifier location) { this.location = location; }
                        public void upload() { texture = new TextureResources(); }
                        public Identifier location() { return location; }
                        public TextureResources getTexture() { return texture; }
                        public void cycleAnimationFrames() { cycles++; }
                        public void close() {}
                    }"""),
            Map.entry("net/minecraft/client/renderer/texture/TextureManager.java", """
                    package net.minecraft.client.renderer.texture;
                    import java.util.*;
                    import net.minecraft.resources.Identifier;
                    public class TextureManager {
                        private final Map<Identifier, Entry> byPath = new HashMap<>();
                        public void registerProvider(Identifier id, TextureProvider<?, ?> provider) { byPath.put(id, new Entry(null)); }
                        public void putHostTexture(Identifier id, TextureResources texture) { byPath.put(id, new Entry(texture)); }
                        public boolean has(Identifier id) { return byPath.containsKey(id); }
                        public TextureHandle getTexture(Identifier id) { return byPath.get(id).current; }
                        public void release(Identifier id) {
                            Entry entry = byPath.remove(id);
                            if (entry != null && entry.current != null) entry.current.close();
                        }
                        static final class Entry {
                            final TextureResources current;
                            Entry(TextureResources current) { this.current = current; }
                        }
                    }"""),
            Map.entry("net/minecraft/client/resources/model/sprite/AtlasManager.java", """
                    package net.minecraft.client.resources.model.sprite;
                    public class AtlasManager {
                        public int ticks;
                        public void tick() { ticks++; }
                    }"""),
            Map.entry("net/minecraft/world/TickRateManager.java", """
                    package net.minecraft.world;
                    public class TickRateManager {
                        public boolean frozen;
                        public boolean runsNormally() { return !frozen; }
                    }"""),
            Map.entry("net/minecraft/client/multiplayer/ClientLevel.java", """
                    package net.minecraft.client.multiplayer;
                    public class ClientLevel {
                        public final net.minecraft.world.TickRateManager rate = new net.minecraft.world.TickRateManager();
                        public net.minecraft.world.TickRateManager tickRateManager() { return rate; }
                    }"""),
            Map.entry("net/minecraft/client/Minecraft.java", """
                    package net.minecraft.client;
                    import java.util.*;
                    public class Minecraft {
                        private static final Minecraft INSTANCE = new Minecraft();
                        public net.minecraft.client.multiplayer.ClientLevel level;
                        public final net.minecraft.client.resources.model.sprite.AtlasManager atlases =
                                new net.minecraft.client.resources.model.sprite.AtlasManager();
                        public final List<Runnable> scheduled = new ArrayList<>();
                        public static Minecraft getInstance() { return INSTANCE; }
                        public net.minecraft.client.resources.model.sprite.AtlasManager getAtlasManager() { return atlases; }
                        public void schedule(Runnable task) { scheduled.add(task); }
                    }"""));

    @Test
    void anOldAtlasRegistrationLeavesTheAtlasToRegisterItselfAndViewsItUnderAnotherId(@TempDir Path dir) throws Exception {
        try (Host host = new Host(dir)) {
            Object manager = host.manager();
            Object atlas = host.newInstance("net.minecraft.client.renderer.texture.TextureAtlas", host.id("mod:particles"));

            host.register(manager, host.id("mod:particles"), atlas);
            assertFalse(host.has(manager, host.id("mod:particles")), "26.4's atlas registers its own texture when it uploads");

            host.register(manager, host.id("mod:alias"), atlas);
            assertTrue(host.has(manager, host.id("mod:alias")), "another id gets a view of the atlas");
            Object view = host.textures("getTexture", manager, host.id("mod:alias"));
            assertNull(host.call(view, "getTextureView"), "an atlas has no texture before its first upload");
            host.call(atlas, "upload");
            Object resources = host.call(atlas, "getTexture");
            assertSame(host.call(resources, "textureView"), host.call(view, "getTextureView"), "the view follows each upload");
        }
    }

    @Test
    void anOldTickTicksOldAtlasesOnceAndTheGamesAtlases(@TempDir Path dir) throws Exception {
        try (Host host = new Host(dir)) {
            Object manager = host.manager();
            Object atlas = host.newInstance("net.minecraft.client.renderer.texture.TextureAtlas", host.id("mod:particles"));
            host.register(manager, host.id("mod:particles"), atlas);
            host.register(manager, host.id("mod:alias"), atlas);

            host.textures("tick", manager);
            assertEquals(1, host.field(atlas, "cycles"), "26.3 ticked a tickable texture once, under however many ids");
            assertEquals(1, host.field(host.minecraft().getClass().getField("atlases").get(host.minecraft()), "ticks"),
                    "26.3's tick() also ticked the game's atlases, which 26.4's atlas manager does from the game tick");
        }
    }

    @Test
    void anOldByPathRemoveReleasesAHostTextureOnceAndHandsBackAnOldOne(@TempDir Path dir) throws Exception {
        try (Host host = new Host(dir)) {
            Object manager = host.manager();
            Object vanilla = host.newInstance("net.minecraft.client.renderer.texture.TextureResources");
            manager.getClass().getMethod("putHostTexture", host.type("net.minecraft.resources.Identifier"), vanilla.getClass())
                    .invoke(manager, host.id("minecraft:gui"), vanilla);
            Map<?, ?> paths = (Map<?, ?>) host.textures("byPath", manager);

            assertTrue(paths.containsKey(host.id("minecraft:gui")));
            Object removed = paths.remove(host.id("minecraft:gui"));
            assertTrue(host.type(PACKAGE.replace('/', '.') + "LegacyAbstractTexture").isInstance(removed),
                    "the mod casts what it removed to the old texture class");
            assertFalse(host.has(manager, host.id("minecraft:gui")), "the id is gone, so the next use loads it again");
            assertEquals(1, host.field(vanilla, "closed"), "the manager released the host texture");
            host.call(removed, "close");
            assertEquals(1, host.field(vanilla, "closed"), "the mod's own close afterwards does not close it twice");

            Object own = host.animated();
            host.register(manager, host.id("mod:own"), own);
            assertSame(own, paths.remove(host.id("mod:own")), "an old texture comes back as itself, still open for its owner");
            assertNull(paths.get(host.id("mod:own")));
        }
    }

    @Test
    void anOldAnimatedTextureTicksFromTheNextFrameAndNotWhileTheLevelIsFrozen(@TempDir Path dir) throws Exception {
        try (Host host = new Host(dir)) {
            Object animated = host.animated();
            List<?> scheduled = (List<?>) host.minecraft().getClass().getField("scheduled").get(host.minecraft());

            host.call(animated, "textureView");
            Thread.sleep(60);
            host.call(animated, "textureView");
            assertEquals(0, host.field(animated, "ticks"), "the tick waits for the queue, outside any render pass");
            assertEquals(1, scheduled.size());
            ((Runnable) scheduled.remove(0)).run();
            assertTrue(host.field(animated, "ticks") >= 1, "the queued task runs the ticks that are due");

            Object level = host.newInstance("net.minecraft.client.multiplayer.ClientLevel");
            Object rate = level.getClass().getField("rate").get(level);
            rate.getClass().getField("frozen").setBoolean(rate, true);
            host.minecraft().getClass().getField("level").set(host.minecraft(), level);
            int before = host.field(animated, "ticks");
            Thread.sleep(60);
            host.call(animated, "textureView");
            assertTrue(scheduled.isEmpty(), "26.3 ticked no texture while the level was frozen");
            assertEquals(before, host.field(animated, "ticks"));
        }
    }

    // An old mod's animated texture: it extends the rebuilt AbstractTexture and counts its ticks.
    private static byte[] animatedTexture() {
        String name = "mod/Animated";
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, name, null, PACKAGE + "LegacyAbstractTexture",
                new String[] {PACKAGE + "LegacyTickableTexture"});
        cw.visitField(Opcodes.ACC_PUBLIC, "ticks", "I", null, null).visitEnd();
        MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, PACKAGE + "LegacyAbstractTexture", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        MethodVisitor tick = cw.visitMethod(Opcodes.ACC_PUBLIC, "tick", "()V", null, null);
        tick.visitCode();
        tick.visitVarInsn(Opcodes.ALOAD, 0);
        tick.visitInsn(Opcodes.DUP);
        tick.visitFieldInsn(Opcodes.GETFIELD, name, "ticks", "I");
        tick.visitInsn(Opcodes.ICONST_1);
        tick.visitInsn(Opcodes.IADD);
        tick.visitFieldInsn(Opcodes.PUTFIELD, name, "ticks", "I");
        tick.visitInsn(Opcodes.RETURN);
        tick.visitMaxs(0, 0);
        tick.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** The stand-ins, the rebuilt texture classes and an old animated texture, loaded together in one class loader. */
    private static final class Host implements AutoCloseable {

        private final URLClassLoader loader;

        Host(Path dir) throws Exception {
            Path src = dir.resolve("src");
            Path out = dir.resolve("out");
            List<String> files = new ArrayList<>();
            for (Map.Entry<String, String> source : SOURCES.entrySet()) {
                Path file = src.resolve(source.getKey());
                Files.createDirectories(file.getParent());
                Files.writeString(file, source.getValue());
                files.add(file.toString());
            }
            JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
            assertNotNull(compiler, "a JDK compiler");
            List<String> args = new ArrayList<>(List.of("-d", out.toString()));
            args.addAll(files);
            assertEquals(0, compiler.run(null, null, null, args.toArray(new String[0])), "stand-ins compile");
            for (String rebuilt : REBUILT) copyFromClasspath(rebuilt, out);
            Path animated = out.resolve("mod/Animated.class");
            Files.createDirectories(animated.getParent());
            Files.write(animated, animatedTexture());
            loader = new URLClassLoader(new URL[] {out.toUri().toURL()}, ClassLoader.getPlatformClassLoader());
        }

        Class<?> type(String name) throws ClassNotFoundException {
            return loader.loadClass(name);
        }

        Object id(String path) throws Exception {
            return newInstance("net.minecraft.resources.Identifier", path);
        }

        Object manager() throws Exception {
            return newInstance("net.minecraft.client.renderer.texture.TextureManager");
        }

        Object minecraft() throws Exception {
            return type("net.minecraft.client.Minecraft").getMethod("getInstance").invoke(null);
        }

        Object animated() throws Exception {
            return newInstance("mod.Animated");
        }

        Object newInstance(String name, Object... arguments) throws Exception {
            for (java.lang.reflect.Constructor<?> constructor : type(name).getConstructors()) {
                if (constructor.getParameterCount() == arguments.length) return constructor.newInstance(arguments);
            }
            throw new AssertionError("no constructor of " + name + " takes " + arguments.length + " arguments");
        }

        // 26.3's register(id, texture), which the transform sends to the helper that also takes an atlas.
        void register(Object manager, Object id, Object texture) throws Exception {
            type(PACKAGE.replace('/', '.') + "LegacyTextures")
                    .getMethod("register", manager.getClass(), id.getClass(), Object.class).invoke(null, manager, id, texture);
        }

        boolean has(Object manager, Object id) throws Exception {
            return (Boolean) manager.getClass().getMethod("has", id.getClass()).invoke(manager, id);
        }

        /** A LegacyTextures call whose parameters are the manager and, when given, an id. */
        Object textures(String name, Object... arguments) throws Exception {
            Class<?>[] types = new Class<?>[arguments.length];
            for (int i = 0; i < arguments.length; i++) types[i] = arguments[i].getClass();
            return type(PACKAGE.replace('/', '.') + "LegacyTextures").getMethod(name, types).invoke(null, arguments);
        }

        Object call(Object target, String name) throws Exception {
            java.lang.reflect.Method method = null;
            for (Class<?> owner = target.getClass(); method == null && owner != null; owner = owner.getSuperclass()) {
                try {
                    method = owner.getDeclaredMethod(name);
                } catch (NoSuchMethodException notHere) {
                    // Look one class up.
                }
            }
            assertNotNull(method, name + " on " + target.getClass());
            method.setAccessible(true);
            return method.invoke(target);
        }

        int field(Object target, String name) throws Exception {
            return target.getClass().getField(name).getInt(target);
        }

        @Override
        public void close() throws Exception {
            loader.close();
        }

        private static void copyFromClasspath(String name, Path out) throws Exception {
            try (InputStream in = LegacyTextures264RuntimeTest.class.getClassLoader().getResourceAsStream(name + ".class")) {
                assertNotNull(in, name + " is on the test classpath");
                Path copy = out.resolve(name + ".class");
                Files.createDirectories(copy.getParent());
                Files.copy(in, copy);
            }
        }
    }
}
