/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.gui.screens.inventory;

import com.retromod.legacyapi.minecraft.client.gui.font.LegacyTextFieldHelper;
import com.retromod.shim.common.embedded.LegacyLog;
import java.lang.reflect.Field;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractSignEditScreen;

/** 26.3's sign editing internals on 26.4, which edits each sign line in its own box instead of one field and a line index. */
public final class LegacySignEditing {

    // One field per screen, so a mod that keeps the field between calls keeps its cursor too.
    private static final Map<AbstractSignEditScreen, LegacyTextFieldHelper> FIELDS =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static volatile Field signLines;

    private LegacySignEditing() {}

    /** {@code screen.line}: the line whose box has focus, which is the line 26.4 edits. */
    public static int line(AbstractSignEditScreen screen) {
        EditBox[] boxes = boxes(screen);
        for (int i = 0; i < boxes.length; i++) {
            if (boxes[i] != null && boxes[i].isFocused()) return i;
        }
        return 0;
    }

    /** {@code screen.line = line}: focuses that line's box, so typing goes to it as it did on 26.3. */
    public static void setLine(AbstractSignEditScreen screen, int line) {
        EditBox[] boxes = boxes(screen);
        if (boxes.length == 0) return;
        EditBox box = boxes[Math.max(0, Math.min(boxes.length - 1, line))];
        if (box != null) screen.setFocused(box);
    }

    /** {@code screen.setMessage(text)}: sets the current line, which the box passes on to the sign. */
    public static void setMessage(AbstractSignEditScreen screen, String text) {
        EditBox box = currentBox(screen);
        if (box != null) box.setValue(text);
    }

    /** {@code screen.signField}: a text field over the current line's text. */
    public static LegacyTextFieldHelper signField(AbstractSignEditScreen screen) {
        return FIELDS.computeIfAbsent(screen, LegacySignEditing::fieldFor);
    }

    // The field reads and writes whichever line is current when it is used, as 26.3's field did.
    private static LegacyTextFieldHelper fieldFor(AbstractSignEditScreen screen) {
        Minecraft minecraft = Minecraft.getInstance();
        return new LegacyTextFieldHelper(() -> currentText(screen), text -> setMessage(screen, text),
                LegacyTextFieldHelper.createClipboardGetter(minecraft), LegacyTextFieldHelper.createClipboardSetter(minecraft),
                text -> true);
    }

    private static String currentText(AbstractSignEditScreen screen) {
        EditBox box = currentBox(screen);
        return box == null ? "" : box.getValue();
    }

    private static EditBox currentBox(AbstractSignEditScreen screen) {
        EditBox[] boxes = boxes(screen);
        return boxes.length == 0 ? null : boxes[line(screen)];
    }

    // The line boxes are private, and the mod reads the old fields from its own classes.
    private static EditBox[] boxes(AbstractSignEditScreen screen) {
        try {
            Field field = signLines;
            if (field == null) {
                field = AbstractSignEditScreen.class.getDeclaredField("signLines");
                field.setAccessible(true);
                signLines = field;
            }
            Object[] lines = (Object[]) field.get(screen);
            EditBox[] boxes = new EditBox[lines == null ? 0 : lines.length];
            for (int i = 0; i < boxes.length; i++) boxes[i] = (EditBox) lines[i];
            return boxes;
        } catch (ReflectiveOperationException | RuntimeException unreachable) {
            LegacyLog.warnOnce("sign lines", "Retromod could not reach the sign screen's line boxes, so an old mod's "
                    + "sign edit is skipped: " + unreachable);
            return new EditBox[0];
        }
    }
}
