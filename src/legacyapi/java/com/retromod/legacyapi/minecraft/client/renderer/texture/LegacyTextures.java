/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.renderer.texture;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.textures.GpuTexture;
import net.minecraft.client.renderer.texture.TextureHandle;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.resources.Identifier;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** 26.3's TextureManager calls on 26.4, which registers texture providers and hands out texture handles. */
public final class LegacyTextures {

    // The old textures mods registered, so getTexture returns the same object back.
    private static final Map<Identifier, LegacyAbstractTexture> REGISTERED = new ConcurrentHashMap<>();
    private static volatile Method hostGetTexture;

    private LegacyTextures() {}

    public static void register(TextureManager manager, Identifier id, LegacyAbstractTexture texture) {
        LegacyAbstractTexture previous = REGISTERED.put(id, texture);
        if (previous != null && previous != texture) previous.close();
        manager.registerProvider(id, new LegacyTextureProvider(texture));
    }

    public static void registerAndLoad(TextureManager manager, Identifier id, LegacyReloadableTexture texture) {
        register(manager, id, texture);
        // 26.3 loaded the contents right away; asking for the handle does that on 26.4.
        hostTexture(manager, id);
    }

    // The host loads an id nobody registered from the resource packs on first use, so nothing waits for a reload.
    public static void registerForNextReload(TextureManager manager, Identifier id) {}

    public static LegacyAbstractTexture getTexture(TextureManager manager, Identifier id) {
        LegacyAbstractTexture own = REGISTERED.get(id);
        if (own != null) return own;
        return new LegacyHandleTexture(hostTexture(manager, id));
    }

    public static void release(TextureManager manager, Identifier id) {
        LegacyAbstractTexture own = REGISTERED.remove(id);
        manager.release(id);
        if (own != null) own.close();
    }

    /** 26.3's {@code encoder.writeToTexture(texture, image)}: the image now writes itself into the texture. */
    public static void writeToTexture(CommandEncoder encoder, GpuTexture texture, NativeImage image) {
        image.writeToGpuTexture(encoder, texture);
    }

    // getTexture(Identifier) returns a TextureHandle on 26.4; the stub keeps 26.3's return type, so it is called reflectively.
    private static TextureHandle hostTexture(TextureManager manager, Identifier id) {
        try {
            Method method = hostGetTexture;
            if (method == null) hostGetTexture = method = TextureManager.class.getMethod("getTexture", Identifier.class);
            return (TextureHandle) method.invoke(manager, id);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Retromod could not read texture " + id + " from the texture manager", e);
        }
    }
}
