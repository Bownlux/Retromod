/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.commands.arguments;

import com.mojang.datafixers.util.Either;
import java.util.Optional;
import java.util.function.Predicate;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.TagKey;

/** 26.3's {@code ResourceOrTagKeyArgument.Result}: an element's key or a tag's key, which 26.4 removed; it links on every host. */
public interface LegacyResourceOrTagKeyResult<T> extends Predicate<Holder<T>> {

    Either<ResourceKey<T>, TagKey<T>> unwrap();

    <E> Optional<LegacyResourceOrTagKeyResult<E>> cast(ResourceKey<? extends Registry<E>> registry);

    String asPrintable();
}
