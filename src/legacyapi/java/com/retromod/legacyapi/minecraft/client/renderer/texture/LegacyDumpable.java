/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.renderer.texture;

import java.io.IOException;
import java.nio.file.Path;
import net.minecraft.resources.Identifier;

/** 26.3's Dumpable texture, which 26.4 replaced with its texture providers' own dump; Retromod's provider still calls it. */
public interface LegacyDumpable {

    void dumpContents(Identifier id, Path dir) throws IOException;
}
