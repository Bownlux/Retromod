/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.tests;

import com.retromod.testmod.Test;
import com.retromod.testmod.TestResult;
import io.netty.buffer.Unpooled;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.item.ItemVariant;
import net.minecraft.fluid.Fluids;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.network.PacketByteBuf;

/** Old transfer variants with NBT, written and read back the way a 1.20.1 tank or pipe saves and syncs them. */
public final class Test136OldTransferVariants implements Test {

    @Override
    public String description() {
        return "old FluidVariant and ItemVariant NBT, save and packet calls";
    }

    @Override
    public TestResult run() {
        // 26.x variants carry components, so the old NBT forms must reach Retromod's helpers.
        NbtCompound custom = new NbtCompound();
        custom.putString("retromod", "test");
        FluidVariant tagged = FluidVariant.of(Fluids.LAVA, custom);
        if (!tagged.hasNbt() || !custom.equals(tagged.getNbt())) {
            return TestResult.fail("a fluid variant lost its NBT: " + tagged.getNbt());
        }
        if (!tagged.nbtMatches(custom)) return TestResult.fail("nbtMatches refused the NBT the variant was built with");

        // A saved variant reads back as the same variant.
        FluidVariant water = FluidVariant.of(Fluids.WATER);
        FluidVariant loaded = FluidVariant.fromNbt(water.toNbt());
        if (!water.equals(loaded)) return TestResult.fail("water read back from NBT as " + loaded);
        // This runs before a world loads, when 26.x cannot build an item stack yet, so an item variant's NBT must not need one.
        ItemVariant diamond = ItemVariant.of(Items.DIAMOND, custom);
        ItemVariant loadedItem = ItemVariant.fromNbt(diamond.toNbt());
        if (!diamond.equals(loadedItem)) return TestResult.fail("a tagged diamond read back from NBT as " + loadedItem);

        // A synced variant reads back from the buffer it was written to.
        PacketByteBuf buf = new PacketByteBuf(Unpooled.buffer());
        diamond.toPacket(buf);
        ItemVariant received = ItemVariant.fromPacket(buf);
        if (!diamond.equals(received)) return TestResult.fail("a tagged diamond came back from a packet as " + received);
        return TestResult.success();
    }
}
