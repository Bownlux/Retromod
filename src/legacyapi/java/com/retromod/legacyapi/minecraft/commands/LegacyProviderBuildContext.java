/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.commands;

import net.minecraft.commands.CommandBuildContext;
import net.minecraft.core.HolderLookup;

/** A mod's own 26.3 build context, which stays a registry provider although 26.4's build context is not one. */
public interface LegacyProviderBuildContext extends CommandBuildContext, HolderLookup.Provider {
}
