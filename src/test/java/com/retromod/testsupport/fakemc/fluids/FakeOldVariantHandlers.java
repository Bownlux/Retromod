/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testsupport.fakemc.fluids;

/** Old variant handlers as translated mods declare them: their old members stay as their own methods. */
public final class FakeOldVariantHandlers {

    private FakeOldVariantHandlers() {}

    /** A package-private handler with its own sprites and fill direction, as many old mods wrote. */
    static final class OwnSprites implements FakeVariantHandler {
        public FakeSprite[] getSprites(FakeVariant variant) {
            return new FakeSprite[] {new FakeSprite("still"), new FakeSprite("flowing")};
        }

        public boolean fillsFromTop(FakeVariant variant) {
            return true;
        }
    }

    /** A handler that declares no old members. */
    public static final class Plain implements FakeVariantHandler {
    }

    public static FakeVariantHandler ownSprites() {
        return new OwnSprites();
    }

    public static FakeVariant variant(boolean lighterThanAir) {
        FakeFluid fluid = new FakeFluid(lighterThanAir);
        return () -> fluid;
    }
}
