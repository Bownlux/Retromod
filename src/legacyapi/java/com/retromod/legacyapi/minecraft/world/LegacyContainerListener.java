/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.world;

import net.minecraft.world.Container;

/** The {@code ContainerListener} 26.1 removed: told each time a container it listens to changes. */
public interface LegacyContainerListener {

    void containerChanged(Container container);
}
