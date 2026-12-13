/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.commands;

import com.mojang.brigadier.CommandDispatcher;
import java.lang.reflect.Field;
import net.minecraft.commands.ParseBox;

/** {@code Commands.getDispatcher()} on 26.4, which keeps the command tree only inside its parse box; it links only on 26.4 and newer. */
public final class LegacyCommandDispatcher264 {

    // CommandBox.dispatcher, found once: 26.4 has no getter for it.
    private static volatile Field dispatcherField;

    private LegacyCommandDispatcher264() {}

    /** The parse box's command tree, whose nodes keep the commands, permission checks and usage text the old dispatcher held. */
    public static CommandDispatcher<?> getDispatcher(Object commands) {
        try {
            // The view parses and runs a command source's command through the parse box, as 26.4 requires.
            // A command registered on it after the server built its trees reaches the parser only.
            Object box = commands.getClass().getMethod("parseBox").invoke(commands);
            CommandDispatcher<?> tree = (CommandDispatcher<?>) field(box.getClass()).get(box);
            return LegacyCommandDispatcherView264.over(tree, (ParseBox) box);
        } catch (ReflectiveOperationException | RuntimeException e) {
            throw new IllegalStateException("A mod built for 26.3 asked for the command dispatcher, which 26.4 no longer hands out, "
                    + "and Retromod could not read the server's command tree. Report this with the mod and the log.", e);
        }
    }

    // The field sits on the parse box's base class, CommandBox.
    private static Field field(Class<?> box) throws NoSuchFieldException {
        Field field = dispatcherField;
        if (field != null) return field;
        for (Class<?> type = box; type != null; type = type.getSuperclass()) {
            try {
                field = type.getDeclaredField("dispatcher");
                field.setAccessible(true);
                dispatcherField = field;
                return field;
            } catch (NoSuchFieldException ignored) {
                // Keep climbing to the class that declares it.
            }
        }
        throw new NoSuchFieldException("dispatcher on " + box.getName());
    }
}
