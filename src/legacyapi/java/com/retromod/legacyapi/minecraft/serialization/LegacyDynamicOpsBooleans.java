/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.serialization;

import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;

/** The boolean methods DFU 10 (Minecraft 26.2) made abstract, answered as DFU 9 answered them: a boolean is a byte. */
public final class LegacyDynamicOpsBooleans {

    private LegacyDynamicOpsBooleans() {}

    /** {@code ops.createBoolean(value)} for an old ops class: the byte 1 or 0. */
    public static <T> T createBoolean(DynamicOps<T> ops, boolean value) {
        return ops.createByte((byte) (value ? 1 : 0));
    }

    /** {@code ops.getBooleanValue(input)} for an old ops class: the input's number, true unless its low byte is 0. */
    public static <T> DataResult<Boolean> getBooleanValue(DynamicOps<T> ops, T input) {
        // An input that is no number keeps the error the ops class gives for it.
        return ops.getNumberValue(input).map(number -> number.byteValue() != 0);
    }
}
