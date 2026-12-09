/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.world.level.block;

import com.retromod.legacyapi.minecraft.sounds.LegacySoundHolders;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.sounds.BlockSoundSet;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;

import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** 26.3's SoundType on 26.4, where a block names a data-driven sound set by key. */
public class LegacySoundType {

    // Vanilla's sets as 26.4 builds them, so the old getters answer without a registry at hand.
    private static final Map<ResourceKey<BlockSoundSet>, BlockSoundSet> VANILLA = readVanillaSets();
    // One object per key, so a mod comparing state.getSoundType() == SoundType.WOOD still matches.
    private static final Map<ResourceKey<BlockSoundSet>, LegacySoundType> BY_KEY = new ConcurrentHashMap<>();

    public static final LegacySoundType EMPTY = new LegacySoundType(null, 1.0F, 1.0F, null, null, null, null, null);
    public static final LegacySoundType WOOD = vanilla("wood");
    public static final LegacySoundType GRAVEL = vanilla("gravel");
    public static final LegacySoundType GRASS = vanilla("grass");
    public static final LegacySoundType LILY_PAD = vanilla("lily_pad");
    public static final LegacySoundType STONE = vanilla("stone");
    public static final LegacySoundType METAL = vanilla("metal");
    public static final LegacySoundType GLASS = vanilla("glass");
    public static final LegacySoundType WOOL = vanilla("wool");
    public static final LegacySoundType SAND = vanilla("sand");
    public static final LegacySoundType SNOW = vanilla("snow");
    public static final LegacySoundType POWDER_SNOW = vanilla("powder_snow");
    public static final LegacySoundType LADDER = vanilla("ladder");
    public static final LegacySoundType ANVIL = vanilla("anvil");
    public static final LegacySoundType SLIME_BLOCK = vanilla("slime_block");
    public static final LegacySoundType HONEY_BLOCK = vanilla("honey_block");
    public static final LegacySoundType WET_GRASS = vanilla("wet_grass");
    public static final LegacySoundType CORAL_BLOCK = vanilla("coral_block");
    public static final LegacySoundType BAMBOO = vanilla("bamboo");
    public static final LegacySoundType BAMBOO_SAPLING = vanilla("bamboo_sapling");
    public static final LegacySoundType SCAFFOLDING = vanilla("scaffolding");
    public static final LegacySoundType SWEET_BERRY_BUSH = vanilla("sweet_berry_bush");
    public static final LegacySoundType CROP = vanilla("crop");
    public static final LegacySoundType HARD_CROP = vanilla("hard_crop");
    public static final LegacySoundType VINE = vanilla("vine");
    public static final LegacySoundType NETHER_WART = vanilla("nether_wart");
    public static final LegacySoundType LANTERN = vanilla("lantern");
    public static final LegacySoundType STEM = vanilla("stem");
    public static final LegacySoundType NYLIUM = vanilla("nylium");
    public static final LegacySoundType FUNGUS = vanilla("fungus");
    public static final LegacySoundType ROOTS = vanilla("roots");
    public static final LegacySoundType SHROOMLIGHT = vanilla("shroomlight");
    public static final LegacySoundType WEEPING_VINES = vanilla("weeping_vines");
    public static final LegacySoundType TWISTING_VINES = vanilla("weeping_vines");
    public static final LegacySoundType SOUL_SAND = vanilla("soul_sand");
    public static final LegacySoundType SOUL_SOIL = vanilla("soul_soil");
    public static final LegacySoundType BASALT = vanilla("basalt");
    public static final LegacySoundType WART_BLOCK = vanilla("wart_block");
    public static final LegacySoundType NETHERRACK = vanilla("netherrack");
    public static final LegacySoundType NETHER_BRICKS = vanilla("nether_bricks");
    public static final LegacySoundType NETHER_SPROUTS = vanilla("nether_sprouts");
    public static final LegacySoundType NETHER_ORE = vanilla("nether_ore");
    public static final LegacySoundType BONE_BLOCK = vanilla("bone_block");
    public static final LegacySoundType NETHERITE_BLOCK = vanilla("netherite_block");
    public static final LegacySoundType ANCIENT_DEBRIS = vanilla("ancient_debris");
    public static final LegacySoundType LODESTONE = vanilla("lodestone");
    public static final LegacySoundType CHAIN = vanilla("chain");
    public static final LegacySoundType NETHER_GOLD_ORE = vanilla("nether_gold_ore");
    public static final LegacySoundType GILDED_BLACKSTONE = vanilla("gilded_blackstone");
    public static final LegacySoundType CANDLE = vanilla("candle");
    public static final LegacySoundType AMETHYST = vanilla("amethyst_block");
    public static final LegacySoundType AMETHYST_CLUSTER = vanilla("amethyst_cluster");
    public static final LegacySoundType SMALL_AMETHYST_BUD = vanilla("small_amethyst_bud");
    public static final LegacySoundType MEDIUM_AMETHYST_BUD = vanilla("medium_amethyst_bud");
    public static final LegacySoundType LARGE_AMETHYST_BUD = vanilla("large_amethyst_bud");
    public static final LegacySoundType TUFF = vanilla("tuff");
    public static final LegacySoundType TUFF_BRICKS = vanilla("tuff_bricks");
    public static final LegacySoundType POLISHED_TUFF = vanilla("polished_tuff");
    public static final LegacySoundType CALCITE = vanilla("calcite");
    public static final LegacySoundType DRIPSTONE_BLOCK = vanilla("dripstone_block");
    public static final LegacySoundType POINTED_DRIPSTONE = vanilla("pointed_dripstone");
    public static final LegacySoundType COPPER = vanilla("copper");
    public static final LegacySoundType COPPER_BULB = vanilla("copper_bulb");
    public static final LegacySoundType COPPER_GRATE = vanilla("copper_grate");
    public static final LegacySoundType COPPER_GOLEM_STATUE = vanilla("copper_golem_statue");
    public static final LegacySoundType CAVE_VINES = vanilla("cave_vines");
    public static final LegacySoundType SPORE_BLOSSOM = vanilla("spore_blossom");
    public static final LegacySoundType CACTUS_FLOWER = vanilla("cactus_flower");
    public static final LegacySoundType AZALEA = vanilla("azalea");
    public static final LegacySoundType FLOWERING_AZALEA = vanilla("flowering_azalea");
    public static final LegacySoundType MOSS_CARPET = vanilla("moss_carpet");
    public static final LegacySoundType PINK_PETALS = vanilla("pink_petals");
    public static final LegacySoundType LEAF_LITTER = vanilla("leaf_litter");
    public static final LegacySoundType MOSS = vanilla("moss");
    public static final LegacySoundType BIG_DRIPLEAF = vanilla("big_dripleaf");
    public static final LegacySoundType SMALL_DRIPLEAF = vanilla("small_dripleaf");
    public static final LegacySoundType ROOTED_DIRT = vanilla("rooted_dirt");
    public static final LegacySoundType HANGING_ROOTS = vanilla("hanging_roots");
    public static final LegacySoundType AZALEA_LEAVES = vanilla("azalea_leaves");
    public static final LegacySoundType SCULK_SENSOR = vanilla("sculk_sensor");
    public static final LegacySoundType SCULK_CATALYST = vanilla("sculk_catalyst");
    public static final LegacySoundType SCULK = vanilla("sculk");
    public static final LegacySoundType SCULK_VEIN = vanilla("sculk_vein");
    public static final LegacySoundType SCULK_SHRIEKER = vanilla("sculk_shrieker");
    public static final LegacySoundType GLOW_LICHEN = vanilla("glow_lichen");
    public static final LegacySoundType DEEPSLATE = vanilla("deepslate");
    public static final LegacySoundType DEEPSLATE_BRICKS = vanilla("deepslate_bricks");
    public static final LegacySoundType DEEPSLATE_TILES = vanilla("deepslate_tiles");
    public static final LegacySoundType POLISHED_DEEPSLATE = vanilla("polished_deepslate");
    public static final LegacySoundType FROGLIGHT = vanilla("froglight");
    public static final LegacySoundType FROGSPAWN = vanilla("frogspawn");
    public static final LegacySoundType MANGROVE_ROOTS = vanilla("mangrove_roots");
    public static final LegacySoundType MUDDY_MANGROVE_ROOTS = vanilla("muddy_mangrove_roots");
    public static final LegacySoundType MUD = vanilla("mud");
    public static final LegacySoundType MUD_BRICKS = vanilla("mud_bricks");
    public static final LegacySoundType PACKED_MUD = vanilla("packed_mud");
    public static final LegacySoundType HANGING_SIGN = vanilla("hanging_sign");
    public static final LegacySoundType NETHER_WOOD_HANGING_SIGN = vanilla("nether_wood_hanging_sign");
    public static final LegacySoundType BAMBOO_WOOD_HANGING_SIGN = vanilla("bamboo_wood_hanging_sign");
    public static final LegacySoundType BAMBOO_WOOD = vanilla("bamboo_wood");
    public static final LegacySoundType NETHER_WOOD = vanilla("nether_wood");
    public static final LegacySoundType CHERRY_WOOD = vanilla("cherry_wood");
    public static final LegacySoundType CHERRY_SAPLING = vanilla("cherry_sapling");
    public static final LegacySoundType CHERRY_LEAVES = vanilla("cherry_leaves");
    public static final LegacySoundType CHERRY_WOOD_HANGING_SIGN = vanilla("cherry_wood_hanging_sign");
    public static final LegacySoundType CHISELED_BOOKSHELF = vanilla("chiseled_bookshelf");
    public static final LegacySoundType SHELF = vanilla("shelf");
    public static final LegacySoundType SUSPICIOUS_SAND = vanilla("suspicious_sand");
    public static final LegacySoundType SUSPICIOUS_GRAVEL = vanilla("suspicious_gravel");
    public static final LegacySoundType DECORATED_POT = vanilla("decorated_pot");
    public static final LegacySoundType DECORATED_POT_CRACKED = vanilla("decorated_pot_cracked");
    public static final LegacySoundType TRIAL_SPAWNER = vanilla("trial_spawner");
    public static final LegacySoundType SPONGE = vanilla("sponge");
    public static final LegacySoundType WET_SPONGE = vanilla("wet_sponge");
    public static final LegacySoundType VAULT = vanilla("vault");
    public static final LegacySoundType CREAKING_HEART = vanilla("creaking_heart");
    public static final LegacySoundType HEAVY_CORE = vanilla("heavy_core");
    public static final LegacySoundType COBWEB = vanilla("cobweb");
    public static final LegacySoundType SPAWNER = vanilla("spawner");
    public static final LegacySoundType RESIN = vanilla("resin");
    public static final LegacySoundType RESIN_BRICKS = vanilla("resin_bricks");
    public static final LegacySoundType IRON = vanilla("iron");
    public static final LegacySoundType DRIED_GHAST = vanilla("dried_ghast");
    public static final LegacySoundType SULFUR = vanilla("sulfur");
    public static final LegacySoundType POTENT_SULFUR = vanilla("potent_sulfur");
    public static final LegacySoundType SULFUR_SPIKE = vanilla("sulfur_spike");
    public static final LegacySoundType CINNABAR = vanilla("cinnabar");
    public static final LegacySoundType SHELF_MUSHROOM = vanilla("shelf_mushroom");
    public static final LegacySoundType POPLAR_LEAVES = vanilla("poplar_leaves");
    public static final LegacySoundType STRAW_BED = vanilla("straw_bed");
    public static final LegacySoundType RED_SHRUB = vanilla("red_shrub");

    public final float volume;
    public final float pitch;
    private final ResourceKey<BlockSoundSet> key;
    private final SoundEvent breakSound;
    private final SoundEvent stepSound;
    private final SoundEvent placeSound;
    private final SoundEvent hitSound;
    private final SoundEvent fallSound;

    /** A mod's own sound type; it plays a vanilla set only when all five sounds match one. */
    public LegacySoundType(float volume, float pitch, SoundEvent breakSound, SoundEvent stepSound, SoundEvent placeSound,
            SoundEvent hitSound, SoundEvent fallSound) {
        this(matchVanilla(breakSound, stepSound, placeSound, hitSound, fallSound), volume, pitch, breakSound, stepSound,
                placeSound, hitSound, fallSound);
    }

    private LegacySoundType(ResourceKey<BlockSoundSet> key, float volume, float pitch, SoundEvent breakSound,
            SoundEvent stepSound, SoundEvent placeSound, SoundEvent hitSound, SoundEvent fallSound) {
        this.key = key;
        this.volume = volume;
        this.pitch = pitch;
        this.breakSound = breakSound;
        this.stepSound = stepSound;
        this.placeSound = placeSound;
        this.hitSound = hitSound;
        this.fallSound = fallSound;
    }

    private static LegacySoundType fromSet(ResourceKey<BlockSoundSet> key, BlockSoundSet set) {
        if (set == null) return new LegacySoundType(key, 1.0F, 1.0F, null, null, null, null, null);
        return new LegacySoundType(key, set.volume(), set.pitch(), event(set.breakSound()), event(set.stepSound()),
                event(set.placeSound()), event(set.hitSound()), event(set.fallSound()));
    }

    public float getVolume() { return volume; }
    public float getPitch() { return pitch; }
    public SoundEvent getBreakSound() { return orSilence(breakSound); }
    public SoundEvent getStepSound() { return orSilence(stepSound); }
    public SoundEvent getPlaceSound() { return orSilence(placeSound); }
    public SoundEvent getHitSound() { return orSilence(hitSound); }
    public SoundEvent getFallSound() { return orSilence(fallSound); }

    /** 26.3's {@code properties.sound(type)}: the block keeps the set's key, or the default set for a mod's own type. */
    public static BlockBehaviour.Properties sound(BlockBehaviour.Properties properties, LegacySoundType type) {
        if (type == EMPTY) return properties.noSound();
        return type.key == null ? properties : properties.sound(type.key);
    }

    /** 26.3's {@code state.getSoundType()}. */
    public static LegacySoundType of(BlockState state) {
        return state.getSounds().map(LegacySoundType::forKey).orElse(EMPTY);
    }

    /** NeoForge 26.3's {@code state.getSoundType(level, pos, entity)}: the level's own registry, so data packs count. */
    public static LegacySoundType of(BlockState state, LevelReader level, BlockPos pos, Entity entity) {
        Optional<ResourceKey<BlockSoundSet>> key = state.getSounds();
        if (key.isEmpty()) return EMPTY;
        return fromSet(key.get(), state.getSounds(level));
    }

    /** The sound set this type names, or null for silence and for a mod's own sounds that match no vanilla set. */
    public static ResourceKey<BlockSoundSet> keyOf(LegacySoundType type) {
        return type.key;
    }

    private static LegacySoundType vanilla(String path) {
        return forKey(ResourceKey.create(Registries.BLOCK_SOUND_SET, Identifier.withDefaultNamespace(path)));
    }

    /** The one sound type for a sound set key, with vanilla's values when the key is vanilla's. */
    public static LegacySoundType forKey(ResourceKey<BlockSoundSet> key) {
        return BY_KEY.computeIfAbsent(key, k -> fromSet(k, VANILLA.get(k)));
    }

    private static ResourceKey<BlockSoundSet> matchVanilla(SoundEvent... sounds) {
        for (Map.Entry<ResourceKey<BlockSoundSet>, BlockSoundSet> entry : VANILLA.entrySet()) {
            BlockSoundSet set = entry.getValue();
            if (same(sounds[0], set.breakSound()) && same(sounds[1], set.stepSound()) && same(sounds[2], set.placeSound())
                    && same(sounds[3], set.hitSound()) && same(sounds[4], set.fallSound())) {
                return entry.getKey();
            }
        }
        return null;
    }

    private static boolean same(SoundEvent sound, Optional<Holder<SoundEvent>> holder) {
        return sound != null && holder.isPresent() && sound.equals(holder.get().value());
    }

    private static SoundEvent event(Optional<Holder<SoundEvent>> holder) {
        return holder.map(Holder::value).orElse(null);
    }

    private static SoundEvent orSilence(SoundEvent sound) {
        return sound != null ? sound : LegacySoundHolders.silence();
    }

    // Runs BlockSoundSets.bootstrap against a context that only records what it registers.
    @SuppressWarnings("unchecked")
    private static Map<ResourceKey<BlockSoundSet>, BlockSoundSet> readVanillaSets() {
        Map<ResourceKey<BlockSoundSet>, BlockSoundSet> sets = new HashMap<>();
        try {
            ClassLoader loader = LegacySoundType.class.getClassLoader();
            Class<?> context = Class.forName("net.minecraft.data.worldgen.BootstrapContext", false, loader);
            Object recorder = Proxy.newProxyInstance(loader, new Class<?>[] {context}, (proxy, method, args) -> {
                if (!method.getName().equals("register") || args == null || args.length < 2) {
                    throw new UnsupportedOperationException(method.getName());
                }
                sets.put((ResourceKey<BlockSoundSet>) args[0], (BlockSoundSet) args[1]);
                return null;
            });
            Class.forName("net.minecraft.world.level.block.sounds.BlockSoundSets", true, loader)
                    .getMethod("bootstrap", context).invoke(null, recorder);
        } catch (ReflectiveOperationException | RuntimeException e) {
            // The keys still work without vanilla's values; only the old getters fall back to defaults.
            return Map.of();
        }
        return sets;
    }
}
