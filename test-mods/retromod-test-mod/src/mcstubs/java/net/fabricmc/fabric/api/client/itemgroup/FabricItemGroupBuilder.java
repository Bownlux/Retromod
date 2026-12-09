/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package net.fabricmc.fabric.api.client.itemgroup;

import net.minecraft.item.ItemGroup;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Identifier;

import java.util.function.Supplier;

/** Compile-time stand-in for Fabric API's item group builder, which 1.19.3 removed. It is not packaged. */
public final class FabricItemGroupBuilder {

    public static FabricItemGroupBuilder create(Identifier identifier) {
        throw new AssertionError("compile-time stand-in");
    }

    public FabricItemGroupBuilder icon(Supplier<ItemStack> stackSupplier) {
        throw new AssertionError("compile-time stand-in");
    }

    public ItemGroup build() {
        throw new AssertionError("compile-time stand-in");
    }
}
