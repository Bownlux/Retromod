/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.renderer.texture;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.renderpearl.backend.opengl.FrameBufferAttachment;
import com.mojang.renderpearl.backend.opengl.FrameBufferCache;
import org.lwjgl.opengl.GL11;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/** 26.3's GlTexture calls on 26.4, whose GL backend accepts only its own GlTexture, a class mods can no longer name. */
public final class LegacyGlTextures {

    private static final String GL_PACKAGE = "com.mojang.renderpearl.backend.opengl.";
    // Every mod embeds its own copy of the rebuilt class, so another mod's copy is told by its name.
    private static final String REBUILT_SUFFIX = ".legacyapi.minecraft.client.renderer.texture.LegacyGlTexture";

    private static Class<?> glTextureClass;
    private static Class<?> glDeviceClass;
    // Found once: universalcraft makes a texture and a view per textured draw call.
    private static Constructor<?> glTextureConstructor;
    private static Method frameBufferCacheMethod;
    private static volatile Field backendField;

    private LegacyGlTextures() {}

    /** {@code device.createTextureView(texture)}, with an old GL texture handed over as the backend's own. */
    public static GpuTextureView createTextureView(GpuDevice device, GpuTexture texture) {
        return device.createTextureView(unwrap(texture));
    }

    /** {@code device.createTextureView(texture, baseMipLevel, mipLevels)}, the same way. */
    public static GpuTextureView createTextureView(GpuDevice device, GpuTexture texture, int baseMipLevel, int mipLevels) {
        return device.createTextureView(unwrap(texture), baseMipLevel, mipLevels);
    }

    /** {@code value instanceof GlTexture}: an old GL texture from any mod, or one of the game's. */
    public static boolean isGlTexture(Object value) {
        if (value == null) return false;
        if (value instanceof LegacyGlTexture || isRebuilt(value.getClass())) return true;
        Class<?> host = glTextureClass();
        return host != null && host.isInstance(value);
    }

    /** {@code (GlTexture) value}: this mod's old texture as it is, or a new view of a game texture or another mod's old one. */
    public static LegacyGlTexture asGlTexture(Object value) {
        if (value == null || value instanceof LegacyGlTexture) return (LegacyGlTexture) value;
        // Each mod carries its own copy of the rebuilt class, so another mod's texture is read by name.
        Class<?> rebuilt = rebuiltClass(value.getClass());
        if (rebuilt != null) return new LegacyGlTexture.HostView((GpuTexture) value, (Integer) callRebuilt(rebuilt, value, "glId"));
        Class<?> host = glTextureClass();
        if (host == null || !host.isInstance(value)) {
            throw new ClassCastException(value.getClass().getName() + " is not an OpenGL texture");
        }
        return new LegacyGlTexture.HostView((GpuTexture) value, ((FrameBufferAttachment) value).glId());
    }

    /** {@code glTextureView.texture()}, which 26.4 types as its private GlTexture: the view's texture seen through the old class. */
    public static LegacyGlTexture viewTexture(GpuTextureView view) {
        return asGlTexture(view.texture());
    }

    /** {@code new FrameBufferCache()}: the GL device's own cache, which 26.4's textures and views share, or null before the device exists. */
    public static FrameBufferCache frameBufferCache() {
        try {
            Object device = glDevice();
            if (device == null) return null;
            return (FrameBufferCache) frameBufferCacheMethod().invoke(device);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    // The texture the backend accepts: the old texture's own GlTexture, or the value itself.
    static GpuTexture unwrap(GpuTexture texture) {
        return texture instanceof LegacyGlTexture legacy ? legacy.hostTexture() : texture;
    }

    // The same for a texture a view stands for: another mod's old texture hands over its own backend texture.
    static GpuTexture backendTexture(GpuTexture texture) {
        Class<?> rebuilt = rebuiltClass(texture.getClass());
        return rebuilt == null ? texture : (GpuTexture) callRebuilt(rebuilt, texture, "hostTexture");
    }

    // Builds the backend's GlTexture over the old texture's id, with the device and frame buffer cache 26.4 passes it.
    static GpuTexture newHostTexture(LegacyGlTexture texture) {
        Object device = glDevice();
        if (device == null) {
            throw new IllegalStateException("The texture " + texture.getLabel() + " wraps an OpenGL texture, but the game "
                    + "is not using its OpenGL renderer; switch the graphics API to OpenGL in the video settings");
        }
        try {
            return (GpuTexture) glTextureConstructor().newInstance(device, texture.usage(), texture.getLabel(), texture.getFormat(),
                    texture.getWidth(0), texture.getHeight(0), texture.getDepthOrLayers(), texture.getMipLevels(),
                    texture.glId(), frameBufferCache());
        } catch (ReflectiveOperationException | RuntimeException e) {
            throw new IllegalStateException("Retromod could not hand the OpenGL texture " + texture.getLabel()
                    + " to this Minecraft version's renderer", e);
        }
    }

    // A texture nothing showed to the game is deleted directly, as 26.3's GlTexture did on close.
    static void deleteTexture(int id) {
        if (id > 0) GL11.glDeleteTextures(id);
    }

    // The GL device behind the game's device, or null when the game runs another backend.
    private static Object glDevice() {
        GpuDevice device = RenderSystem.tryGetDevice();
        if (device == null || glTextureClass() == null) return null;
        if (glDeviceClass.isInstance(device)) return device;
        // 26.4 wraps the backend in a front-end device that keeps it in a field, found once.
        try {
            Field known = backendField;
            if (known != null && known.getDeclaringClass().isInstance(device)) return glDeviceIn(known, device);
            for (Class<?> type = device.getClass(); type != null; type = type.getSuperclass()) {
                for (Field field : type.getDeclaredFields()) {
                    if (!field.getType().isAssignableFrom(glDeviceClass)) continue;
                    field.setAccessible(true);
                    Object value = glDeviceIn(field, device);
                    if (value == null) continue;
                    backendField = field;
                    return value;
                }
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
        return null;
    }

    private static Object glDeviceIn(Field field, Object device) throws IllegalAccessException {
        Object value = field.get(device);
        return glDeviceClass.isInstance(value) ? value : null;
    }

    private static synchronized Constructor<?> glTextureConstructor() throws NoSuchMethodException {
        if (glTextureConstructor == null) {
            Constructor<?> constructor = glTextureClass.getDeclaredConstructor(glDeviceClass, int.class, String.class,
                    GpuFormat.class, int.class, int.class, int.class, int.class, int.class, FrameBufferCache.class);
            constructor.setAccessible(true);
            glTextureConstructor = constructor;
        }
        return glTextureConstructor;
    }

    // GlDevice is package-private, so its public method still needs access turned on.
    private static synchronized Method frameBufferCacheMethod() throws NoSuchMethodException {
        if (frameBufferCacheMethod == null) {
            Method method = glDeviceClass.getMethod("frameBufferCache");
            method.setAccessible(true);
            frameBufferCacheMethod = method;
        }
        return frameBufferCacheMethod;
    }

    private static boolean isRebuilt(Class<?> type) {
        return rebuiltClass(type) != null;
    }

    // Another mod's copy of the rebuilt texture class among a class's supertypes, or null.
    private static Class<?> rebuiltClass(Class<?> type) {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            if (current.getName().endsWith(REBUILT_SUFFIX)) return current;
        }
        return null;
    }

    // A public method of another mod's copy, called through that copy's public class, so a mod's own subclass may be hidden.
    private static Object callRebuilt(Class<?> rebuilt, Object texture, String name) {
        try {
            return rebuilt.getMethod(name).invoke(texture);
        } catch (InvocationTargetException e) {
            if (e.getCause() instanceof RuntimeException runtime) throw runtime;
            if (e.getCause() instanceof Error error) throw error;
            throw new IllegalStateException(unreadable(texture), e.getCause());
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(unreadable(texture), e);
        }
    }

    private static String unreadable(Object texture) {
        return "Retromod could not read the OpenGL texture " + texture + " that another mod made; report this line with both mods";
    }

    private static synchronized Class<?> glTextureClass() {
        if (glTextureClass == null) {
            try {
                ClassLoader loader = LegacyGlTextures.class.getClassLoader();
                glTextureClass = Class.forName(GL_PACKAGE + "GlTexture", false, loader);
                glDeviceClass = Class.forName(GL_PACKAGE + "GlDevice", false, loader);
            } catch (ClassNotFoundException | LinkageError e) {
                return null;
            }
        }
        return glTextureClass;
    }
}
