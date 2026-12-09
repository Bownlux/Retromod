/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.model;

import com.retromod.shim.common.embedded.LegacyLog;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.ModelBaker;
import net.minecraft.client.resources.model.ModelDebugName;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.client.resources.model.sprite.Material;
import net.minecraft.client.resources.model.sprite.MaterialBaker;
import net.minecraft.client.resources.model.sprite.SpriteGetter;
import net.minecraft.client.resources.model.sprite.SpriteId;
import net.minecraft.client.resources.model.sprite.TextureSlots;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;

/** The 1.21.5 to 1.21.11 block model calls that 26.1 reshaped: particle sprites, material flags and sprite lookups. */
public final class LegacyBlockModels {

    /** Translucent and animated: what a model reports when its quads cannot be read, which the host accepts at some cost. */
    static final int ALL_FLAGS = 3;
    private static final Direction[] SIDES = Direction.values();
    // Each old model's and part's flags, worked out once: the host asks for them every frame for moving blocks.
    private static final Map<Object, Integer> FLAGS = Collections.synchronizedMap(new WeakHashMap<>());

    private LegacyBlockModels() {}

    /** {@code model.particleIcon()}: the sprite of the model's particle material. */
    public static TextureAtlasSprite particleIcon(BlockStateModel model) {
        Material.Baked material = model.particleMaterial();
        return material == null ? null : material.sprite();
    }

    /** {@code part.particleIcon()}: the sprite of the part's particle material. */
    public static TextureAtlasSprite particleIcon(BlockStateModelPart part) {
        Material.Baked material = part.particleMaterial();
        return material == null ? null : material.sprite();
    }

    /** {@code model.collectParts(random)}: the parts the model adds for this random, as the old default listed them. */
    public static List<BlockStateModelPart> collectParts(BlockStateModel model, RandomSource random) {
        List<BlockStateModelPart> parts = new ArrayList<>();
        model.collectParts(random, parts);
        return parts;
    }

    /** The particle material an old model or part gives through its own particleIcon(). */
    public static Material.Baked particleMaterial(TextureAtlasSprite sprite) {
        return sprite == null ? null : new Material.Baked(sprite, false);
    }

    /** The flags of an old model: those of the parts it adds. */
    public static int materialFlags(BlockStateModel model) {
        Integer known = FLAGS.get(model);
        if (known != null) return known;
        int flags;
        try {
            List<BlockStateModelPart> parts = new ArrayList<>();
            model.collectParts(RandomSource.create(42L), parts);
            flags = 0;
            for (BlockStateModelPart part : parts) flags |= part.materialFlags();
        } catch (RuntimeException | LinkageError unreadable) {
            flags = ALL_FLAGS;
        }
        FLAGS.put(model, flags);
        return flags;
    }

    /** The flags of an old part: those of its quads, as 26.x works them out for its own quad lists. */
    public static int materialFlags(BlockStateModelPart part) {
        Integer known = FLAGS.get(part);
        if (known != null) return known;
        int flags = flagsOf(part, null);
        for (Direction side : SIDES) flags |= flagsOf(part, side);
        FLAGS.put(part, flags);
        return flags;
    }

    // A quad list that cannot be read counts as translucent and animated.
    private static int flagsOf(BlockStateModelPart part, Direction side) {
        int flags = 0;
        try {
            List<BakedQuad> quads = part.getQuads(side);
            if (quads == null) return 0;
            for (BakedQuad quad : quads) flags |= quad.materialInfo().flags();
        } catch (RuntimeException | LinkageError unreadable) {
            return ALL_FLAGS;
        }
        return flags;
    }

    /** {@code baker.sprites()}: a sprite getter that reads the baker's materials, as the old getter did while models baked. */
    public static SpriteGetter sprites(ModelBaker baker) {
        return new BakerSprites(baker);
    }

    /** {@code sprites.get(sprite, name)}: the old getter took a debug name for its missing texture warning. */
    public static TextureAtlasSprite get(SpriteGetter sprites, SpriteId sprite, ModelDebugName name) {
        if (sprites instanceof BakerSprites baker) return baker.get(sprite, name);
        return sprites.get(sprite);
    }

    /** {@code builder.addTexture(slot, sprite)}: 26.1 slots hold a material, which names only the texture. */
    public static TextureSlots.Data.Builder addTexture(TextureSlots.Data.Builder builder, String slot, SpriteId sprite) {
        return builder.addTexture(slot, new Material(sprite.texture()));
    }

    /** {@code ModelManager.BLOCK_OR_ITEM}: the id 1.21.11 gave the block and item atlases taken together. */
    public static Identifier blockOrItem() {
        return Identifier.withDefaultNamespace("block_or_item");
    }

    /** A sprite getter on a model baker, which finds each texture through the baker's materials. */
    static final class BakerSprites implements SpriteGetter {
        private final ModelBaker baker;

        BakerSprites(ModelBaker baker) {
            this.baker = baker;
        }

        @Override
        public TextureAtlasSprite get(SpriteId sprite) {
            return get(sprite, () -> "retromod legacy model");
        }

        TextureAtlasSprite get(SpriteId sprite, ModelDebugName name) {
            if (sprite == null) return null;
            Object materials = baker.materials();
            // The material baker is an interface on 26.1 and a class from 26.2, so no one compiled call fits both.
            try {
                Object baked = materialGet().invoke(materials, new Material(sprite.texture()), name);
                return baked instanceof Material.Baked material ? material.sprite() : null;
            } catch (ReflectiveOperationException | RuntimeException failure) {
                LegacyLog.warnOnce("legacy block model sprite", "Retromod could not read a sprite for an old block model: " + failure);
                return null;
            }
        }
    }

    private static volatile Method materialGet;

    /** The baker's public get, read from the public material baker type, so no implementation class needs opening. */
    private static Method materialGet() throws NoSuchMethodException {
        Method get = materialGet;
        if (get == null) materialGet = get = MaterialBaker.class.getMethod("get", Material.class, ModelDebugName.class);
        return get;
    }
}
