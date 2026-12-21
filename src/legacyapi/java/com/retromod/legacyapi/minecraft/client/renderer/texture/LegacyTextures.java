/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.renderer.texture;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.retromod.shim.common.embedded.LegacyLog;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureHandle;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.resources.Identifier;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** 26.3's TextureManager calls on 26.4, which registers texture providers and hands out texture handles. */
public final class LegacyTextures {

    // The old textures mods registered, so getTexture returns the same object back.
    private static final Map<Identifier, LegacyAbstractTexture> REGISTERED = new ConcurrentHashMap<>();
    // The atlases old mods registered, which 26.3's tick() ticked and 26.4's atlas manager does not know.
    private static final Map<Identifier, TextureAtlas> ATLASES = new ConcurrentHashMap<>();
    private static volatile Method hostGetTexture;
    private static volatile Field hostByPath;

    private LegacyTextures() {}

    /** 26.3's {@code manager.register(id, texture)}, where the texture can be a TextureAtlas, which 26.4 made no texture. */
    public static void register(TextureManager manager, Identifier id, Object texture) {
        if (!(texture instanceof TextureAtlas atlas)) {
            register(manager, id, (LegacyAbstractTexture) texture);
            return;
        }
        ATLASES.put(id, atlas);
        // 26.4's atlas registers its own texture under its location each time it uploads; another id gets a view of it.
        if (!id.equals(atlas.location())) register(manager, id, new LegacyAtlasTexture(atlas));
    }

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

    /** 1.21's {@code getTexture(id, fallback)}: the texture an old mod registered under the id, else the fallback, without loading it. */
    public static LegacyAbstractTexture getTexture(TextureManager manager, Identifier id, LegacyAbstractTexture fallback) {
        return REGISTERED.getOrDefault(id, fallback);
    }

    /** 26.3's {@code new TextureAtlas(id)}: 26.4's atlas also takes the client's texture manager. */
    public static TextureAtlas newAtlas(Identifier id) {
        return new TextureAtlas(Minecraft.getInstance().getTextureManager(), id);
    }

    public static void release(TextureManager manager, Identifier id) {
        LegacyAbstractTexture own = forget(manager, id);
        if (own != null) own.close();
    }

    /** Drops the id from the manager and returns the old texture registered under it, still open, or null. */
    static LegacyAbstractTexture forget(TextureManager manager, Identifier id) {
        LegacyAbstractTexture own = REGISTERED.remove(id);
        ATLASES.remove(id);
        // Releasing closes a host texture; an old texture's provider leaves it open for its owner to close.
        manager.release(id);
        return own;
    }

    /** 26.3's {@code manager.tick()}: ticks the old textures and atlases mods registered, and the game's atlases, once. */
    public static void tick(TextureManager manager) {
        // Each once, as 26.3's tickable set held a texture once whatever ids it was registered under.
        for (LegacyAbstractTexture texture : new HashSet<>(REGISTERED.values())) {
            if (texture instanceof LegacyTickableTexture tickable) tickable.tick();
        }
        for (TextureAtlas atlas : new HashSet<>(ATLASES.values())) atlas.cycleAnimationFrames();
        // 26.3's atlases were tickable textures. 26.4's atlas manager ticks them from the game loop, which a mod that
        // drives ticks itself (Flashback while it exports a replay) cannot reach any other way.
        Minecraft.getInstance().getAtlasManager().tick();
    }

    /** 26.3's {@code manager.safeClose(id, texture)}: closes the texture, reporting a failure instead of throwing it. */
    public static void safeClose(TextureManager manager, Identifier id, LegacyAbstractTexture texture) {
        try {
            texture.close();
        } catch (RuntimeException failed) {
            LegacyLog.warn("Retromod could not close the old texture " + id + ": " + failed);
        }
    }

    /** 26.3's {@code manager.tickableTextures}, which an old mod removes a closed texture from. */
    public static Set<LegacyTickableTexture> tickableTextures(TextureManager manager) {
        // 26.4 keeps no such set: an old tickable texture ticks while it is drawn, so a change to this one changes nothing.
        return new HashSet<>();
    }

    /** 26.3's {@code manager.byPath}: the old textures by id, over the entries 26.4's manager keeps instead. */
    @SuppressWarnings("unchecked")
    public static Map<Identifier, LegacyAbstractTexture> byPath(TextureManager manager) {
        try {
            Field field = hostByPath;
            if (field == null) {
                field = TextureManager.class.getDeclaredField("byPath");
                field.setAccessible(true);
                hostByPath = field;
            }
            return new LegacyTexturePaths(manager, (Map<Identifier, ?>) field.get(manager));
        } catch (ReflectiveOperationException | RuntimeException e) {
            throw new IllegalStateException("Retromod could not read the texture manager's textures for an old mod", e);
        }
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
