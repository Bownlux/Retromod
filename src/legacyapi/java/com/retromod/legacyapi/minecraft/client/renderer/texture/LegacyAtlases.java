/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.renderer.texture;

import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import java.lang.reflect.Method;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureResources;

/** 26.3's texture calls on a TextureAtlas, which 26.4 no longer makes a texture: it hands out its texture resources instead. */
public final class LegacyAtlases {

    private static volatile Method resources;
    private static volatile Method width;
    private static volatile Method height;

    private LegacyAtlases() {}

    public static GpuTexture getTexture(TextureAtlas atlas) {
        return resources(atlas).texture();
    }

    public static GpuTextureView getTextureView(TextureAtlas atlas) {
        return resources(atlas).textureView();
    }

    public static GpuSampler getSampler(TextureAtlas atlas) {
        return resources(atlas).sampler();
    }

    /** The atlas width, which 26.3 kept and 26.4 reads from the atlas texture's first level. */
    public static int getWidth(TextureAtlas atlas) {
        Method method = width;
        if (method == null) width = method = method(GpuTexture.class, "getWidth", int.class);
        return (Integer) invoke(method, getTexture(atlas), 0);
    }

    public static int getHeight(TextureAtlas atlas) {
        Method method = height;
        if (method == null) height = method = method(GpuTexture.class, "getHeight", int.class);
        return (Integer) invoke(method, getTexture(atlas), 0);
    }

    // getTexture() returns the resources on 26.4, or null before the first upload; the stub keeps 26.3's return type, so
    // it is called reflectively.
    static TextureResources resources(TextureAtlas atlas) {
        Method method = resources;
        if (method == null) resources = method = method(TextureAtlas.class, "getTexture");
        return (TextureResources) invoke(method, atlas);
    }

    private static Method method(Class<?> owner, String name, Class<?>... parameters) {
        try {
            return owner.getMethod(name, parameters);
        } catch (NoSuchMethodException absent) {
            throw new IllegalStateException("This Minecraft has no " + owner.getName() + "." + name, absent);
        }
    }

    private static Object invoke(Method method, Object target, Object... arguments) {
        try {
            return method.invoke(target, arguments);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Retromod could not call " + method + " for an old mod", e);
        }
    }
}
