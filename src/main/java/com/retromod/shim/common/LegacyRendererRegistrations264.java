/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;

/** Sends the old static block entity and entity renderer registrations to 26.4's client renderer registries. */
final class LegacyRendererRegistrations264 {

    static final String HELPER = RebuiltApiClasses.ROOT + "minecraft/client/renderer/LegacyRendererRegistrations";
    static final String BLOCK_ENTITY_RENDERERS = "net/minecraft/client/renderer/blockentity/BlockEntityRenderers";
    static final String ENTITY_RENDERERS = "net/minecraft/client/renderer/entity/EntityRenderers";
    static final String REGISTER_BLOCK_ENTITY = "(Lnet/minecraft/world/level/block/entity/BlockEntityType;"
            + "Lnet/minecraft/client/renderer/blockentity/BlockEntityRendererProvider;)V";
    static final String REGISTER_ENTITY = "(Lnet/minecraft/world/entity/EntityType;"
            + "Lnet/minecraft/client/renderer/entity/EntityRendererProvider;)V";

    private LegacyRendererRegistrations264() {}

    static void register(RetromodTransformer t) {
        RebuiltApiClasses.registerTree(t, HELPER);
        // Both registers now take the client registry first and are private; the old two-argument calls add to the registry.
        t.registerMethodRedirect(BLOCK_ENTITY_RENDERERS, "register", REGISTER_BLOCK_ENTITY, HELPER, "registerBlockEntity",
                REGISTER_BLOCK_ENTITY);
        t.registerMethodRedirect(ENTITY_RENDERERS, "register", REGISTER_ENTITY, HELPER, "registerEntity", REGISTER_ENTITY);
        // The providers map went with the registry; a read gets a live view of it.
        t.registerStaticFieldBridge(BLOCK_ENTITY_RENDERERS, "PROVIDERS", HELPER, "blockEntityProviders", "()Ljava/util/Map;",
                null, null);
    }
}
