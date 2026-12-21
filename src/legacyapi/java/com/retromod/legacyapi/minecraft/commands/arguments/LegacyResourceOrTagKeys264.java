/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.commands.arguments;

import com.mojang.datafixers.util.Either;
import com.mojang.datafixers.util.Pair;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.ResourceOrTagArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderOwner;
import net.minecraft.core.HolderSet;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.commands.LocateCommand;
import net.minecraft.tags.TagKey;

/** 26.3's resource-or-tag-key results on 26.4, which parses resources and tags into holders; it links only on 26.4 and newer. */
public final class LegacyResourceOrTagKeys264 {

    // Owns the display-only holders handed to LocateCommand, which reads nothing from them.
    private static final HolderOwner<Object> DISPLAY_OWNER = new HolderOwner<>() {};

    private LegacyResourceOrTagKeys264() {}

    /** The key form of a 26.4 resource-or-tag argument's value, as 26.3's {@code getResourceOrTagKey} returned it. */
    public static <T> LegacyResourceOrTagKeyResult<T> fromHolders(ResourceOrTagArgument.Result<T> result) {
        return new HolderBacked<>(result);
    }

    /** {@code LocateCommand.showLocateResult} with an old result: the same message, printed with the old result's own text. */
    public static int showLocateResult(CommandSourceStack source, LegacyResourceOrTagKeyResult<?> result, BlockPos from,
            Pair<BlockPos, ? extends Holder<?>> found, String key, boolean absoluteY, Duration took) {
        return LocateCommand.showLocateResult(source, toHolders(result), from, found, key, absoluteY, took);
    }

    /** 26.3's private {@code LocateCommand.getHolders}: the element or the tag's elements, empty when the registry lacks them. */
    public static <T> Optional<? extends HolderSet<T>> getHolders(LegacyResourceOrTagKeyResult<T> result, Registry<T> registry) {
        Either<ResourceKey<T>, TagKey<T>> key = result.unwrap();
        if (key.left().isPresent()) return registry.get(key.left().get()).map(holder -> HolderSet.direct(List.of(holder)));
        return registry.get(key.right().orElseThrow());
    }

    private static <T> ResourceOrTagArgument.Result<T> toHolders(LegacyResourceOrTagKeyResult<T> result) {
        if (result instanceof HolderBacked<T> backed) return backed.result();
        return new KeyBacked<>(result);
    }

    @SuppressWarnings("unchecked")
    private static <T> HolderOwner<T> displayOwner() {
        return (HolderOwner<T>) (HolderOwner<?>) DISPLAY_OWNER;
    }

    /** A 26.4 holder result seen through the old key interface. */
    private record HolderBacked<T>(ResourceOrTagArgument.Result<T> result) implements LegacyResourceOrTagKeyResult<T> {

        @Override
        public Either<ResourceKey<T>, TagKey<T>> unwrap() {
            Either<Holder.Reference<T>, HolderSet.Named<T>> holders = result.unwrap();
            if (holders.left().isPresent()) return Either.left(holders.left().get().key());
            return Either.right(holders.right().orElseThrow().unwrapKey().orElseThrow());
        }

        @Override
        public <E> Optional<LegacyResourceOrTagKeyResult<E>> cast(ResourceKey<? extends Registry<E>> registry) {
            return result.cast(registry).map(HolderBacked::new);
        }

        @Override
        public String asPrintable() {
            return result.asPrintable();
        }

        @Override
        public boolean test(Holder<T> holder) {
            return result.test(holder);
        }
    }

    /** An old key result, such as a mod's own, passed where 26.4 wants holders; only its text and test are read. */
    private record KeyBacked<T>(LegacyResourceOrTagKeyResult<T> result) implements ResourceOrTagArgument.Result<T> {

        @Override
        public Either<Holder.Reference<T>, HolderSet.Named<T>> unwrap() {
            Either<ResourceKey<T>, TagKey<T>> key = result.unwrap();
            if (key.left().isPresent()) return Either.left(Holder.Reference.createStandAlone(displayOwner(), key.left().get()));
            return Either.right(HolderSet.emptyNamed(displayOwner(), key.right().orElseThrow()));
        }

        @Override
        public <E> Optional<ResourceOrTagArgument.Result<E>> cast(ResourceKey<? extends Registry<E>> registry) {
            return result.cast(registry).map(KeyBacked::new);
        }

        @Override
        public String asPrintable() {
            return result.asPrintable();
        }

        @Override
        public boolean test(Holder<T> holder) {
            return result.test(holder);
        }
    }
}
