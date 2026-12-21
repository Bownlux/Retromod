/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.neoforge.client.registries;

import net.minecraft.client.core.registries.ClientRegistries;
import net.minecraft.client.renderer.item.properties.select.SelectItemModelProperty;
import net.minecraft.resources.Identifier;

/** NeoForge 26.3's {@code RegisterSelectItemModelPropertyEvent}, posted while NeoForge 26.4 fills the select item model property registry. */
public class LegacySelectPropertiesEvent extends LegacyRegistryEvent {

    LegacySelectPropertiesEvent() {}

    /** {@code register(id, type)}. */
    public void register(Identifier id, SelectItemModelProperty.Type<?, ?> type) {
        add(ClientRegistries.SELECT_ITEM_MODEL_PROPERTY_TYPE, id, type);
    }
}
