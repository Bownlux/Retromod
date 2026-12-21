/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.commands;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.ParseContext;
import net.minecraft.commands.arguments.ValidationWrapper;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderGetter;
import net.minecraft.server.permissions.PermissionSet;
import net.minecraft.util.context.ContextKeySet;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.level.storage.loot.Validatable;

/** A parse context for old code that parsed with a command source or with registries alone; it links only on 26.4 and newer. */
public final class LegacyParseContext264 implements ParseContext {

    private final CommandSourceStack source;
    private final ParseContext delegate;
    private final HolderGetter.Provider registries;

    private LegacyParseContext264(CommandSourceStack source, ParseContext delegate, HolderGetter.Provider registries) {
        this.source = source;
        this.delegate = delegate;
        this.registries = registries;
    }

    /** The context 26.4 gives {@code source}, which keeps the source so an old parse result can still run as it. */
    public static LegacyParseContext264 of(CommandSourceStack source) {
        return new LegacyParseContext264(source, ParseContext.of(source), null);
    }

    /** A context over {@code registries} with every permission, for old code that parsed text with no command source. */
    public static LegacyParseContext264 withRegistries(HolderGetter.Provider registries) {
        return new LegacyParseContext264(null, null, registries);
    }

    /** The command source this context was made for, or null. */
    public CommandSourceStack source() {
        return source;
    }

    @Override
    public PermissionSet permissions() {
        return delegate != null ? delegate.permissions() : PermissionSet.ALL_PERMISSIONS;
    }

    @Override
    public HolderGetter.Provider holderGetters() {
        if (delegate != null) return delegate.holderGetters();
        if (registries != null) return registries;
        throw new IllegalStateException("A mod built for 26.3 parsed command text that names registry content, "
                + "and no registries were running for it. Parse it after a world has loaded.");
    }

    @Override
    public FeatureFlagSet enabledFeatures() {
        return delegate != null ? delegate.enabledFeatures() : FeatureFlags.DEFAULT_FLAGS;
    }

    @Override
    public <T extends Validatable> ValidationWrapper<T> getOrCreateValidationWrapper(Holder<T> holder, ContextKeySet keys)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        // Loot validation needs a running server; old code that parsed without a source never asked for it.
        if (delegate != null) return delegate.getOrCreateValidationWrapper(holder, keys);
        throw new UnsupportedOperationException("Loot validation needs a command source, which this old parse call did not have");
    }
}
