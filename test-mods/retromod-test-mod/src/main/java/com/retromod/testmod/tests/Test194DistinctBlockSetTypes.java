/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.tests;

import com.google.common.collect.BiMap;
import com.google.common.collect.HashBiMap;
import com.retromod.testmod.Test;
import com.retromod.testmod.TestResult;
import net.minecraft.block.BlockSetType;

import java.util.List;

/** The block set types an old mod lists can be filed by name in a two-way map, as Polytone does on world load. */
public final class Test194DistinctBlockSetTypes implements Test {

    @Override
    public String description() {
        return "old BlockSetType.stream() lists no two equal sets, so a two-way name map takes them all";
    }

    @Override
    public TestResult run() {
        // 26.4's sets are records without a name, so stone and polished blackstone are equal, and so is every plain wooden
        // set to oak (Test142 registers one). A two-way map refuses a second equal value.
        List<BlockSetType> listed = BlockSetType.stream().toList();
        BiMap<String, BlockSetType> byName = HashBiMap.create();
        try {
            for (BlockSetType type : listed) byName.put(type.name(), type);
        } catch (IllegalArgumentException duplicate) {
            return TestResult.fail("two listed block set types are equal: " + duplicate.getMessage());
        }
        if (!byName.containsValue(BlockSetType.OAK)) return TestResult.fail("oak is not listed: " + byName.keySet());
        if (!"oak".equals(BlockSetType.OAK.name())) return TestResult.fail("oak is named " + BlockSetType.OAK.name());
        return TestResult.success();
    }
}
