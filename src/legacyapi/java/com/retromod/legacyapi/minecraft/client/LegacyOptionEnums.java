/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client;

import com.retromod.legacyapi.minecraft.util.OptionEnum;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.OptionsList;
import net.minecraft.network.chat.Component;

import java.lang.reflect.Method;
import java.util.Optional;
import java.util.function.Consumer;

/** The option calls old screens made with {@code OptionEnum} values and plain consumers, on the shapes that replaced them. */
public final class LegacyOptionEnums {

    // The caption getter a game enum that implemented the old interface still declares, looked up once per class.
    private static final ClassValue<Optional<Method>> OWN_CAPTION = new ClassValue<>() {
        @Override
        protected Optional<Method> computeValue(Class<?> type) {
            for (String name : new String[] {"caption", "getCaption"}) {
                try {
                    Method method = type.getMethod(name);
                    if (Component.class.isAssignableFrom(method.getReturnType())) return Optional.of(method);
                } catch (NoSuchMethodException | SecurityException none) {
                    // Try the next name.
                }
            }
            return Optional.empty();
        }
    };

    private LegacyOptionEnums() {}

    /** {@code OptionInstance.forOptionEnum()}: each value shown by its own caption. */
    public static <T> OptionInstance.CaptionBasedToString<T> forOptionEnum() {
        return (caption, value) -> value instanceof OptionEnum option ? option.getCaption() : ownCaption(value);
    }

    /** A value that is not a mod's own option enum, such as the game's cloud or particle setting, by its own caption or its name. */
    static Component ownCaption(Object value) {
        Optional<Method> own = value == null ? Optional.empty() : OWN_CAPTION.get(value.getClass());
        if (own.isPresent()) {
            try {
                return (Component) own.get().invoke(value);
            } catch (ReflectiveOperationException | RuntimeException failed) {
                // A caption that cannot be read shows the value's name instead.
            }
        }
        return Component.literal(String.valueOf(value));
    }

    /** {@code option.createButton(options, x, y, width, onChange)}, whose change callback is a value listener now. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static AbstractWidget createButton(OptionInstance option, Options options, int x, int y, int width, Consumer onChange) {
        return option.createButton(options, x, y, width, onChange::accept);
    }

    /** {@code list.addBig(option)}, which returned the new row's index before it returned nothing. */
    public static int addBig(OptionsList list, OptionInstance<?> option) {
        list.addBig(option);
        return list.children().size() - 1;
    }
}
