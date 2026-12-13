/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.sounds;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.client.gui.components.debug.DebugFact;
import net.minecraft.client.sounds.SoundManager;

/** 26.3's {@code SoundManager.getChannelDebugString()} on 26.4, which writes the channel counts into a debug line instead. */
public final class LegacySoundDebug {

    private static final Pattern NUMBER = Pattern.compile("\\d+");

    private LegacySoundDebug() {}

    /** The channel counts in 26.3's form, {@code Sounds: used/max + used/max}, static channels first. */
    public static String channelDebugString(SoundManager manager) {
        DebugFact fact = new DebugFact();
        manager.fillChannelDebug(fact);
        return format(fact.result().getString());
    }

    /** 26.3's text from 26.4's {@code a/b static + c/d streaming}; any other shape keeps 26.4's words after the label. */
    static String format(String text) {
        List<Integer> counts = new ArrayList<>();
        Matcher number = NUMBER.matcher(text);
        while (number.find()) counts.add(Integer.parseInt(number.group()));
        if (counts.size() != 4) return "Sounds: " + text;
        return String.format(Locale.ROOT, "Sounds: %d/%d + %d/%d", counts.get(0), counts.get(1), counts.get(2), counts.get(3));
    }
}
