/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26.render;

import fixture.V0Fixtures;

/** Stands in for batch H4's class of the same name, which registers into the 26.4 client registries. */
public final class LegacyRendererRegistries {
    private LegacyRendererRegistries() {}

    public static void registerEntityRenderer(Object entityType, Object provider) {
        if ("broken".equals(entityType.toString())) throw new IllegalStateException("a broken entity type");
        V0Fixtures.record("client registry entity renderer for " + entityType);
        V0Fixtures.PROVIDERS.add(provider);
    }

    public static void registerBlockEntityRenderer(Object blockEntityType, Object provider) {
        V0Fixtures.record("client registry block entity renderer for " + blockEntityType);
        V0Fixtures.PROVIDERS.add(provider);
    }
}
