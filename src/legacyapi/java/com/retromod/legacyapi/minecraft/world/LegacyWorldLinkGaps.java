/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.world;

import com.mojang.serialization.DataResult;
import net.minecraft.SharedConstants;
import net.minecraft.WorldVersion;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.arguments.ComponentArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.metadata.pack.PackFormat;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.world.attribute.EnvironmentAttribute;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.entity.Display;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.TntBlock;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.pools.DimensionPadding;
import net.minecraft.world.level.levelgen.structure.pools.JigsawPlacement;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import net.minecraft.world.level.levelgen.structure.pools.alias.PoolAliasLookup;
import net.minecraft.world.level.levelgen.structure.structures.JigsawStructure;
import net.minecraft.world.level.levelgen.structure.templatesystem.LiquidSettings;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3fc;

import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

/** Single world, math and command members later versions removed, each answered through what replaced it. */
public final class LegacyWorldLinkGaps {

    private LegacyWorldLinkGaps() {}

    /** {@code Vec3.fromRGB24(rgb)}: the red, green and blue bytes of the color as fractions of one. */
    public static Vec3 fromRGB24(int rgb) {
        return new Vec3((rgb >> 16 & 255) / 255.0, (rgb >> 8 & 255) / 255.0, (rgb & 255) / 255.0);
    }

    /** {@code biome.getSkyColor()}: the sky color the biome sets as an environment attribute, packed as RGB. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static int getSkyColor(Biome biome) {
        EnvironmentAttribute attribute = EnvironmentAttributes.SKY_COLOR;
        Object color = biome.getAttributes().applyModifier(attribute, attribute.defaultValue());
        // 26.1 and 26.2 keep the color as an RGB int, 26.3 as a vector of fractions.
        if (color instanceof Integer rgb) return rgb & 0xFFFFFF;
        if (color instanceof Vector3fc vector) return channel(vector.x()) << 16 | channel(vector.y()) << 8 | channel(vector.z());
        return 0;
    }

    private static int channel(float fraction) {
        return Math.round(Math.max(0.0F, Math.min(1.0F, fraction)) * 255.0F);
    }

    /** {@code TntBlock.prime(level, pos)} as it returned nothing: the block primed with no one to blame. */
    public static void prime(Level level, BlockPos pos) {
        TntBlock.prime(level, pos);
    }

    /** {@code display.getBoundingBoxForCulling()}: the box the display draws in at its current position. */
    public static AABB getBoundingBoxForCulling(Display display) {
        return display.getInterpolatedBoundingBox(1.0F);
    }

    /** {@code ComponentArgument.textComponent()}: text read against the built-in registries, with every feature enabled. */
    public static ComponentArgument textComponent() {
        RegistryAccess registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        return ComponentArgument.textComponent(CommandBuildContext.simple(registries, FeatureFlags.REGISTRY.allFlags()));
    }

    /** {@code Pack.readPackMetadata(location, resources, version)}: the pack read as the type whose current format that number is. */
    public static Pack.Metadata readPackMetadata(PackLocationInfo location, Pack.ResourcesSupplier resources, int version) {
        WorldVersion current = SharedConstants.getCurrentVersion();
        // Mods passed the current version of the type they read, so the number tells the type apart; resource packs are the rest.
        PackType type = current.packVersion(PackType.SERVER_DATA).major() == version ? PackType.SERVER_DATA : PackType.CLIENT_RESOURCES;
        PackFormat format = current.packVersion(type);
        return Pack.readPackMetadata(location, resources, format.major() == version ? format : PackFormat.of(version, 0), type);
    }

    /** {@code JigsawPlacement.addPieces(...)} with the old single distance, which now bounds the pieces both across and up. */
    public static Optional<Structure.GenerationStub> addPieces(Structure.GenerationContext context, Holder<StructureTemplatePool> startPool,
            Optional<Identifier> startJigsaw, int maxDepth, BlockPos position, boolean useExpansionHack, Optional<Heightmap.Types> projectStart,
            int maxDistance, PoolAliasLookup aliases, DimensionPadding padding, LiquidSettings liquids) {
        return JigsawPlacement.addPieces(context, startPool, startJigsaw, maxDepth, position, useExpansionHack, projectStart,
                new JigsawStructure.MaxDistance(maxDistance), aliases, padding, liquids);
    }

    /** {@code Util.getOrThrow(result, toError)}: the result's value, or the error the function builds from its message. */
    public static <T, E extends Throwable> T getOrThrow(DataResult<T> result, Function<String, E> toError) throws E {
        return result.getOrThrow(toError);
    }

    /** {@code source.sendMessage(message, sender)}: the message as a system message, which 1.19 made the only kind a source takes. */
    public static void sendMessage(CommandSource source, Component message, UUID sender) {
        source.sendSystemMessage(message);
    }
}
