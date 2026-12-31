/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.gui.screens.inventory;

import com.retromod.shim.common.embedded.LegacyLog;
import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.gui.screens.inventory.AbstractSignEditScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.entity.SignTextSlot;

/** The sign screen's old {@code isFrontText} and {@code text} fields on 26.3 and newer, which edit one side's slot in a mutable text. */
public final class LegacySignScreenText {

    private static final Map<String, Field> FIELDS = new ConcurrentHashMap<>();

    private LegacySignScreenText() {}

    /** {@code screen.isFrontText}: whether the screen edits the front of the sign. */
    public static boolean isFrontText(AbstractSignEditScreen screen) {
        return read(screen, "slot") != SignTextSlot.BACK;
    }

    /** {@code screen.text}: the text the screen holds now, as the immutable text 26.2 kept there. */
    public static SignText text(AbstractSignEditScreen screen) {
        SignText.Mutable editing = (SignText.Mutable) read(screen, "text");
        return editing == null ? SignText.EMPTY : editing.asImmutable();
    }

    /** {@code screen.text = value}: every line, its filtered form, the color and the glow go into the text the screen edits. */
    public static void setText(AbstractSignEditScreen screen, SignText value) {
        SignText.Mutable editing = (SignText.Mutable) read(screen, "text");
        if (editing == null || value == null) return;
        List<Component> messages = value.getMessages(false);
        List<Component> filtered = value.getMessages(true);
        for (int line = 0; line < SignText.LINES && line < messages.size() && line < filtered.size(); line++) {
            editing.setLine(line, messages.get(line), filtered.get(line));
        }
        editing.setColor(value.getColor());
        editing.setTextGlowing(value.hasGlowingText());
    }

    // The fields are private, and the mod reads the old ones from its own classes.
    private static Object read(AbstractSignEditScreen screen, String name) {
        try {
            return field(name).get(screen);
        } catch (ReflectiveOperationException | RuntimeException unreachable) {
            LegacyLog.warnOnce("sign screen " + name, "Retromod could not read the sign screen's " + name + ", so an old mod's "
                    + "sign edit sees the front side and an empty text: " + unreachable);
            return null;
        }
    }

    private static Field field(String name) throws NoSuchFieldException {
        Field known = FIELDS.get(name);
        if (known != null) return known;
        Field found = AbstractSignEditScreen.class.getDeclaredField(name);
        found.setAccessible(true);
        FIELDS.put(name, found);
        return found;
    }
}
