/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.neoforge.client.registries;

import com.mojang.serialization.MapCodec;
import net.minecraft.client.core.registries.ClientRegistries;
import net.minecraft.resources.Identifier;

/** NeoForge 26.3's {@code RegisterRangeSelectItemModelPropertyEvent}, posted while NeoForge 26.4 fills the range select item model property registry. */
public class LegacyRangeSelectPropertiesEvent extends LegacyRegistryEvent {

    LegacyRangeSelectPropertiesEvent() {}

    /** {@code register(id, codec)}. */
    public void register(Identifier id, MapCodec<?> codec) {
        add(ClientRegistries.RANGE_SELECT_ITEM_MODEL_PROPERTY_TYPE, id, codec);
    }
}
