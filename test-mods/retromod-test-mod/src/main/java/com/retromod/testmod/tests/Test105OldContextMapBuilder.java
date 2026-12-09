/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.tests;

import com.retromod.testmod.Test;
import com.retromod.testmod.TestResult;
import net.minecraft.class_10352;
import net.minecraft.loot.context.LootContextParameter;
import net.minecraft.loot.context.LootContextType;
import net.minecraft.util.Identifier;

/** A 1.21.2 to 26.2 mod's ContextMap.Builder calls, which 26.3 hid behind ContextMap.builder() and renamed, as REI 21.11 makes them. */
public final class Test105OldContextMapBuilder implements Test {

    @Override
    public String description() {
        return "an old ContextMap.Builder builds, reads and validates a context map";
    }

    @Override
    public TestResult run() {
        // 1.21.1 and older have no context map; 1.21.2 to 26.2 run these calls as they are.
        if (!hostHas("net.minecraft.util.context.ContextMap") && !hostHas("net.minecraft.class_10352")) {
            return TestResult.success();
        }
        LootContextParameter<String> key = new LootContextParameter<>(new Identifier("retromod_test_mod", "probe"));
        LootContextParameter<String> absent = new LootContextParameter<>(new Identifier("retromod_test_mod", "absent"));
        LootContextType keys = new LootContextType.Builder().require(key).allow(absent).build();
        class_10352.class_10353 builder = new class_10352.class_10353().method_64970(key, "value").method_64973(absent, null);
        if (!"value".equals(builder.method_64969(key))) return TestResult.fail("the builder lost the required value");
        class_10352 map = builder.method_64971(keys);
        String read = map.method_64968(key);
        return "value".equals(read) ? TestResult.success() : TestResult.fail("the built map reads " + read);
    }

    private static boolean hostHas(String name) {
        try {
            Class.forName(name, false, Test105OldContextMapBuilder.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }
}
