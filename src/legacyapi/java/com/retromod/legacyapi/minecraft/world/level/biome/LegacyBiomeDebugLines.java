/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.world.level.biome;

import java.util.AbstractList;
import java.util.List;
import java.util.function.BiConsumer;

/** The list of biome debug lines a 26.3 mixin appends to, over 26.4's name and value callback. */
public final class LegacyBiomeDebugLines extends AbstractList<String> {

    private final BiConsumer<String, String> output;

    private LegacyBiomeDebugLines(BiConsumer<String, String> output) {
        this.output = output;
    }

    /** A list whose {@code add} hands each line to {@code output}, the callback 26.4's {@code addDebugInfo} takes. */
    public static List<String> of(BiConsumer<String, String> output) {
        return new LegacyBiomeDebugLines(output);
    }

    /** Splits a 26.3 line such as {@code "Region: terrablender:vanilla"} at its first separator into a name and a value. */
    @Override
    public boolean add(String line) {
        String text = String.valueOf(line);
        int separator = text.indexOf(": ");
        if (separator < 0) {
            output.accept(text, "");
        } else {
            output.accept(text.substring(0, separator), text.substring(separator + 2));
        }
        return true;
    }

    // The lines go straight to the callback, so the list itself stays empty.
    @Override
    public String get(int index) {
        throw new IndexOutOfBoundsException(index);
    }

    @Override
    public int size() {
        return 0;
    }
}
