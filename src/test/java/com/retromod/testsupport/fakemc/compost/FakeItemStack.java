/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testsupport.fakemc.compost;

/** A stack of one item. */
public class FakeItemStack {
    private final FakeItem item;

    public FakeItemStack(FakeItem item) {
        this.item = item;
    }

    public FakeItem getItem() {
        return item;
    }
}
